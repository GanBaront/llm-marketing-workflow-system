"""Product retouching for the tool workbench: one instruction-based edit by the image model that repairs surface
flaws (rust, stains, scratches, wear) and lifts the lighting, sharpness and material feel, while the prompt pins
the product's shape, colors, packaging text and the framing to the reference. There is no separate detection
step — the model finds the flaws itself."""
import base64
import io

from PIL import Image
from pydantic import BaseModel, Field

from . import bailian_images
from .image_layout import ImageProblem
from .product_images import jpeg_url, reference_photo


class RetouchRequest(BaseModel):
    """`reference` is the same base64 photo the product-image endpoints take; the workbench sends a
    2048-pixel JPEG so the payload stays small."""
    reference: str = Field(min_length=4, max_length=14_000_000)


RETOUCH_PROMPT = (
    "对参考图中的商品做专业级产品精修：提升光照层次与通透感，修复表面的锈迹、污渍、划痕与磨损，"
    "强化材质质感与细节锐度，让商品呈现干净、崭新的货架状态。"
    "商品的外观造型、整体配色、位置和数量不得改变（锈迹、污渍、划痕等瑕疵的修复除外）；"
    "商品包装上原有的印刷文字保持原样；背景、光影方向和构图保持不变，不得新增或重绘任何内容。"
    "真实摄影质感。"
)
RETOUCH_NEGATIVE = "变形的商品, 多个商品, 模糊, 低画质, 改变构图, 改变颜色"


def retouch(request: RetouchRequest) -> dict:
    photo = reference_photo(request.reference)
    body = {"model": bailian_images.IMAGE_MODEL, "image": jpeg_url(photo),
            "prompt": RETOUCH_PROMPT, "size": bailian_images.canvas_for_ratio(photo.width / photo.height),
            "n": 1, "response_format": "url", "negative_prompt": RETOUCH_NEGATIVE}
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
