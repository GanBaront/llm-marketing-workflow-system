"""参考样式：结合参考图的风格与商家的商品图生成新图。

生成走「图片工具」的同步模式：一次请求 = 一张参考图 + 商家的商品实拍图（1–5 张），
图像模型回答一张商品图。多张参考图由前端逐张调用。

链接解析分两层，尽力而为：
1. 静态抓取：直接请求商品页 HTML。除 og:image 和脚本里的图片地址外，还解析页面内嵌的
   JSON 数据（`window.rawData = {...}` 等）——拼多多这类站点把商品数据直接写在页面里，
   内嵌数据按商品 id 匹配，命中后只取本商品的主图列表，推荐位等其他商品图整体排除。
2. 浏览器渲染兜底：淘宝、天猫等页面由脚本动态加载且有反爬壳，静态抓取拿不到图片；
   若本机安装了 playwright + chromium，则用无头浏览器真实渲染后再从 DOM、网络响应和
   接口 JSON（同样按商品 id 匹配）里收集图片。未安装时提示改用上传参考图。
"""
import ast
import base64
import io
import ipaddress
import json
import re
import time
from pathlib import Path
from typing import Literal
from urllib.parse import urlsplit

import httpx
from PIL import Image
from pydantic import BaseModel, Field

from . import bailian_images, desktop, pdd_gallery, remix_sections
from .image_layout import ImageProblem, decode_image
from .product_images import jpeg_url

# Send the model a mid-size JPEG per input so six images stay inside the internal request limit.
INPUT_SIDE = 1536
PARSED_SIDE = 1536
MAX_PARSED_IMAGES = 12
# Product pictures are at least this wide; smaller decoded matches are icons or avatars.
MIN_PARSED_SIDE = 200
MAX_PAGE_BYTES = 8 * 1024 * 1024
USER_AGENT = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
              "Chrome/126.0.0.0 Safari/537.36")
# Pages that load pictures by script; static scraping alone never sees their product images.
DYNAMIC_HOSTS = ("taobao.com", "tmall.com", "tmall.hk", "jd.com", "1688.com",
                 "pinduoduo.com", "yangkeduo.com")


class ParseRequest(BaseModel):
    url: str = Field(min_length=8, max_length=2048)


class RemixRequest(BaseModel):
    """`reference` and `products` are base64 JPEGs without the data-url prefix."""
    reference: str = Field(min_length=4, max_length=14_000_000)
    products: list[str] = Field(min_length=1, max_length=5)
    mode: Literal["STYLE", "FAITHFUL"] = "STYLE"
    kind: Literal["MAIN", "DETAIL"] = "MAIN"
    canvas: Literal["AUTO", "SQUARE", "PORTRAIT"] = "AUTO"
    requirements: str = Field(default="", max_length=1000)


MODE_GUIDES = {
    "FAITHFUL": (
        "布局参考",
        "参照图1的整体构图、元素位置、光影与排版结构，把参考图中的商品替换为我的商品："
        "版面结构、元素层次和画面氛围尽量贴近参考图，细节允许轻微差异；"
        "除非统一生成要求另有指定（如无字），图1有标题、卖点等版面文案时必须保留文字，"
        "按原位置、字号层级、颜色和对齐方式清晰排印，不能只生成商品和背景。"
        "通用文案尽量保留原文，商品专属信息按我的商品和提供的文案替换，禁止照搬他牌信息或虚构功效。"
        "图1无文案时不添加文字。参考图中原有的商品外观不得残留。",
    ),
    "STYLE": (
        "风格参考",
        "图1仅作为画面风格与构图参考，不要照搬参考图中的商品；"
        "根据我的商品类型、风格与配色，自动匹配适合的色系、背景和道具，"
        "把我的商品放进同等质感的画面里，呈现自然逼真。",
    ),
}
KIND_GUIDES = {
    "MAIN": "这是一张电商主图：商品主体清晰突出、画面干净醒目。",
    "DETAIL": "这是一张商品详情页里的画面，围绕参考图的版面主题展示我的商品。",
}
CANVAS_SIZES = {"SQUARE": "1328x1328", "PORTRAIT": "1104x1472"}
REMIX_NEGATIVE = "变形的商品, 模糊, 低画质, 残留参考图中的商品"


