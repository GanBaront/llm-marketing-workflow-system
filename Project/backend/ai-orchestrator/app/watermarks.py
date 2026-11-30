"""Watermark removal for the tool workbench: one instruction-based edit by the image model that identifies and
erases overlaid marketing elements (titles, promotional text, watermarks, brand names, LOGO stickers, badges)
and fills the gaps from the surrounding texture. There is no separate detection step — the model finds the
overlays itself; the prompt pins everything else to the reference so the product and framing survive."""
import base64
import io

from PIL import Image
from pydantic import BaseModel, Field

from . import bailian_images
from .image_layout import ImageProblem
from .product_images import jpeg_url, reference_photo


class EraseRequest(BaseModel):
    """`reference` is the same base64 photo the product-image endpoints take; the workbench sends a
    2048-pixel JPEG so the payload stays small."""
    reference: str = Field(min_length=4, max_length=14_000_000)


ERASE_NEGATIVE = "变形的商品, 多个商品, 模糊, 低画质, 改变构图"


def erase_size(ratio: float) -> str:
    """The model takes a few fixed canvas sizes; the closest to the photo's own ratio keeps the composition."""
    if ratio >= 1.15:
        return "1472x1104"
    if ratio <= 0.87:
        return "1104x1472"
    return "1328x1328"


ERASE_PROMPT = (
    "自动识别参考图中所有后期叠加的营销元素——宣传标题、说明文字、促销文字、水印（包括半透明平铺水印）、"
    "品牌名、LOGO 贴、角标、字幕条、引导线和标注气泡——并把它们从画面里完全擦除。"
    "这些元素可能出现在画面顶部、中部、底部和四角，每一处都要擦干净，不能留下残缺的笔画、模糊痕迹或色块。"
    "用周围的纹理自然补全被擦除的区域，补全处要与周围内容自然衔接、不留痕迹。"
    "商品本身及其包装上印刷的文字保持原样：商品的颜色、形状、材质、位置和数量不得改变，"
    "背景、光影和构图保持不变，不得新增或重绘任何内容。真实摄影质感。"
)


def erase(request: EraseRequest) -> dict:
    photo = reference_photo(request.reference)
    body = {"model": bailian_images.IMAGE_MODEL, "image": jpeg_url(photo),
            "prompt": ERASE_PROMPT, "size": erase_size(photo.width / photo.height),
            "n": 1, "response_format": "url", "negative_prompt": ERASE_NEGATIVE}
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
