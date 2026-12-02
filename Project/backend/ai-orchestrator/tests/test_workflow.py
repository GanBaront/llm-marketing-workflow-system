"""
测试目标：run_copy_workflow 的核心编排与失败处理，用 FakeModel 模拟模型输出。覆盖：已确认事实进入提示词并记录图节点执行序列、未知事实引用被拒绝、模型异常不暴露供应商信息、模型未配置时返回安全的 MODEL_NOT_CONFIGURED 失败。
"""
import json
import unittest
from types import SimpleNamespace

from app.schemas import CopyGenerationRequest
from app.workflow import run_copy_workflow


class FakeModel:
    def __init__(self, response: str):
        self.response = response
        self.messages = None

    def invoke(self, messages):
        self.messages = messages
        return SimpleNamespace(content=self.response)


def request_with_facts() -> CopyGenerationRequest:
    return CopyGenerationRequest.model_validate({
        "task_id": "gen_test",
        "product": {
            "id": "prd_test",
            "name": "冷萃茶",
            "confirmed_facts": [{"id": "fact_1", "name": "工艺", "value": "低温慢萃"}],
        },
        "copy_tone": "FRESH_NATURAL",
    })


class WorkflowTests(unittest.TestCase):
    def test_passes_confirmed_facts_to_model_and_records_graph_nodes(self):
        model = FakeModel(json.dumps({
            "copy_title": "清爽冷萃",
            "copy_body": "采用低温慢萃工艺，茶香清透。",
            "hashtags": ["冷萃茶"],
            "fact_ids": ["fact_1"],
        }, ensure_ascii=False))

        result = run_copy_workflow(request_with_facts(), lambda: model)

        self.assertEqual("SUCCEEDED", result["status"])
        self.assertEqual(["prepare_context", "generate_copy", "quality_check", "finalize_result"],
                         [item.node_key for item in result["executions"]])
        prompt = model.messages[1].content
        self.assertIn("低温慢萃", prompt)
        self.assertIn('"confirmed_facts"', prompt)

    def test_rejects_unknown_fact_references(self):
        model = FakeModel(json.dumps({
            "copy_title": "冷萃茶",
            "copy_body": "来自高山的优质茶叶。",
            "hashtags": [],
            "fact_ids": ["unknown_fact"],
        }, ensure_ascii=False))

        result = run_copy_workflow(request_with_facts(), lambda: model)

        self.assertEqual("FAILED", result["status"])
        self.assertEqual("QUALITY_CHECK_FAILED", result["error_code"])
        self.assertFalse(result["quality_checks"][0].passed)

    def test_model_failure_does_not_expose_provider_exception(self):
        class FailingModel:
            def invoke(self, _messages):
                raise RuntimeError("secret provider response")

        result = run_copy_workflow(request_with_facts(), FailingModel)

        self.assertEqual("MODEL_RESPONSE_INVALID", result["error_code"])
        self.assertNotIn("secret", result["error_message"].lower())
        self.assertEqual("FAILED", result["executions"][-1].status)

    def test_missing_model_configuration_returns_safe_failure(self):
        from unittest.mock import patch
        from app.workflow import create_chat_model

        with patch.dict("os.environ", {}, clear=True):
            result = run_copy_workflow(request_with_facts(), create_chat_model)

        self.assertEqual("MODEL_NOT_CONFIGURED", result["error_code"])
        self.assertIn("尚未配置", result["error_message"])


if __name__ == "__main__":
    unittest.main()