def remix_prompt(request: RemixRequest, product_count: int) -> str:
    mode_label, mode_guide = MODE_GUIDES[request.mode]
    shown = "图2" if product_count == 1 else f"图2到图{product_count + 1}"
    requirements = request.requirements.strip()
    return (
        f"图1是参考商品图，{shown}是我的商品实拍图。参考方式——{mode_label}：{mode_guide}"
        f"{KIND_GUIDES[request.kind]}"
        "沿用图1的景别、拍摄角度和裁切边界，保持被摄部位在画面中的位置和占比。"
        "图1若是局部特写，仅展示我的商品的对应部位，例如鞋底纹路对应我这双鞋的鞋底纹路；"
        "即使我的实拍图是全景，也只取对应局部，保留边缘裁切，不拉远镜头补全商品。"
        "图1若展示全貌，则按图1的视角展示我的商品全貌。"
        f"{shown}是画面中唯一的商品来源，商品必须与实拍图完全一致："
        "可见部位的颜色、材质、形状、包装和已有标识都以我的实拍图为准，不得移植参考商品的纹理或标识。"
        + (f"统一生成要求：{requirements}。" if requirements else "")
        + "真实摄影质感。"
    )


def canvas_for(request: RemixRequest, reference_ratio: float) -> str:
    if request.canvas != "AUTO":
        return CANVAS_SIZES[request.canvas]
    if request.kind == "MAIN":
        return "1328x1328"
    return bailian_images.canvas_for_ratio(reference_ratio)


def input_url(encoded: str, side: int = INPUT_SIDE) -> tuple[str, float]:
    """A model-ready data URL for one uploaded photo, plus its aspect ratio."""
    photo = decode_image(base64.b64decode(encoded, validate=True))
    photo.thumbnail((side, side), Image.Resampling.LANCZOS)
    return jpeg_url(photo), photo.width / photo.height


def remix(request: RemixRequest) -> dict:
    reference_url, reference_ratio = input_url(request.reference)
    urls = [reference_url] + [input_url(product)[0] for product in request.products]
    body = {"model": bailian_images.IMAGE_MODEL, "image": urls, "prompt": remix_prompt(request, len(request.products)),
            "size": canvas_for(request, reference_ratio), "n": 1, "response_format": "url",
            "negative_prompt": REMIX_NEGATIVE}
    result = bailian_images.call_bailian("images/generations", body, timeout=300)
    try:
        link = result["data"][0]["url"]
        if not isinstance(link, str) or not link:
            raise ValueError("missing image")
    except (ValueError, TypeError, KeyError, IndexError) as error:
        raise ImageProblem("IMAGE_MODEL_INVALID_OUTPUT", "百炼响应中缺少成图地址。") from error
    raw = bailian_images.fetch_result(link)
    output = Image.open(io.BytesIO(raw))
    return {"jpeg": base64.b64encode(raw).decode("ascii"), "model": bailian_images.IMAGE_MODEL,
            "width": output.width, "height": output.height}


def public_host(url: str) -> str:
    """The hostname of a merchant-supplied link, rejecting anything that smells like internal access (SSRF)."""
    parts = urlsplit(url)
    host = (parts.hostname or "").lower().strip("[]")
    if (parts.scheme not in ("http", "https") or parts.username or parts.password or not host
            or "." not in host or host == "localhost" or host.endswith(".local") or host.endswith(".internal")):
        raise ImageProblem("LINK_INVALID", "请输入有效的商品链接。")
    try:
        address = ipaddress.ip_address(host)
    except ValueError:
        return host
    if (address.is_private or address.is_loopback or address.is_link_local or address.is_reserved
            or address.is_multicast or address.is_unspecified):
        raise ImageProblem("LINK_INVALID", "请输入公网商品链接。")
    return host


def is_dynamic_host(host: str) -> bool:
    return any(host == candidate or host.endswith("." + candidate) for candidate in DYNAMIC_HOSTS)


def _fetch_page(url: str) -> tuple[str, str]:
    """The page HTML and its final address. Follows up to three redirects by hand so every hop is
    re-checked against the SSRF rules."""
    link = url
    for _ in range(4):
        public_host(link)
        try:
            response = httpx.get(link, headers={"User-Agent": USER_AGENT, "Accept": "text/html"},
                                 timeout=httpx.Timeout(15, connect=8), follow_redirects=False)
        except httpx.HTTPError as error:
            raise ImageProblem("LINK_FETCH_FAILED", "商品链接访问失败，请确认链接有效或改用上传参考图。") from error
        if response.is_redirect:
            link = str(response.next_request.url) if response.next_request else ""
            if not link:
                break
            continue
        if response.status_code >= 400:
            raise ImageProblem("LINK_FETCH_FAILED", "商品页面无法访问，请确认链接有效或改用上传参考图。")
        if response.status_code == 200 and len(response.content) > MAX_PAGE_BYTES:
            raise ImageProblem("LINK_FETCH_FAILED", "商品页面过大，无法解析，请改用上传参考图。")
        return response.text[:2_000_000], link
    raise ImageProblem("LINK_FETCH_FAILED", "商品链接重定向过多，请改用上传参考图。")


