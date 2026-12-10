"""
文件职责：商品宣传图的版面排版与合成（Pillow 实现）。
主要内容：ImageProblem 是图像链路统一的业务异常；decode_image 校验并解码上传图片；font 加载可用的中文字体；layout 依据标题与图内文字自动降级字号生成 Poster 版面；compose 把生成照片裁切填充画布、在底部渐暗文字带上排版标题与文字，输出 JPEG 字节。
"""
import io
import os
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, ImageOps, UnidentifiedImageError

MARGIN = 60


class ImageProblem(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code


def decode_image(raw: bytes) -> Image.Image:
    try:
        with Image.open(io.BytesIO(raw)) as image:
            if not (15 <= min(image.size) and image.width * image.height <= 36_000_000):
                raise ValueError("dimensions")
            return ImageOps.exif_transpose(image).convert("RGB")
    except (OSError, ValueError, UnidentifiedImageError, Image.DecompressionBombError) as error:
        raise ImageProblem("IMAGE_INVALID", "图片无法解码或尺寸超出范围，请更换图片。") from error


def _load(paths: list[str], size: int):
    for path in filter(None, paths):
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return None


def font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    """A CJK text face; the bold variant is used for headlines and falls back to the regular face."""
    if bold:
        found = _load([os.getenv("IMAGE_FONT_BOLD_PATH"), "msyhbd.ttc", Path(os.getenv("IMAGE_FONT_PATH") or ""),
                       "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
                       "/System/Library/Fonts/PingFang.ttc"], size)
        if found:
            return found
    found = _load([os.getenv("IMAGE_FONT_PATH"), "msyh.ttc",
                   "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
                   "/System/Library/Fonts/PingFang.ttc"], size)
    if found:
        return found
    raise ImageProblem("IMAGE_FONT_UNAVAILABLE", "请在 AI 服务配置可用的中文字体 IMAGE_FONT_PATH。")


def lines_for(text: str, face, width: int) -> list[str]:
    rows, line = [], ""
    for char in text.replace("\n", " "):
        if line and face.getlength(line + char) > width:
            rows.append(line)
            line = ""
        line += char
    if line:
        rows.append(line)
    return rows


def canvas_size(role: str) -> tuple[int, int]:
    return (1200, 1200) if role == "MAIN" else (1200, 1600)


@dataclass
class Poster:
    """A promo image: the photo fills the canvas and the headline and lines sit on a darkened lower band."""
    width: int
    height: int
    heading: ImageFont.FreeTypeFont | None
    body: ImageFont.FreeTypeFont | None
    title_size: int
    body_size: int
    titles: list[str]
    lines: list[str]

    @property
    def block(self) -> int:
        """Height of the text band measured from the bottom edge."""
        return MARGIN + 36 + len(self.titles) * (self.title_size + 16) + len(self.lines) * (self.body_size + 14)


def layout(role: str, title: str, lines_of_text: list[str]) -> Poster:
    width, height = canvas_size(role)
    if not title.strip() and not lines_of_text:
        return Poster(width, height, None, None, 0, 0, [], [])
    for size in (64, 56, 48, 40, 32):
        body_size = round(size * 0.62)
        heading, body = font(size, bold=True), font(body_size)
        titles = lines_for(title, heading, width - 2 * MARGIN)
        lines = [line for text in lines_of_text for line in lines_for(text, body, width - 2 * MARGIN)]
        text_height = 36 + len(titles) * (size + 16) + len(lines) * (body_size + 14)
        if text_height <= height * 0.4:
            break
    else:
        raise ImageProblem("IMAGE_TEXT_TOO_LONG", "选中的标题或图中文字过长，请缩短后再生成。")
    return Poster(width, height, heading, body, size, body_size, titles, lines)


def compose(poster: Poster, photo: Image.Image) -> bytes:
    framed = ImageOps.fit(photo, (poster.width, poster.height), method=Image.Resampling.LANCZOS,
                          centering=(0.5, 0.4))
    if poster.titles or poster.lines:
        # The photo is darkened towards the bottom edge so white text stays readable on any scene.
        fade_from = poster.height - int(poster.block * 1.7)
        fade = Image.linear_gradient("L").resize((poster.width, poster.height - fade_from)).point(lambda v: int(235 * (v / 255) ** 0.5))
        framed.paste(Image.new("RGB", fade.size, "#0c1013"), (0, fade_from), fade)
        draw = ImageDraw.Draw(framed)
        y = poster.height - poster.block
        draw.rounded_rectangle((MARGIN, y + 18, MARGIN + 72, y + 26), 4, fill="#ffffff")
        y += 36
        for line in poster.titles:
            draw.text((MARGIN + 3, y + 4), line, font=poster.heading, fill="#000000", anchor="lt")
            draw.text((MARGIN, y), line, font=poster.heading, fill="#ffffff", anchor="lt")
            y += poster.title_size + 16
        for line in poster.lines:
            draw.text((MARGIN + 2, y + 3), line, font=poster.body, fill="#000000", anchor="lt")
            draw.text((MARGIN, y), line, font=poster.body, fill="#eef1f3", anchor="lt")
            y += poster.body_size + 14
    output = io.BytesIO()
    framed.save(output, format="JPEG", quality=92, optimize=True)
    return output.getvalue()
