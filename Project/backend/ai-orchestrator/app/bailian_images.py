"""
文件职责：阿里云百炼图像能力（图像生成与视觉理解）的统一访问层。
主要内容：call_bailian 调用百炼兼容模式接口并把 HTTP 错误映射为 ImageProblem；fetch_result 校验并下载签名图片地址；MODULES 定义十个电商出图模块（首图、卖点、场景等）及角色场景/排版指引；analyze_photo 用视觉模型观察原图产出描述与出图方案（plan_shots/parse_focus），generate_photo 按模块生成单张商品宣传图。
"""
import json
import math
import os
import re
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

import httpx

from .chat_models import invoke_vision
from .image_layout import ImageProblem


IMAGE_MODEL = "qwen-image-3.0-pro"
MAX_DOWNLOAD = 36 * 1024 * 1024


def call_bailian(path: str, body: dict, timeout: int) -> dict:
    key = os.getenv("DASHSCOPE_API_KEY", "").strip()
    base = os.getenv("DASHSCOPE_BASE_URL", "").strip().rstrip("/")
    url = urlsplit(base)
    if not key or not base:
        raise ImageProblem("IMAGE_MODEL_NOT_CONFIGURED", "AI 服务需要配置 DASHSCOPE_API_KEY 和 DASHSCOPE_BASE_URL。")
    if (url.scheme != "https" or not (url.hostname or "").endswith(".aliyuncs.com")
            or url.username or url.password or url.query or url.fragment or url.path != "/compatible-mode/v1"):
        raise ImageProblem("IMAGE_MODEL_NOT_CONFIGURED", "请使用百炼工作空间的 HTTPS 兼容模式地址。")
    try:
        from .model_usage import count_call
        count_call("image")
        response = httpx.post(f"{base}/{path}", headers={"Authorization": f"Bearer {key}"},
                              json=body, timeout=httpx.Timeout(timeout, connect=10))
        if response.status_code == 401:
            raise ImageProblem("DASHSCOPE_INVALID_API_KEY", "百炼返回 401，请核对 API Key 与工作空间及地域是否匹配。")
        if response.status_code in (403, 404):
            model = body.get("model") or path
            raise ImageProblem("DASHSCOPE_ACCESS_DENIED",
                               f"当前百炼工作空间无法使用模型 {model}，请在控制台开通或更换模型后重试。")
        if response.status_code == 429:
            raise ImageProblem("DASHSCOPE_RATE_LIMIT", "百炼额度或请求频率已达限制，请稍后重试。")
        if response.status_code >= 400:
            try:
                code = response.json().get("error", {}).get("code")
            except (ValueError, AttributeError):
                code = None
            marker = f"（{code}）" if isinstance(code, str) and re.fullmatch(r"[a-zA-Z0-9._-]{1,60}", code) else ""
            raise ImageProblem("DASHSCOPE_REQUEST_FAILED", f"百炼未完成本次请求{marker}。")
        return response.json()
    except httpx.TimeoutException as error:
        raise ImageProblem("IMAGE_TIMEOUT", "百炼模型响应超时，请在任务中心查看已保存的图片。") from error
    except (httpx.HTTPError, ValueError) as error:
        raise ImageProblem("DASHSCOPE_UNAVAILABLE", "无法读取阿里云百炼的响应。") from error


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def fetch_result(link: str) -> bytes:
    url = urlsplit(link)
    if (url.scheme != "https" or not (url.hostname or "").endswith(".aliyuncs.com")
            or url.username or url.password or url.port not in (None, 443)):
        raise ImageProblem("IMAGE_MODEL_INVALID_OUTPUT", "百炼返回的图片地址无效。")
    # Signed storage URLs are downloaded without API credentials or redirect forwarding.
    try:
        with build_opener(NoRedirect()).open(Request(link, headers={"Accept": "image/*"}), timeout=50) as response:
            raw = response.read(MAX_DOWNLOAD + 1)
    except (HTTPError, URLError, OSError) as error:
        raise ImageProblem("IMAGE_DOWNLOAD_FAILED", "百炼已返回结果，但图片下载失败。") from error
    if not raw or len(raw) > MAX_DOWNLOAD:
        raise ImageProblem("IMAGE_MODEL_INVALID_OUTPUT", "百炼返回的图片大小无效。")
    return raw