IMAGE_URL = re.compile(r"(?:https?:)?//[^\s\"'<>\\]{8,300}?\.(?:jpg|jpeg|png|webp)(?:\?[^\s\"'<>\\]{0,200})?", re.I)
OG_IMAGE = re.compile(r"<meta[^>]+(?:property|name)=[\"']og:image(?::url)?[\"'][^>]+content=[\"']([^\"']+)[\"']|"
                      r"<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']og:image(?::url)?[\"']", re.I)
JUNK_URL = re.compile(r"icon|logo|sprite|avatar|favicon|blank|placeholder|loading|\.svg", re.I)
# 页面装饰素材：淘宝海报系统（tps/tfs 目录与 imgextra 下的 -tps-尺寸 海报文件名）与
# g.alicdn.com 上的 UI 资源，永远不是商品图。
DECOR_URL = re.compile(r"alicdn\.com/(?:tps|tfs)/|-tps-\d{2,5}-\d{2,5}\.", re.I)
UI_HOST = re.compile(r"//g\d*\.alicdn\.com/(?!imgextra)", re.I)
# 商品图所在的 CDN 路径；命中者优先送到下载队列头部。
PRODUCT_CDN = re.compile(r"(?:img|gw|cbu|gd\d?)\d*\.(?:alicdn|taobaocdn)\.com/(?:imgextra|bao/uploaded)"
                         r"|img\d*\.360buyimg\.com/(?:n\d|jfs)|img\.pddpic\.com|t\d*\.yangkeduo\.com", re.I)


def html_unescape(value: str) -> str:
    return (value.replace("&amp;", "&").replace("&#38;", "&").replace("&quot;", '"')
            .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">"))


def _normalize(link: str) -> str:
    link = html_unescape(link.strip())
    if not link.startswith("http"):
        link = "https:" + link if link.startswith("//") else ""
    return link


def _clean_candidates(links: list[str]) -> list[str]:
    """Normalize, drop page decoration and duplicates, and put product-CDN pictures first (stable, so
    the order the page itself used is preserved inside each group)."""
    seen: set[str] = set()
    unique: list[str] = []
    for link in links:
        link = _normalize(link)
        if not link:
            continue
        # 抓取文本里常出现重复斜杠；压缩路径里的 `//`（`://` 除外）。
        link = re.sub(r"(?<!:)/{2,}", "/", link)
        if DECOR_URL.search(link) or UI_HOST.search(link):
            continue
        key = urlsplit(link).path.lower()
        if JUNK_URL.search(key) or key in seen:
            continue
        seen.add(key)
        unique.append(link)
    unique.sort(key=lambda link: 0 if PRODUCT_CDN.search(link) else 1)
    return unique


# 商品主图/详情图所在的语义字段；命中这些键名的图片是「本商品」的图，优先且可信。
GALLERY_KEYS = ("gallery", "thumb_url", "hd_thumb", "image_url", "images", "item_img",
                "pic_url", "main_img", "img_url", "slider", "goods_img", "detail_img", "img")
# 商品视频相关的键：视频封面/截图帧不是可用的参考图，全部跳过。
VIDEO_KEYS = ("video",)
# 评论区相关的键与接口标记：买家秀/评价图不是商家要参考的素材，全部跳过。
REVIEW_KEYS = ("rate", "review", "comment", "pingjia", "evaluation", "append", "评价")
REVIEW_URL_MARKS = ("rate", "review", "comment", "pingjia", "evaluation", "append")
# 「其他商品」的内容子树：推荐位、促销楼层、榜单、搜索结果等。这些键下面的图片是别的
# 商品——即使出现在命中商品 id 的响应里，也不能当作本商品的素材。
EXCLUDE_KEYS = ("recommend", "rec_", "recgoods", "promo", "banner", "guess", "similar", "related",
                "search", "feed", "floor", "advert", "cms", "topic", "rank", "activity", "hot_",
                "推荐", "广告", "热门", "轮播", "榜单")
# 链接查询参数里可能携带的商品 ID 参数名。
PAGE_ID_PARAMS = ("goods_id", "goodsid", "item_id", "itemid", "itemnumid", "id", "sku", "skuid")


def _page_ids(url: str) -> set[str]:
    """The goods/item ids a merchant link carries (query params like goods_id/itemNumId, or path ids like
    /item.jd.com/100012043978.html), used to tell the item's own detail-API responses apart from
    recommendation feeds (other products)."""
    ids: set[str] = set()
    parts = urlsplit(url)
    for pair in parts.query.split("&"):
        name, _, value = pair.partition("=")
        if name.lower() in PAGE_ID_PARAMS and re.fullmatch(r"\d{5,20}", value):
            ids.add(value)
    for match in re.finditer(r"/(\d{5,20})(?:\.html?|$)", parts.path, re.I):
        ids.add(match.group(1))
    return ids


