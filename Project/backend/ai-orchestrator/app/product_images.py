"""
文件职责：商品宣传图生成的端到端流程（LangGraph 编排）。
主要内容：ImageRequest/AnalysisRequest/Focus 等 pydantic 请求模型（Focus 校验近景框）；analyze 调用 bailian_images.analyze_photo 产出图片方案；prepare→edit→typeset 三节点 StateGraph——prepare 组装模型输入（近景模块按 focus 框裁局部），edit 调用图像模型生成照片，typeset 排版合成；render_image 是入口，返回 base64 JPEG 与尺寸信息。
"""
import base64
import io
from typing import Literal, TypedDict

from langgraph.graph import END, START, StateGraph
from PIL import Image
from pydantic import BaseModel, Field, field_validator

from . import bailian_images
from .image_layout import ImageProblem, Poster, compose, decode_image, layout
from .schemas import ConfirmedFact

ImageRole = Literal["MAIN", "SELLING_POINT", "SCENE", "DETAIL", "SPEC", "COMPARISON", "STEPS", "INGREDIENTS",
                    "BRAND_STORY", "SERVICE"]
ROLES = ("MAIN", "SELLING_POINT", "SCENE", "DETAIL", "SPEC", "COMPARISON", "STEPS", "INGREDIENTS", "BRAND_STORY", "SERVICE")
# Longest side of the photo sent to a model, and of the copy a close-up is cut from at full resolution.
MODEL_SIDE = 2048
CROP_SIDE = 4096
MIN_CROP_SIDE = 768


class Reference(BaseModel):
    reference: str = Field(min_length=4, max_length=14_000_000)


class Focus(BaseModel):
    """The part of the photo a close-up module zooms into: a box in thousandths of the photo's width and height,
    and the name of the part. A box that is too small, too large or reversed is not a detail and is rejected."""
    box: list[int] = Field(min_length=4, max_length=4)
    subject: str = Field(min_length=1, max_length=40)

    @field_validator("box")
    @classmethod
    def _is_a_part(cls, box: list[int]) -> list[int]:
        x1, y1, x2, y2 = box
        if not (0 <= x1 < x2 <= 1000 and 0 <= y1 < y2 <= 1000 and x2 - x1 >= 60 and y2 - y1 >= 60
                and (x2 - x1) * (y2 - y1) <= 600_000):
            raise ValueError("not a usable part")
        return box


class ImageRequest(Reference):
    role: ImageRole
    product_name: str = Field(min_length=1, max_length=200)
    description: str = Field(default="", max_length=1000)
    title: str = Field(min_length=1, max_length=80)
    text: str = Field(default="", max_length=160)
    facts: list[ConfirmedFact] = Field(default_factory=list, max_length=6)
    composition: str | None = Field(default=None, max_length=200)
    focus: Focus | None = None


class AnalysisRequest(Reference):
    """`description` is whatever the merchant typed, e.g. "女士拖鞋"; the analysis expands it into a full image prompt.

    `roles` are the modules the merchant selected; the plan then has one shot for each of them, in that order.
    """
    product_name: str = Field(min_length=1, max_length=200)
    description: str = Field(default="", max_length=500)
    facts: list[ConfirmedFact] = Field(default_factory=list, max_length=6)
    roles: list[ImageRole] | None = Field(default=None, max_length=len(ROLES))


def _shrink(photo: Image.Image, side: int) -> Image.Image:
    photo.thumbnail((side, side), Image.Resampling.LANCZOS)
    return photo


def _decode(encoded: str) -> bytes:
    try:
        raw = base64.b64decode(encoded, validate=True)
    except ValueError as error:
        raise ImageProblem("IMAGE_INVALID", "原图内容无法解码。") from error
    if len(raw) > 10 * 1024 * 1024:
        raise ImageProblem("IMAGE_INVALID", "原图不能超过 10 MB。")
    return raw