MODULES = {
    "MAIN": ("首图主视觉", "完整展示整件商品，选择区别于原图的新机位，例如转到斜侧面展示厚度。按商品实际结构重新摆放可分离部件，例如将可见的耳机取出一只放在充电仓旁",
             "指定适合该商品的新机位、朝向和摆放方式，突出原图平视时看不清的轮廓"),
    "SELLING_POINT": ("核心卖点", "突出商品某一卖点的近景特写，只取商品最有代表性的一部分，背景简洁",
                      "核心卖点，用近景突出最打动人的一到两条卖点"),
    "SCENE": ("使用场景", "把商品放在贴合其用途的真实生活场景中，有人正在真实使用，商品是画面主体",
              "使用场景，展示谁在什么场合使用它"),
    "DETAIL": ("细节特写", "商品的微距细节特写，表现原图可见的质感、工艺与包装细节",
               "选择原图可见的纹理或结构，写清部位与微距机位；若有两个互补细节，可在 composition 指明两个部位并排展示，此时 focus 填 null"),
    "SPEC": ("规格参数", "商品正面清晰平视，背景干净整齐，便于叠加参数",
             "规格参数，逐行列出已确认的规格、重量、尺寸、容量等参数，每行一项"),
    "COMPARISON": ("对比示例", "同一画面左右对比展示，例如使用前后或与同类产品的差别，商品清晰",
                   "对比示例，左右两栏对照，内容只能来自已确认资料和原图可见的差异"),
    "STEPS": ("使用步骤", "按步骤顺序排列的多个使用画面，展示商品的使用过程",
              "使用步骤，按第 1 步、第 2 步写出使用方法，每步一行，只写已确认或可见的信息"),
    "INGREDIENTS": ("成分材质", "商品材质与表面的近距离特写，突出质感",
                   "成分材质，只写已确认的成分、材质信息，没有则只描述可见质感"),
    "BRAND_STORY": ("品牌故事", "商品置于有品牌调性的场景中，画面有氛围感和故事感",
                    "品牌故事，围绕品牌定位、产地等已确认资料写一到两句"),
    "SERVICE": ("售后保障", "商品与包装、配件一同整齐展示，画面整洁可信",
                "售后保障，逐行列出已确认的保修、退换、配送等条款，每行一条，没有资料则留空"),
}
MODULE_ORDER = tuple(MODULES)
MODULE_NAMES = {role: name for role, (name, _, _) in MODULES.items()}
ROLE_SCENES = {role: scene for role, (_, scene, _) in MODULES.items()}
ROLE_GUIDES = {role: guide for role, (_, _, guide) in MODULES.items()}
# Modules shot on one part of the product rather than the whole of it; the analysis frames that part for them.
CLOSEUP_ROLES = ("DETAIL", "SELLING_POINT", "INGREDIENTS")
DEFAULT_CLOSEUP_LOOK = "浅景深，柔和侧光，简洁背景"
# Asked in the canvas ratio so the photo fills the poster without padding.
MODEL_SIZES = {"MAIN": "1328x1328"}
DEFAULT_MODEL_SIZE = "1104x1472"
NO_TEXT = "画面中不要出现任何文字、水印、logo、促销标签或边框，文字由后期排版添加。"
NEGATIVE_PROMPT = "文字, 水印, logo, 促销标签, 边框, 多个商品, 变形的商品"


def canvas_for_ratio(ratio: float) -> str:
    """The model takes a few fixed canvas sizes; the closest to the photo's own ratio keeps the composition."""
    if ratio >= 1.15:
        return "1472x1104"
    if ratio <= 0.87:
        return "1104x1472"
    return "1328x1328"