def _json_images(value, key: str = "", excluded: bool = False) -> tuple[list[str], list[str]]:
    """Picture URLs inside a JSON payload, split into (gallery-keyed, the rest) in document order.
    Strings under `video`-ish keys（视频帧）、`rate/review/comment`-ish keys（评论区买家秀）或
    recommend/promo 类键（推荐位等其他商品）are skipped entirely — those pictures are not the
    item's own material."""
    if isinstance(value, dict):
        gallery: list[str] = []
        rest: list[str] = []
        for child_key, child in value.items():
            lowered = str(child_key).lower()
            child_excluded = (excluded or any(mark in lowered for mark in VIDEO_KEYS)
                              or any(mark in lowered for mark in REVIEW_KEYS)
                              or any(mark in lowered for mark in EXCLUDE_KEYS))
            child_gallery, child_rest = _json_images(child, lowered, child_excluded)
            gallery.extend(child_gallery)
            rest.extend(child_rest)
        return gallery, rest
    if isinstance(value, list):
        gallery, rest = [], []
        for child in value:
            child_gallery, child_rest = _json_images(child, key, excluded)
            gallery.extend(child_gallery)
            rest.extend(child_rest)
        return gallery, rest
    if isinstance(value, str) and not excluded:
        text = value.replace("\\u002F", "/").replace("\\u002f", "/").replace("\\/", "/")
        urls = [match.group(0) for match in IMAGE_URL.finditer(text)]
        if any(marker in key for marker in GALLERY_KEYS):
            return urls, []
        return [], urls
    return [], []


# 本商品的 id 作为「键的值」出现的形态（`"goods_id": 123456`、`&itemId=123456`）；只在文本里
# 出现过（如推荐位恰好带了这个 id、或嵌在更长字符串里）不能证明响应描述的就是本商品。
ITEM_ID_KEY = re.compile(
    r"(?:['\"]|[_?&])(?:goods_?id|item_?id|item_?num_?id|spu_?id|sku_?id|ware_?id|offer_?id|sku)"
    r"['\"]?\s*[:=]\s*['\"]?(\d{5,20})", re.I)


def _payload_has_id(payload, ids: set[str]) -> bool:
    """Whether this payload really describes the linked item: its id appears as the value of a
    goods/item id key (`"goods_id": 123456`), not just anywhere in the text."""
    if not ids:
        return False
    try:
        text = json.dumps(payload, ensure_ascii=False)[:600_000]
    except (TypeError, ValueError):
        return False
    return any(match in ids for match in ITEM_ID_KEY.findall(text))


def _pdd_images(payloads, ids):
    links = _clean_candidates(list(pdd_gallery.gallery_urls(payloads, ids))) if ids else []
    return links, bool(links)


def _api_image_buckets(payloads: list, ids: set[str]) -> tuple[list[str], bool]:
    """Order the picture links of embedded/intercepted JSON payloads so the item's own data wins:
    payloads that carry the page's goods id as an id value count as the item's own detail data, and
    once they yield a couple of pictures, every other source (recommendation feeds!) is dropped."""
    owned_gallery: list[str] = []
    owned_rest: list[str] = []
    rest: list[str] = []
    for payload in payloads:
        gallery, other = _json_images(payload)
        if _payload_has_id(payload, ids):
            owned_gallery.extend(gallery)
            owned_rest.extend(other)
        else:
            rest.extend(gallery)
            rest.extend(other)
    owned = _clean_candidates(owned_gallery + owned_rest)
    if len(owned) >= 2:
        return owned, True
    return _clean_candidates(owned_gallery + owned_rest + rest), False


# 页面内嵌数据的两种形态：`window.rawData = {...}`（或 window["rawData"]）与 JSON script 标签。
ASSIGNMENT = re.compile(r"window(?:\.(\w+)|\[\s*['\"](\w+)['\"]\s*\])\s*=\s*")
JSON_SCRIPT_TAG = re.compile(r"<script[^>]+type=[\"']application/(?:json|ld\+json)[\"'][^>]*>(.*?)</script>",
                             re.S | re.I)


def _string_literal(text: str, start: int) -> tuple[str, int] | None:
    """The string literal starting at the quote `text[start]`, honouring backslash escapes; answers
    with the raw literal (quotes included) and the index right after the closing quote."""
    quote = text[start]
    index = start + 1
    while index < len(text):
        char = text[index]
        if char == "\\":
            index += 2
            continue
        if char == quote:
            return text[start: index + 1], index + 1
        index += 1
    return None


