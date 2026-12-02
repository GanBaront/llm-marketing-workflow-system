"""
测试目标：main.py 的 FastAPI HTTP 层。覆盖：/health 免认证访问、内部生成端点的 token 认证（未携带 token 返回 401、未配置 AI_INTERNAL_TOKEN 返回 503 且不泄露配置值）、授权请求返回结构化的工作流结果。
"""
import os
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient

from app.main import app


class ApiTests(unittest.TestCase):
    def setUp(self):
        self.client = TestClient(app)

    def test_health_does_not_require_internal_credentials(self):
        self.assertEqual(200, self.client.get("/health").status_code)

    def test_generation_requires_configured_internal_token(self):
        payload = {"task_id": "gen_test", "product": {"id": "p1", "name": "商品"}, "copy_tone": "WARM"}
        with patch.dict(os.environ, {"AI_INTERNAL_TOKEN": "secret-token"}):
            response = self.client.post("/internal/v1/generation/copy", json=payload)
        self.assertEqual(401, response.status_code)
        self.assertNotIn("secret-token", response.text)

    def test_generation_rejects_missing_token_configuration(self):
        payload = {"task_id": "gen_test", "product": {"id": "p1", "name": "商品"}, "copy_tone": "WARM"}
        with patch.dict(os.environ):
            os.environ.pop("AI_INTERNAL_TOKEN", None)
            response = self.client.post("/internal/v1/generation/copy", json=payload)
        self.assertEqual(503, response.status_code)

    def test_authorized_request_returns_structured_workflow_result(self):
        payload = {"task_id": "gen_test", "product": {"id": "p1", "name": "商品"}, "copy_tone": "WARM"}
        result = {
            "status": "SUCCEEDED",
            "candidate": {"copy_title": "暖心好物", "copy_body": "温暖日常。", "hashtags": [], "fact_ids": []},
            "quality_checks": [],
            "executions": [],
            "error_code": None,
            "error_message": None,
        }
        with patch.dict(os.environ, {"AI_INTERNAL_TOKEN": "internal-test-token"}):
            with patch("app.main.run_copy_workflow", return_value=result):
                response = self.client.post(
                    "/internal/v1/generation/copy",
                    json=payload,
                    headers={"X-Internal-Token": "internal-test-token"},
                )

        self.assertEqual(200, response.status_code)
        self.assertEqual("SUCCEEDED", response.json()["status"])
        self.assertEqual("暖心好物", response.json()["candidate"]["copy_title"])


if __name__ == "__main__":
    unittest.main()