def generate_photo(source: str, request, closeup: str | None = None) -> tuple[bytes, str]:
    """Renders one shot. `source` is the photo the model edits; when it is a crop of the photo, `closeup` names the part
    it shows and the prompt asks for a macro shot of that part instead of the whole product."""
    facts = "、".join(f"{fact.name} {fact.value}" for fact in request.facts)
    described = f"商品描述：{request.description or '见参考图'}。已确认资料：{facts or '未提供，仅保持原图外观'}。"
    if request.role in ("MAIN", "DETAIL"):
        if request.role == "MAIN":
            framing = "保持部件数量、轮廓与连接关系，避免复制参考照片的构图。"
        elif closeup:
            framing = (f"参考图左半为整件商品，右半为商家选区。以左图校准身份，按右图拍摄「{closeup}」的电商微距特写，"
                       "让它占满画面，以侧光或斜视角表现真实结构。成品只呈现特写。")
        else:
            framing = ("拍摄画面要求指定的部位；未指定时从原图选择可辨认的纹理与结构。"
                       "两个部位均清晰时可并排呈现互补特写，只有一个时用单幅微距。")
        prompt = (f"为{request.product_name}重新拍摄：{ROLE_SCENES[request.role]}。{framing}"
                  f"画面重点：{request.composition or '根据可见结构决定构图和光线'}。"
                  "保留原有颜色、材质、比例与商品标识，避免编造背面接口、按钮、文字或配件。"
                  "照片铺满画面，不加标题栏、图注、水印或促销标签。" + described)
    elif closeup:
        # The reference is already the part, so the prompt leads with the framing; anchoring on "same as the
        # reference" is what turned the earlier detail shots into a re-skinned copy of the whole photo.
        prompt = (f"参考图是{request.product_name}上「{closeup}」这一局部的放大照片。"
                  f"以参考图中的这个局部为唯一主体，制作一张电商微距特写：{ROLE_SCENES[request.role]}。"
                  f"画面重点：{request.composition or DEFAULT_CLOSEUP_LOOK}。"
                  "镜头紧贴这个局部，让它占满画面，不要拉远，不要出现整件商品或其他部件；"
                  "只呈现参考图里看得见的结构和质感，不添加原图没有的按键、接口、标识或花纹；"
                  "局部的颜色、形状、材质和比例与参考图一致，被裁切的边缘可以自然延伸；"
                  "真实摄影质感，细节清晰锐利。" + NO_TEXT + described)
    else:
        prompt = (f"以参考图中的{request.product_name}为唯一商品主体，制作一张电商宣传图：{ROLE_SCENES[request.role]}。"
                  "画面重点："
                  f"{request.composition or '干净背景，自然光'}。"
                  "商品必须与参考图完全一致：颜色、形状、数量、包装和已有标识都不得改变，不得增减商品，"
                  "保持原图的拍摄质感和细节。"
                  + NO_TEXT + described)
    size = MODEL_SIZES.get(request.role, DEFAULT_MODEL_SIZE)
    body = {"model": IMAGE_MODEL, "image": source, "prompt": prompt, "size": size,
            "n": 1, "response_format": "url"}
    if IMAGE_MODEL.startswith("qwen-image-3"):
        body["negative_prompt"] = NEGATIVE_PROMPT
    result = call_bailian("images/generations", body, timeout=300)
    try:
        link = result["data"][0]["url"]
        if not isinstance(link, str) or not link:
            raise ValueError("missing image")
    except (ValueError, TypeError, KeyError, IndexError) as error:
        raise ImageProblem("IMAGE_MODEL_INVALID_OUTPUT", "百炼响应中缺少成图地址。") from error
    return fetch_result(link), IMAGE_MODEL


def module_key(value) -> str | None:
    """Accepts the module code, or the code with the model's own gloss such as "SCENE：使用场景" or the bare name."""
    text = str(value or "").strip()
    head = re.split(r"[：:（(\s]", text, maxsplit=1)[0].strip().upper()
    if head in MODULES:
        return head
    return next((role for role, (name, _, _) in MODULES.items() if name in text), None)