def _json_literal(page: str, start: int) -> tuple[dict | list, int] | None:
    """The JSON literal starting at `start` (a `{` or `[`), string-aware; None when it never closes
    or is not valid JSON (e.g. a JS object literal with unquoted keys)."""
    depth = 0
    in_string = False
    escape = False
    for index in range(start, min(len(page), start + 1_500_000)):
        char = page[index]
        if in_string:
            if escape:
                escape = False
            elif char == "\\":
                escape = True
            elif char == '"':
                in_string = False
            continue
        if char == '"':
            in_string = True
        elif char in "{[":
            depth += 1
        elif char in "}]":
            depth -= 1
            if depth == 0:
                try:
                    return json.loads(page[start: index + 1]), index + 1
                except ValueError:
                    return None
    return None


def _embedded_json_objects(page: str) -> list:
    """JSON data the page ships inline (`window.rawData = {...}`、JSON script 标签等）——拼多多这类
    站点把商品数据直接写在脚本里，无需渲染即可读到本商品的主图。只保留合法 JSON；解析不出的
    形态（如无引号键名的 JS 字面量）静默跳过。"""
    blobs: list = []
    consumed_until = 0
    for match in ASSIGNMENT.finditer(page):
        start = match.end()
        if start < consumed_until:
            continue  # 已解析的上一个大对象内部不再重复扫描。
        if page.startswith("JSON.parse(", start):
            literal_start = start + len("JSON.parse(")
            if literal_start < len(page) and page[literal_start] in "\"'":
                literal = _string_literal(page, literal_start)
                if literal:
                    raw, literal_end = literal
                    try:
                        text = json.loads(raw) if raw[0] == '"' else ast.literal_eval(raw)
                        if isinstance(text, str):
                            blobs.append(json.loads(text))
                        consumed_until = literal_end
                    except (ValueError, SyntaxError):
                        pass
            continue
        if start < len(page) and page[start] in "{[":
            parsed = _json_literal(page, start)
            if parsed:
                blobs.append(parsed[0])
                consumed_until = parsed[1]
    for match in JSON_SCRIPT_TAG.finditer(page):
        text = match.group(1).strip()
        if not text or len(text) > 1_500_000:
            continue
        try:
            blobs.append(json.loads(text))
        except ValueError:
            continue  # 标签里不是合法 JSON（截断、模板占位）时跳过。
    return blobs


def extract_image_links(page: str) -> list[str]:
    """Image addresses from the page HTML: og:image first, then every picture URL in scripts and markup."""
    text = page.replace("\\u002F", "/").replace("\\u002f", "/").replace("\\/", "/")
    found: list[str] = []
    for match in OG_IMAGE.finditer(text):
        candidate = _normalize(match.group(1) or match.group(2) or "")
        if candidate:
            found.append(candidate)
    for match in IMAGE_URL.finditer(text):
        found.append(match.group(0))
    seen: set[str] = set()
    unique: list[str] = []
    for link in found:
        link = _normalize(link)
        if not link:
            continue
        key = urlsplit(link).path.lower()
        if JUNK_URL.search(key) or key in seen:
            continue
        seen.add(key)
        unique.append(link)
    return unique


def _download(link: str, referer: str = "") -> bytes:
    headers = {"User-Agent": USER_AGENT, "Accept": "image/*"}
    if referer:
        headers["Referer"] = referer
    public_host(link)
    try:
        response = httpx.get(link, headers=headers, timeout=httpx.Timeout(20, connect=8), follow_redirects=False)
    except httpx.HTTPError as error:
        raise ImageProblem("LINK_IMAGE_FAILED", "参考图下载失败。") from error
    if response.is_redirect:
        raise ImageProblem("LINK_IMAGE_FAILED", "参考图下载失败。")
    if response.status_code >= 400 or len(response.content) > MAX_PAGE_BYTES:
        raise ImageProblem("LINK_IMAGE_FAILED", "参考图下载失败。")
    return response.content


def _shrink_to_jpeg(photo: Image.Image) -> dict:
    photo.thumbnail((PARSED_SIDE, PARSED_SIDE), Image.Resampling.LANCZOS)
    output = io.BytesIO()
    photo.save(output, format="JPEG", quality=88)
    return {"jpeg": base64.b64encode(output.getvalue()).decode("ascii"),
            "width": photo.width, "height": photo.height}


# CDN 尺寸约束（京东 /n1/s800x800_jfs/…）；去掉后多半拿到原图，失败再退回原链接。
SIZE_IN_PATH = re.compile(r"(?<=/)s\d{2,4}x\d{2,4}_(?=jfs|jpg|img)", re.I)
SIZE_IN_NAME = re.compile(r"_\d{2,4}x\d{2,4}(?=\.(?:jpe?g|png|webp))", re.I)


def _upscaled_variants(link: str) -> list[str]:
    """The same picture without its size constraint first, then the original address as fallback."""
    variants = [link]
    for pattern in (SIZE_IN_PATH, SIZE_IN_NAME):
        stripped = pattern.sub("", link)
        if stripped != link and stripped not in variants:
            variants.insert(0, stripped)
    return variants


