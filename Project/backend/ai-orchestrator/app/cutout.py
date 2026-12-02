"""Cutout for the tool workbench: one instruction-based edit by the image model that lifts the product out of its
photo and redraws it on a seamless pure-white e-commerce backdrop. That white-background answer doubles as the
纯白底 output; the transparent PNG is derived from it by flooding the near-white background connected to the
picture border into transparency, so one generation serves both output modes and switching between them never
re-runs the model."""
import base64
import io

from PIL import Image, ImageChops, ImageDraw, ImageFilter
from pydantic import BaseModel, Field

from . import bailian_images
from .image_layout import ImageProblem
from .product_images import jpeg_url, reference_photo


class CutoutRequest(BaseModel):
    """`reference` is the same base64 photo the product-image endpoints take; the workbench sends a
    2048-pixel JPEG so the payload stays small."""
    reference: str = Field(min_length=4, max_length=14_000_000)


CUTOUT_PROMPT = (
    "提取参考图中的商品主体，重新绘制一张电商白底商品图：背景为纯净的纯白色，均匀无渐变，"
    "没有任何阴影、倒影、道具、文字或装饰，商品之外全部是纯白。"
    "商品必须与参考图完全一致：颜色、形状、材质、比例、数量、包装和包装上印刷的文字都不得改变，"
    "不得增减部件或重绘成另一款商品。完整展示整件商品，居中构图，四周适当留白。真实摄影质感。"
)
CUTOUT_NEGATIVE = "阴影, 倒影, 渐变背景, 灰色背景, 道具, 文字, 水印, 多个商品, 变形的商品, 改变颜色"

# A background pixel is near-white when its darkest channel is still at or above this level; the redraw is asked
# for a seamless pure-white backdrop, so a JPEG-level 230 keeps faint compression tinting out of the cut.
WHITE_LEVEL = 230
# The border-connected near-white area is the backdrop; if it covers less than this share of the picture the
# redraw clearly failed (busy or full-bleed background), and a "transparent" answer would be an opaque photo.
MIN_BACKGROUND_SHARE = 0.02


def transparent_from_white(photo: Image.Image) -> Image.Image:
    """The white-background answer with its backdrop turned transparent: near-white pixels connected to the
    picture border (corners and edge midpoints are the seeds) become the alpha-0 backdrop, while white parts of
    the product itself — not connected to the border — stay opaque. A one-pixel erosion plus a soft blur trims
    the light fringe the anti-aliased silhouette leaves against white."""
    rgb = photo.convert("RGB")
    red, green, blue = rgb.split()
    darkest = ImageChops.darker(ImageChops.darker(red, green), blue)
    mask = darkest.point(lambda v: 255 if v >= WHITE_LEVEL else 0)
    width, height = mask.size
    for seed in ((0, 0), (width - 1, 0), (0, height - 1), (width - 1, height - 1),
                 (width // 2, 0), (width // 2, height - 1), (0, height // 2), (width - 1, height // 2)):
        if mask.getpixel(seed) == 255:
            ImageDraw.floodfill(mask, seed, 128)
    background = mask.histogram()[128]
    if background < MIN_BACKGROUND_SHARE * width * height:
        raise ImageProblem("IMAGE_MODEL_INVALID_OUTPUT",
                           "AI 成图不是纯白背景，无法转换为透明 PNG，请重新抠图。")
    alpha = mask.point(lambda v: 0 if v == 128 else 255)
    alpha = alpha.filter(ImageFilter.MinFilter(3)).filter(ImageFilter.GaussianBlur(1))
    transparent = rgb.convert("RGBA")
    transparent.putalpha(alpha)
    return transparent


def cutout(request: CutoutRequest) -> dict:
    photo = reference_photo(request.reference)
    body = {"model": bailian_images.IMAGE_MODEL, "image": jpeg_url(photo),
            "prompt": CUTOUT_PROMPT, "size": bailian_images.canvas_for_ratio(photo.width / photo.height),
            "n": 1, "response_format": "url", "negative_prompt": CUTOUT_NEGATIVE}
    result = bailian_images.call_bailian("images/generations", body, timeout=300)
    try:
        link = result["data"][0]["url"]
        if not isinstance(link, str) or not link:
            raise ValueError("missing image")
    except (ValueError, TypeError, KeyError, IndexError) as error:
        raise ImageProblem("IMAGE_MODEL_INVALID_OUTPUT", "百炼响应中缺少成图地址。") from error
    raw = bailian_images.fetch_result(link)
    white = Image.open(io.BytesIO(raw))
    transparent = transparent_from_white(white)
    png = io.BytesIO()
    transparent.save(png, format="PNG")
    return {"png": base64.b64encode(png.getvalue()).decode("ascii"),
            "jpeg": base64.b64encode(raw).decode("ascii"), "model": bailian_images.IMAGE_MODEL,
            "width": white.width, "height": white.height}