def parse_focus(value, role: str, size) -> dict | None:
    """The part a close-up module zooms into, as the analysis framed it on the photo it looked at.

    The model answers in pixels of that photo (`size`); the box comes back in thousandths of the photo's width and
    height so it survives resizing. Too small, too large or otherwise unusable boxes are dropped, which leaves the
    shot on the whole photo."""
    if role not in CLOSEUP_ROLES or not isinstance(value, dict) or not size:
        return None
    box, subject = value.get("box"), str(value.get("subject") or "").strip()
    if not isinstance(box, list) or len(box) != 4 or not subject:
        return None
    try:
        x1, y1, x2, y2 = (float(v) for v in box)
    except (TypeError, ValueError):
        return None
    if not all(math.isfinite(v) for v in (x1, y1, x2, y2)):
        return None
    width, height = size
    x1, x2 = sorted(min(max(v / width, 0.0), 1.0) for v in (x1, x2))
    y1, y2 = sorted(min(max(v / height, 0.0), 1.0) for v in (y1, y2))
    if x2 - x1 < 0.06 or y2 - y1 < 0.06 or (x2 - x1) * (y2 - y1) > 0.6:
        return None
    return {"box": [round(x1 * 1000), round(y1 * 1000), round(x2 * 1000), round(y2 * 1000)], "subject": subject[:40]}


def plan_shots(raw, allowed_ids, wanted=None, size=None) -> list[dict]:
    """Keep one valid shot per module; unknown modules, duplicates and unconfirmed fact ids are dropped.

    With `wanted` (the modules the merchant selected) the plan follows that order, in that order only, and a
    module the model skipped gets an empty shot so the merchant can still fill it in. Close-up modules also keep
    the `focus` the model framed for them, when `size` (the analysed photo's pixels) is known.
    """
    if not isinstance(raw, list):
        raise ValueError("missing plan")
    allowed = list(allowed_ids)
    shots = {}
    for item in raw:
        role = module_key(item.get("role")) if isinstance(item, dict) else None
        if role is None or role in shots:
            continue
        title = str(item.get("title") or "").strip()
        ids = item.get("fact_ids") if isinstance(item.get("fact_ids"), list) else []
        shots[role] = {
            "role": role, "title": title[:80], "text": str(item.get("text") or "").strip()[:160],
            "fact_ids": [i for i in dict.fromkeys(str(i) for i in ids) if i in allowed][:6],
            "composition": str(item.get("composition") or "").strip()[:200],
            "focus": parse_focus(item.get("focus"), role, size),
        }
    selected = None if wanted is None else list(dict.fromkeys(wanted))
    order = MODULE_ORDER if selected is None else selected
    if not any(role in shots for role in order):
        raise ValueError("missing plan")
    if selected is None:
        return [shots[role] for role in order if role in shots]
    # Every selected module gets a shot; one the model skipped is left empty for the merchant to fill in.
    return [shots.get(role) or {"role": role, "title": MODULE_NAMES.get(role, role), "text": "",
                                "fact_ids": [], "composition": "", "focus": None} for role in order]