def _download_images(links: list[str], referer: str = "", keep_order: bool = False) -> list[dict]:
    """Download the candidate addresses; unusable ones are skipped. Without `keep_order` the biggest
    pictures win; with it the page's own order is kept (主图在前), and each picture keeps its largest
    downloaded variant."""
    found: list[tuple[int, int, dict]] = []
    attempted: set[str] = set()
    for order, link in enumerate(links[:MAX_PARSED_IMAGES * 3]):
        for variant in _upscaled_variants(link):
            if variant in attempted:
                continue
            attempted.add(variant)
            try:
                photo = decode_image(_download(variant, referer=referer))
            except ImageProblem:
                continue
            if min(photo.size) < MIN_PARSED_SIDE:
                continue
            found.append((order, photo.width * photo.height, _shrink_to_jpeg(photo)))
            break  # 这一候选已成功，不再试它的其他变体。
    if keep_order:
        best: dict[str, tuple[int, int, dict]] = {}
        sequence: list[str] = []
        for order, area, image in found:
            key = image["jpeg"]
            if key not in best:
                best[key] = (order, area, image)
                sequence.append(key)
            elif area > best[key][1]:
                best[key] = (order, area, image)
        ordered = [best[key][2] for key in sorted(sequence, key=lambda k: best[k][0])]
        return ordered[:MAX_PARSED_IMAGES]
    found.sort(key=lambda entry: entry[1], reverse=True)
    return [image for _, _, image in found[:MAX_PARSED_IMAGES]]


def _merge_images(images: list[dict], keep_order: bool = False) -> list[dict]:
    seen: set[str] = set()
    unique: list[dict] = []
    for image in images:
        # 整张 JPEG 作为键：文件头对所有图片几乎相同，取前缀会把不同图片误判为重复。
        key = image["jpeg"]
        if key in seen:
            continue
        seen.add(key)
        unique.append(image)
    if not keep_order:
        unique.sort(key=lambda image: image["width"] * image["height"], reverse=True)
    if not unique:
        return unique
    # 质量门槛：太小的（最长边 <300 或面积不足最大图的 15%）是缩略图凑数，不进候选。
    biggest = max(image["width"] * image["height"] for image in unique)
    usable = [image for image in unique
              if max(image["width"], image["height"]) >= 300
              and image["width"] * image["height"] >= biggest * 0.15]
    return usable[:MAX_PARSED_IMAGES]


def _looks_api_response(url: str, content_type: str) -> bool:
    """JSON payloads of detail/goods APIs carry the item's real picture lists — but review/rate feeds
    carry buyer-show photos of the same item, so those URLs are excluded outright."""
    lowered = url.lower()
    if any(mark in lowered for mark in REVIEW_URL_MARKS):
        return False
    return "json" in content_type.lower() and any(marker in lowered
                                                  for marker in ("mtop", "api", "detail", "iteminfo", "item", "goods"))


RENDER_PROFILE = str(Path(__file__).resolve().parent.parent / ".browser-profile-desktop")
WALLED_URLS = ("login.", "punish.", "passport.jd.com")  # 登录/验证页在地址栏就能看出来；页面文案里有"登录"不算墙。
WALLED_TEXT = ("拖动滑块", "请在手机上确认")


def _login_page(url: str) -> bool:
    parts = urlsplit(url)
    return (any(mark in (parts.hostname or "") for mark in WALLED_URLS)
            or parts.path.lower().rstrip("/") in ("/login.html", "/login"))


def _launch(pw, headed: bool, anonymous: bool = False):
    """A persistent browser context. Real browsers (系统 Edge/Chrome) pass bot checks far better than the
    bundled Chromium, so channels are tried first; the profile keeps cookies so a manual login survives."""
    for channel in ("msedge", "chrome", None):
        try:
            context = pw.chromium.launch_persistent_context(
                ("" if anonymous else RENDER_PROFILE), headless=not headed, channel=channel, locale="zh-CN",
                user_agent=USER_AGENT, viewport={"width": 1380, "height": 940}, is_mobile=False,
                has_touch=False, service_workers="block",
                args=["--no-first-run", "--no-default-browser-check"])
            print(f"[remix] 浏览器通道 {channel or 'chromium'}（{'有头' if headed else '无头'}）启动成功", flush=True)
            return context
        except Exception as error:
            print(f"[remix] 浏览器通道 {channel or 'chromium'} 不可用：{str(error)[:120]}", flush=True)
    raise ImageProblem("RENDER_UNAVAILABLE",
                       "浏览器渲染组件未安装完整，请运行 playwright install chromium 后重试，或改用上传参考图。")


