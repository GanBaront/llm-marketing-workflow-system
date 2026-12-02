"""
测试目标：cutout.py 一键抠图（AI 生图白底重绘 + 白底转透明）。覆盖：提取主体重绘纯白背景的提示词要素与负面提示词、横图/方图画布选择、白底成图同时返回透明 PNG（RGBA、背景透明、主体不透明）与白底 JPEG、成图非纯白背景报 IMAGE_MODEL_INVALID_OUTPUT、缺少成图地址报 IMAGE_MODEL_INVALID_OUTPUT、无法解码参考图报 IMAGE_INVALID。
"""
import base64
import io
import unittest
from unittest.mock import patch

from PIL import Image

from app import bailian_images, cutout
from app.image_layout import ImageProblem
from app.cutout import CutoutRequest


def white_background_photo() -> bytes:
    """A fake model answer: a product-red square centered on a pure-white backdrop."""
    photo = Image.new("RGB", (200, 150), "#ffffff")
    for x in range(60, 140):
        for y in range(40, 110):
            photo.putpixel((x, y), (200, 40, 40))
    output = io.BytesIO()
    photo.save(output, format="PNG")
    return output.getvalue()


class CutoutTests(unittest.TestCase):
    def setUp(self):
        photo = io.BytesIO()
        Image.new("RGB", (1200, 900), "#8899aa").save(photo, format="PNG")
        self.request = CutoutRequest(reference=base64.b64encode(photo.getvalue()).decode())
        self.photo = white_background_photo()

    def test_cutout_prompts_the_image_model_to_redraw_on_pure_white(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo) as download:
            result = cutout.cutout(self.request)
        path, payload = call.call_args.args
        self.assertEqual(("images/generations", bailian_images.IMAGE_MODEL), (path, payload["model"]))
        # 1200x900 is landscape enough for the wide canvas.
        self.assertEqual("1472x1104", payload["size"])
        for expected in ("提取参考图中的商品主体", "纯白", "阴影", "倒影", "不得改变", "印刷的文字", "留白"):
            self.assertIn(expected, payload["prompt"])
        self.assertIn("阴影", payload["negative_prompt"])
        self.assertIn("改变颜色", payload["negative_prompt"])
        self.assertEqual(bailian_images.IMAGE_MODEL, result["model"])
        self.assertEqual((200, 150), (result["width"], result["height"]))
        self.assertEqual(base64.b64encode(self.photo).decode(), result["jpeg"])
        transparent = Image.open(io.BytesIO(base64.b64decode(result["png"])))
        self.assertEqual("RGBA", transparent.mode)
        # The backdrop is transparent, the product itself stays opaque.
        self.assertEqual(0, transparent.getpixel((5, 5))[3])
        self.assertEqual(255, transparent.getpixel((100, 75))[3])
        download.assert_called_once_with("https://oss.aliyuncs.com/a")

    def test_square_photos_ask_for_the_square_canvas(self):
        square = io.BytesIO()
        Image.new("RGB", (900, 900), "#8899aa").save(square, format="PNG")
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo):
            cutout.cutout(CutoutRequest(reference=base64.b64encode(square.getvalue()).decode()))
        self.assertEqual("1328x1328", call.call_args.args[1]["size"])

    def test_a_busy_background_fails_instead_of_returning_an_opaque_transparent_png(self):
        busy = io.BytesIO()
        Image.new("RGB", (300, 300), "#8899aa").save(busy, format="PNG")
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}), \
             patch.object(bailian_images, "fetch_result", return_value=busy.getvalue()), \
             self.assertRaises(ImageProblem) as raised:
            cutout.cutout(self.request)
        self.assertEqual("IMAGE_MODEL_INVALID_OUTPUT", raised.exception.code)

    def test_cutout_reports_a_missing_output_url(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": []}), \
             self.assertRaises(ImageProblem) as raised:
            cutout.cutout(self.request)
        self.assertEqual("IMAGE_MODEL_INVALID_OUTPUT", raised.exception.code)

    def test_undecodable_reference_is_rejected(self):
        with self.assertRaises(ImageProblem) as raised:
            cutout.cutout(CutoutRequest(reference=base64.b64encode(b"not an image").decode()))
        self.assertEqual("IMAGE_INVALID", raised.exception.code)


if __name__ == "__main__":
    unittest.main()