def analyze_photo(source: str, product_name: str = "", facts=(), user_description: str = "", roles=None,
                  size=None) -> dict:
    """Looks at the photo and proposes one shot per selected module. `size` is the photo's pixel size as sent;
    with it, close-up modules also get the part of the product they zoom into. The photo itself goes to the
    vision model through LangChain (chat_models.invoke_vision)."""
    # The HTTP endpoint passes pydantic ConfirmedFact models; tests and other callers may pass plain dicts.
    facts = [fact if isinstance(fact, dict) else fact.model_dump() for fact in facts]
    fact_lines = "；".join(f"id {fact['id']}：{fact['name']} {fact['value']}" for fact in facts) or "未提供"
    selected = list(dict.fromkeys(roles)) if roles else None
    if selected:
        guides = "、".join(f"{MODULES[role][0]}（role 填 {role}，只填这个代码：{MODULES[role][2]}）" for role in selected)
        plan_rule = (f"shots 必须且只包含以下 {len(selected)} 个模块，各一项，按此顺序：{guides}。"
                     "每项的 role 只能填上面括号里的大写英文代码，不要附加中文。")
    else:
        guides = "、".join(f"{name}（role 填 {role}，只填这个代码：{guide}）" for role, (name, _, guide) in MODULES.items())
        plan_rule = f"shots 是 3 到 5 张图的方案，role 只能填这些代码，每种最多一张，不重复：{guides}。"
    closeups = [role for role in (selected or MODULE_ORDER) if role in CLOSEUP_ROLES]
    focus_rule = ""
    if closeups and size:
        focus_rule = ("、".join(closeups) + " 是近景模块，每项额外给出 focus 对象 {\"box\":[x1,y1,x2,y2],\"subject\":\"局部名称\"}："
                      f"box 框住原图里最值得放大展示的那个局部，用这张原图上的绝对像素坐标（这张图宽 {size[0]} 高 {size[1]} 像素，"
                      "左上角为原点），依次为左、上、右、下；框要紧贴该局部、不超出画面，面积不超过整图的三分之一，"
                      "不同近景模块框不同的部位。subject 是该局部的名称，不超过 16 字，"
                      "例如「左耳机柄部侧面的圆孔」「充电仓正面的 USB-C 接口」「鞋面的缝线」。"
                      "单部位特写用 focus 指定局部；DETAIL 若选择两个清晰的互补细节，focus 填 null，composition 写明两处部位与各自的拍摄角度；原图里确实没有可放大的局部时 focus 填 null。")
    typed = (f"商家对商品的描述：{user_description.strip()}。以它为起点，不要改写成另一种商品。"
             if user_description.strip() else "商家未提供描述，请根据原图判断这是什么商品。")
    instructions = (f"观察这张{product_name or '商品'}原图。用中文返回 JSON 对象，不要输出其他内容。"
                    f"{typed}"
                    "description 是一段可直接交给图像模型的详细商品提示词，180 到 320 字："
                    "说明这是什么商品、给谁用，再按原图描述可见的主体、颜色、光泽与质感、形状与结构、部件与数量、包装和已有标识，"
                    "以及拍摄时要保持不变的外观特征。只写商品本身，不写场景、背景、构图和画面文字，不写价格促销。"
                    "不得推断材质成分、性能、重量、产地或功效；已确认资料里的内容可以用，其余只写看得见的。"
                    "composition 给出一条整体构图建议，不超过 40 字。"
                    "shots 是出图方案，每项包含 role、title、text、fact_ids、composition"
                    + ("、focus。" if focus_rule else "。")
                    + f"{plan_rule}"
                    "title 是该图标题，不超过 20 字，只写看得见的或已确认的内容，不写产地、成分、功效等未经确认的说法；"
                    "text 是图中要排版的文字，用换行分隔，1 到 6 行，每行不超过 20 字，合计不超过 150 字，"
                    "只能改写 fact_ids 所指的已确认资料，没有资料就只写可见信息，确实无内容可为空；fact_ids 只能使用下面给出的 id；"
                    "composition 是该图的构图要求，例如场景与视角，不超过 40 字；各图取景要有明显区别，信息类模块写清留白位置。"
                    f"{focus_rule}"
                    f"已确认资料：{fact_lines}。")
    try:
        content, model = invoke_vision(source, instructions)
        if content.startswith("```"):
            content = "\n".join(content.splitlines()[1:-1])
        data = json.loads(content)
        if not all(isinstance(data.get(k), str) and data[k].strip() for k in ("description", "composition")):
            raise ValueError("missing observation")
        return {"description": data["description"].strip()[:1000], "composition": data["composition"].strip()[:200],
                "shots": plan_shots(data.get("shots"), [fact["id"] for fact in facts], roles, size), "model": model}
    except ImageProblem:
        raise
    except (ValueError, AttributeError, KeyError, TypeError, IndexError) as error:
        raise ImageProblem("VISION_INVALID_OUTPUT", "原图分析未返回可确认的描述和出图方案，请重试或手动填写。") from error