# 各平台「已登录」的标志 Cookie；未登录时不会下发。
LOGIN_COOKIE_MARKS = {
    "taobao.com": {"unb", "_tb_token_", "lgc", "dnk"},
    "tmall.com": {"unb", "_tb_token_", "lgc", "dnk"},
    "yangkeduo.com": {"PDDAccessToken"},
    "pinduoduo.com": {"PDDAccessToken"},
    "jd.com": {"pt_key", "thor"},
}
LOGIN_WAIT_SECONDS = 115


def _has_login_cookie(context) -> bool:
    try:
        for cookie in context.cookies():
            domain = cookie.get("domain", "")
            marks = next((names for host, names in LOGIN_COOKIE_MARKS.items() if host in domain), None)
            if marks and cookie.get("name") in marks and cookie.get("value"):
                return True
    except Exception:
        return False
    return False


def _wait_for_login(page, context, deadline_seconds: float = LOGIN_WAIT_SECONDS) -> bool:
    """Watches the popped-up window while the merchant scans the QR inside it; answers whether a session
    cookie appeared. The window stays open for this long, so parse requests budget ~2 extra minutes."""
    end = time.monotonic() + deadline_seconds
    print(f"[remix] 弹出窗口等待扫码登录（最多 {deadline_seconds:.0f} 秒）…", flush=True)
    while time.monotonic() < end:
        try:
            if page.is_closed():
                print("[remix] 窗口被关闭，停止等待登录", flush=True)
                return False
            if _has_login_cookie(context):
                print("[remix] 检测到登录态", flush=True)
                return True
            page.wait_for_timeout(1500)
        except Exception:
            return False  # Window closed mid-wait.
    print("[remix] 等待登录超时", flush=True)
    return False


def _render_pass(pw, url: str, headed: bool, login_wait: bool = False) -> tuple[dict[str, list[str]], bool]:
    """One render attempt; answers with the cleaned picture candidates, whether the page hit a login
    or verification wall, and whether the candidates come from the item's own matched data. With
    `login_wait` a popped-up window waits for the merchant's QR login before reloading the item page."""
    strict = pdd_gallery.is_pdd(url)
    allowed = desktop.pdd_mobile_site if strict else desktop.visible_site
    if headed and not allowed(url):
        raise ImageProblem("LINK_NO_IMAGE", "该链接没有可用的桌面商品页。")
    context = _launch(pw, headed, anonymous=not desktop.visible_site(url))
    try:
        page = context.new_page()
        if allowed(url):
            desktop.guard_window(context, page, allowed)
        api_responses: list = []
        page.on("response", lambda response: api_responses.append(response)
                if _looks_api_response(response.url, response.headers.get("content-type") or "") else None)
        page.goto(url, timeout=30_000, wait_until="domcontentloaded")
        try:
            page.wait_for_load_state("networkidle", timeout=12_000)
        except Exception:
            pass  # Long-lived analytics connections keep networkidle from ever firing.
        if headed and not _login_page(page.url):
            # Some desktop verification screens keep the original product URL.
            challenge = page.get_by_text(re.compile("拖动下方滑块完成验证|请拖动滑块"))
            if challenge.first.is_visible():
                try:
                    challenge.first.wait_for(state="hidden", timeout=LOGIN_WAIT_SECONDS * 1000)
                except Exception:
                    return remix_sections.groups(), True
        if _login_page(page.url):
            if not login_wait:
                return remix_sections.groups(), True
            if not _wait_for_login(page, context):
                return remix_sections.groups(), True
            page.goto(url, timeout=30_000, wait_until="domcontentloaded")
        for _ in range(2):
            page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
            page.wait_for_timeout(900)
        for _ in range(6):
            if api_responses:
                break  # Share links hop to the detail page first; give the item APIs a moment.
            page.wait_for_timeout(1000)
        html = page.content()
        walled = _login_page(page.url) or any(mark in html for mark in WALLED_TEXT)
        # 接口响应与页面内嵌数据按商品 id 匹配排序；命中时其他商品来源整体排除。
        ids = _page_ids(url) or _page_ids(page.url)
        payloads: list = _embedded_json_objects(html)
        embedded = page.evaluate(
            "() => { for (const k of ['rawData', '__INITIAL_STATE__', '__PAGE_DATA__', '__NEXT_DATA__', 'goods'])"
            " { try { if (window[k]) return JSON.stringify(window[k]).slice(0, 600000); } catch {} }"
            " return ''; }")
        if embedded:
            try:
                payloads.append(json.loads(embedded))
            except ValueError:
                pass  # 内嵌数据不是合法 JSON 时跳过，走接口响应。
        for response in api_responses[:60]:
            try:
                payloads.append(response.json())
            except Exception:
                continue  # Blocked payloads, empty bodies, non-JSON answers.
        sources = _section_links(html, page.url, payloads, ids, strict)
        if not strict:
            for frame in page.frames:
                if frame != page.main_frame and re.search(r"(?:itemdesc|detaildesc|desc\.htm)", frame.url, re.I):
                    section = remix_sections.Sections(frame.url, "DETAIL")
                    section.feed(frame.content())
                    sources["DETAIL"].extend(section.images["DETAIL"])
        return sources, walled
    finally:
        context.close()


