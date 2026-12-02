"""
测试目标：product_retouch.py 商品精修。覆盖：修复瑕疵与保持外观的提示词要素、负面提示词、横图/方图分别请求宽/方画布、缺少成图地址报 IMAGE_MODEL_INVALID_OUTPUT、无法解码的参考图报 IMAGE_INVALID。
"""
import base64
import io
import unittest
from unittest.mock import patch

from PIL import Image

from app import bailian_images, product_retouch
from app.image_layout import ImageProblem
from app.product_retouch import RetouchRequest


class ProductRetouchTests(unittest.TestCase):
    def setUp(self):
        photo = io.BytesIO()
        Image.new("RGB", (1200, 900), "#8899aa").save(photo, format="PNG")
        self.request = RetouchRequest(reference=base64.b64encode(photo.getvalue()).decode())
        self.photo = photo.getvalue()

    def test_retouch_prompts_the_image_model_to_repair_flaws(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo) as download:
            result = product_retouch.retouch(self.request)
        path, payload = call.call_args.args
        self.assertEqual(("images/generations", bailian_images.IMAGE_MODEL), (path, payload["model"]))
        # 1200x900 is landscape enough for the wide canvas.
        self.assertEqual("1472x1104", payload["size"])
        for expected in ("锈迹", "污渍", "划痕", "光照层次", "材质质感", "不得改变", "印刷文字保持原样", "构图保持不变"):
            self.assertIn(expected, payload["prompt"])
        self.assertIn("改变颜色", payload["negative_prompt"])
        self.assertEqual((base64.b64encode(self.photo).decode(), bailian_images.IMAGE_MODEL, 1200, 900),
                         (result["jpeg"], result["model"], result["width"], result["height"]))
        download.assert_called_once_with("https://oss.aliyuncs.com/a")

    def test_square_photos_ask_for_the_square_canvas(self):
        square = io.BytesIO()
        Image.new("RGB", (900, 900), "#8899aa").save(square, format="PNG")
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=square.getvalue()):
            product_retouch.retouch(RetouchRequest(reference=base64.b64encode(square.getvalue()).decode()))
        self.assertEqual("1328x1328", call.call_args.args[1]["size"])

    def test_retouch_reports_a_missing_output_url(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": []}), \
             self.assertRaises(ImageProblem) as raised:
            product_retouch.retouch(self.request)
        self.assertEqual("IMAGE_MODEL_INVALID_OUTPUT", raised.exception.code)

    def test_undecodable_reference_is_rejected(self):
        with self.assertRaises(ImageProblem) as raised:
            product_retouch.retouch(RetouchRequest(reference=base64.b64encode(b"not an image").decode()))
        self.assertEqual("IMAGE_INVALID", raised.exception.code)


if __name__ == "__main__":
    unittest.main()
