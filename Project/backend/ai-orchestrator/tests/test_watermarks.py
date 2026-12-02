"""
测试目标：watermarks.py 水印擦除。覆盖：擦除各类叠加营销元素（水印、品牌名、LOGO 贴、角标等）的提示词要素与负面提示词、横图/方图画布选择、缺少成图地址报 IMAGE_MODEL_INVALID_OUTPUT、无法解码参考图报 IMAGE_INVALID。
"""
import base64
import io
import unittest
from unittest.mock import patch

from PIL import Image

from app import bailian_images, watermarks
from app.image_layout import ImageProblem
from app.watermarks import EraseRequest


class WatermarkEraseTests(unittest.TestCase):
    def setUp(self):
        photo = io.BytesIO()
        Image.new("RGB", (1200, 900), "#8899aa").save(photo, format="PNG")
        self.request = EraseRequest(reference=base64.b64encode(photo.getvalue()).decode())
        self.photo = photo.getvalue()

    def test_erase_prompts_the_image_model_to_clean_every_overlay(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo) as download:
            result = watermarks.erase(self.request)
        path, payload = call.call_args.args
        self.assertEqual(("images/generations", bailian_images.IMAGE_MODEL), (path, payload["model"]))
        # 1200x900 is landscape enough for the wide canvas.
        self.assertEqual("1472x1104", payload["size"])
        for expected in ("水印", "品牌名", "LOGO 贴", "角标", "宣传标题", "底部", "四角", "自然补全",
                         "不得改变", "印刷的文字保持原样"):
            self.assertIn(expected, payload["prompt"])
        self.assertIn("变形的商品", payload["negative_prompt"])
        self.assertNotIn(", 文字,", payload["negative_prompt"])
        self.assertEqual((base64.b64encode(self.photo).decode(), bailian_images.IMAGE_MODEL, 1200, 900),
                         (result["jpeg"], result["model"], result["width"], result["height"]))
        download.assert_called_once_with("https://oss.aliyuncs.com/a")

    def test_square_photos_ask_for_the_square_canvas(self):
        square = io.BytesIO()
        Image.new("RGB", (900, 900), "#8899aa").save(square, format="PNG")
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=square.getvalue()):
            watermarks.erase(EraseRequest(reference=base64.b64encode(square.getvalue()).decode()))
        self.assertEqual("1328x1328", call.call_args.args[1]["size"])

    def test_erase_reports_a_missing_output_url(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": []}), \
             self.assertRaises(ImageProblem) as raised:
            watermarks.erase(self.request)
        self.assertEqual("IMAGE_MODEL_INVALID_OUTPUT", raised.exception.code)

    def test_undecodable_reference_is_rejected(self):
        with self.assertRaises(ImageProblem) as raised:
            watermarks.erase(EraseRequest(reference=base64.b64encode(b"not an image").decode()))
        self.assertEqual("IMAGE_INVALID", raised.exception.code)


if __name__ == "__main__":
    unittest.main()