def _rendered_images(url: str, headed: bool) -> tuple[dict[str, list[str]], bool]:
    """One browser render of a script-driven page, best source first: embedded JSON (the item's own
    data), JSON API payloads, the rendered HTML, image elements, lazy-load attributes and image network
    responses. The caller decides when a real window (`headed=True`, waiting for a QR login) is needed.

    Requires the optional rendering component (`pip install playwright` + `playwright install chromium`);
    without it the merchant is pointed to the upload tab instead."""
    try:
        from playwright.sync_api import sync_playwright
    except ImportError as error:
        raise ImageProblem("RENDER_UNAVAILABLE",
                           "该商品页由脚本动态加载，本机未安装浏览器渲染组件，无法解析链接；请改用上传参考图。") from error
    try:
        with sync_playwright() as pw:
            return _render_pass(pw, url, headed, login_wait=headed)
    except ImageProblem:
        raise
    except Exception as error:
        if "ERR_BLOCKED_BY_CLIENT" in str(error):
            raise ImageProblem("LINK_NO_IMAGE", "商品页跳转到了不支持的桌面地址，已停止打开。") from error
        if "Executable doesn't exist" in str(error):
            raise ImageProblem("RENDER_UNAVAILABLE",
                               "浏览器渲染组件未安装完整，请运行 playwright install chromium 后重试，或改用上传参考图。") from error
        raise ImageProblem("RENDER_FAILED", "商品页渲染失败，请改用上传参考图。") from error


def _section_links(html, url, payloads, ids, strict):
    sources = remix_sections.groups()
    remix_sections.collect(payloads, ids, sources)
    if not strict or (ids and ids == _page_ids(url)):
        sections = remix_sections.Sections(url)
        sections.feed(html)
        for kind in sources:
            sources[kind].extend(sections.images[kind])
    return sources


def parse_product_link(url: str) -> list[dict]:
    url = url.strip()
    public_host(url)
    start_url = desktop.product_url(url)
    try:
        page, final_url = _fetch_page(start_url)
    except ImageProblem:
        if not (desktop.visible_site(start_url) or desktop.pdd_mobile_site(start_url)):
            raise
        page, final_url = "", start_url
    render_url = desktop.product_url(final_url)
    if desktop.visible_site(start_url) or desktop.pdd_mobile_site(start_url):
        render_url = start_url
    strict = pdd_gallery.is_pdd(url) or pdd_gallery.is_pdd(final_url)
    ids = _page_ids(url) or _page_ids(final_url)
    sources = _section_links(page, final_url, _embedded_json_objects(page), ids, strict)
    walled = False
    dynamic = is_dynamic_host(public_host(final_url))
    if dynamic and not all(sources.values()):
        for headed in ((False, True) if desktop.visible_site(render_url) or desktop.pdd_mobile_site(render_url) else (False,)):
            if headed and strict and not walled:
                break
            try:
                rendered, walled = _rendered_images(render_url, headed=headed)
            except ImageProblem:
                if headed and not any(sources.values()):
                    raise
                continue
            for kind in sources:
                sources[kind].extend(rendered[kind])
            if any(sources.values()) and not walled:
                break
    images = []
    for kind, links in sources.items():
        for image in _download_images(_clean_candidates(links), referer=final_url, keep_order=True):
            images.append({**image, "kind": kind})
    if not images:
        if is_dynamic_host(public_host(final_url)):
            if strict:
                if walled:
                    raise ImageProblem("LINK_NO_IMAGE", "拼多多仍要求登录或验证。请重新解析，并在解析服务弹出的拼多多窗口内完成登录后返回商品页。")
                raise ImageProblem("LINK_NO_IMAGE", "当前页面未返回该商品的图片，请确认在拼多多中仍能打开该商品详情。")
            if walled:
                raise ImageProblem("LINK_NO_IMAGE",
                                   "该链接需要登录后才能看到商品图：解析时会弹出浏览器窗口，请在窗口里扫码登录"
                                   "（桌面登录窗口最多等待约 2 分钟）。"
                                   "注意：在你自己的浏览器里登录是不算的，弹出的这个窗口是独立的。")
            raise ImageProblem("LINK_NO_IMAGE",
                               "该站点的商品图片需要登录或验证后才能加载，无法直接解析；请改用上传参考图。")
        raise ImageProblem("LINK_NO_IMAGE", "没有从链接中识别出可用的商品图片，请改用上传参考图。")
    return images
