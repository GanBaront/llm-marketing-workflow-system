"""
测试目标：chat_models.py 的视觉模型配置与调用。覆盖：缺少 API Key 或 Base URL 不合规时报 IMAGE_MODEL_NOT_CONFIGURED 且不发起请求、合法配置构建指定视觉模型、invoke_vision 发送图片与指令并返回内容与模型名、供应商错误（401/429）映射为不同 ImageProblem 错误码、未知异常保留通用错误码。
"""
import os
import unittest
from unittest.mock import patch

import httpx
from openai import AuthenticationError, RateLimitError

from app import chat_models
from app.image_layout import ImageProblem

CONFIG = {"DASHSCOPE_API_KEY": "test-only",
          "DASHSCOPE_BASE_URL": "https://demo.cn-beijing.maas.aliyuncs.com/compatible-mode/v1"}


def provider_error(status: int) -> AuthenticationError:
    response = httpx.Response(status, request=httpx.Request("POST", CONFIG["DASHSCOPE_BASE_URL"] + "/chat/completions"))
    return AuthenticationError("provider rejected", response=response, body=None)


class VisionChatModelTests(unittest.TestCase):
    def test_missing_credentials_are_reported_before_any_request(self):
        with patch.dict(os.environ, {"DASHSCOPE_API_KEY": ""}), patch("langchain_openai.ChatOpenAI") as factory:
            with self.assertRaises(ImageProblem) as caught:
                chat_models.vision_chat_model()
        self.assertEqual("IMAGE_MODEL_NOT_CONFIGURED", caught.exception.code)
        factory.assert_not_called()

    def test_base_url_must_be_a_bailian_compatible_endpoint(self):
        for base in ("", "http://demo.aliyuncs.com/compatible-mode/v1", "https://example.com/v1",
                     "https://demo.aliyuncs.com/compatible-mode/v1?extra=1"):
            with self.subTest(base=base), patch.dict(os.environ, {"DASHSCOPE_API_KEY": "k", "DASHSCOPE_BASE_URL": base}), \
                 patch("langchain_openai.ChatOpenAI") as factory:
                with self.assertRaises(ImageProblem) as caught:
                    chat_models.vision_chat_model()
            self.assertEqual("IMAGE_MODEL_NOT_CONFIGURED", caught.exception.code)
            factory.assert_not_called()

    def test_valid_configuration_builds_the_configured_vision_model(self):
        config = dict(CONFIG, DASHSCOPE_VISION_MODEL="qwen3-vl-max")
        with patch.dict(os.environ, config), patch("langchain_openai.ChatOpenAI") as factory:
            chat_models.vision_chat_model()
        self.assertEqual("qwen3-vl-max", factory.call_args.kwargs["model"])
        self.assertEqual(CONFIG["DASHSCOPE_BASE_URL"], factory.call_args.kwargs["base_url"])
        self.assertEqual("test-only", factory.call_args.kwargs["api_key"])


class InvokeVisionTests(unittest.TestCase):
    def test_sends_the_photo_and_instructions_and_returns_content_and_model(self):
        captured = {}

        class FakeModel:
            model_name = "test-vision"

            def invoke(self, messages, **kwargs):
                captured["messages"] = messages
                return type("Reply", (), {"content": "看到一只耳机"})()

        with patch.dict(os.environ, CONFIG), patch("langchain_openai.ChatOpenAI", return_value=FakeModel()):
            content, model = chat_models.invoke_vision("data:image/jpeg;base64,aGVsbG8=", "看图")
        self.assertEqual(("看到一只耳机", "test-vision"), (content, model))
        parts = captured["messages"][0].content
        self.assertEqual("image_url", parts[0]["type"])
        self.assertTrue(parts[0]["image_url"]["url"].startswith("data:image/jpeg;base64,"))
        self.assertEqual("看图", parts[1]["text"])

    def test_provider_errors_are_mapped_to_distinct_codes(self):
        class Failing:
            model_name = "test-vision"

            def __init__(self, error):
                self.error = error

            def invoke(self, messages, **kwargs):
                raise self.error

        for error, code in ((provider_error(401), "DASHSCOPE_INVALID_API_KEY"),
                            (RateLimitError("limited", response=httpx.Response(429, request=httpx.Request(
                                "POST", CONFIG["DASHSCOPE_BASE_URL"])), body=None), "DASHSCOPE_RATE_LIMIT")):
            with self.subTest(code=code), patch.dict(os.environ, CONFIG), \
                 patch("langchain_openai.ChatOpenAI", return_value=Failing(error)):
                with self.assertRaises(ImageProblem) as caught:
                    chat_models.invoke_vision("data:image/jpeg;base64,aGVsbG8=", "看图")
            self.assertEqual(code, caught.exception.code)

    def test_unexpected_failures_keep_a_generic_code(self):
        class Broken:
            model_name = "test-vision"

            def invoke(self, messages, **kwargs):
                raise RuntimeError("boom")

        with patch.dict(os.environ, CONFIG), patch("langchain_openai.ChatOpenAI", return_value=Broken()):
            with self.assertRaises(ImageProblem) as caught:
                chat_models.invoke_vision("data:image/jpeg;base64,aGVsbG8=", "看图")
        self.assertEqual("DASHSCOPE_REQUEST_FAILED", caught.exception.code)


if __name__ == "__main__":
    unittest.main()