def jpeg_url(photo: Image.Image) -> str:
    output = io.BytesIO()
    photo.save(output, format="JPEG", quality=94)
    return "data:image/jpeg;base64," + base64.b64encode(output.getvalue()).decode("ascii")


def reference_photo(encoded: str) -> Image.Image:
    """The uploaded photo, upright and small enough to send to a model."""
    return _shrink(decode_image(_decode(encoded)), MODEL_SIDE)


def reference_url(encoded: str) -> str:
    return jpeg_url(reference_photo(encoded))


def focus_crop(photo: Image.Image, box: list[int], aspect: float) -> Image.Image:
    """The part of `photo` inside `box` (thousandths of its width and height), with a little room around it so the
    model sees where the part sits, widened to the canvas `aspect` so it is framed as the shot will be."""
    width, height = photo.size
    cx, cy = (box[0] + box[2]) * width / 2000, (box[1] + box[3]) * height / 2000
    cw, ch = (box[2] - box[0]) * width / 1000 * 1.24, (box[3] - box[1]) * height / 1000 * 1.24
    if cw / ch < aspect:
        cw = ch * aspect
    else:
        ch = cw / aspect
    cw, ch = min(cw, width), min(ch, height)
    if cw / ch < aspect:
        ch = cw / aspect
    elif cw / ch > aspect:
        cw = ch * aspect
    left = min(max(cx - cw / 2, 0), width - cw)
    top = min(max(cy - ch / 2, 0), height - ch)
    part = photo.crop((round(left), round(top), round(left + cw), round(top + ch)))
    # A small part of a small photo has few pixels; the model works better from a larger copy of it.
    if min(part.size) < MIN_CROP_SIDE:
        grow = MIN_CROP_SIDE / min(part.size)
        part = part.resize((round(part.width * grow), round(part.height * grow)), Image.Resampling.LANCZOS)
    return part


def model_input(encoded: str, role: str, focus: Focus | None, aspect: float) -> str:
    """The photo the image model edits: the framed part for a close-up module, otherwise the whole photo."""
    if focus and role in bailian_images.CLOSEUP_ROLES:
        return jpeg_url(focus_crop(_shrink(decode_image(_decode(encoded)), CROP_SIDE), focus.box, aspect))
    return reference_url(encoded)


def analyze(request: AnalysisRequest) -> dict:
    """Describe what is visible and propose one shot per selected module using only the confirmed facts.

    Close-up modules also get the part of the product they zoom into."""
    photo = reference_photo(request.reference)
    return bailian_images.analyze_photo(jpeg_url(photo), request.product_name, request.facts,
                                        request.description, request.roles, size=photo.size)


class ImageState(TypedDict, total=False):
    request: ImageRequest
    reference_url: str
    poster: Poster
    photo: Image.Image
    model: str
    jpeg: str
    width: int
    height: int


def prepare(state: ImageState):
    request = state["request"]
    lines = [line.strip() for line in request.text.splitlines() if line.strip()]
    poster = layout(request.role, request.title, lines)
    return {"reference_url": model_input(request.reference, request.role, request.focus, poster.width / poster.height),
            "poster": poster}


def edit(state: ImageState):
    request = state["request"]
    closeup = (request.focus.subject
               if request.focus and request.role in bailian_images.CLOSEUP_ROLES else None)
    raw, model = bailian_images.generate_photo(state["reference_url"], request, closeup)
    return {"photo": decode_image(raw), "model": model}


def typeset(state: ImageState):
    poster = state["poster"]
    jpg = compose(poster, state["photo"])
    return {"jpeg": base64.b64encode(jpg).decode("ascii"), "width": poster.width, "height": poster.height}


_graph = StateGraph(ImageState)
_graph.add_sequence([prepare, edit, typeset])
_graph.add_edge(START, "prepare")
_graph.add_edge("typeset", END)
workflow = _graph.compile()


def render_image(request: ImageRequest):
    result = workflow.invoke({"request": request})
    return {key: result[key] for key in ("jpeg", "model", "width", "height")}
