"""
测试目标：run_copy_workflow 按商品类别（生鲜/数码/通用）的端到端行为，用 ScriptedModel 模拟模型输出。覆盖：生鲜事实按模板字段筛选并记录节点、数码续航无依据触发一次改写、产地缺失改写后仍失败、数值/型号/接口/平台不可借用无关证据、改写失败时保留上下文与节点错误、渠道决定字段优先级且上下文预算不截断整条事实。
"""
import json
import unittest
from types import SimpleNamespace

from app.schemas import CopyGenerationRequest
from app.workflow import run_copy_workflow


class ScriptedModel:
    model_name = "fixture-copy"
    temperature = 0.2
    request_timeout = 8

    def __init__(self, *candidates):
        self.candidates = iter(candidates)
        self.prompts = []

    def invoke(self, messages):
        self.prompts.append(messages[-1].content)
        return SimpleNamespace(content=json.dumps(next(self.candidates), ensure_ascii=False))


def candidate(body, *fact_ids):
    return {"copy_title": "商品推荐", "copy_body": body, "hashtags": [], "fact_ids": fact_ids}


def request(category, facts, channel="电商详情页"):
    return CopyGenerationRequest.model_validate({
        "task_id": "gen_sample",
        "product": {"id": "demo", "name": "演示商品", "category": category,
                    "confirmed_facts": [{"id": key, "name": name, "value": value} for key, name, value in facts]},
        "campaign": {"id": "campaign", "name": "样例活动", "objective": "介绍商品",
                     "target_audience": "顾客", "channels": [channel], "theme": "新品"},
        "copy_tone": "PROFESSIONAL",
    })


class CategoryWorkflowTests(unittest.TestCase):
    def test_fresh_selects_applicable_facts_and_records_a_direct_pass(self):
        model = ScriptedModel(candidate("每盒300克，请冷藏保存。", "size", "storage"))
        data = request("水果/生鲜", [("size", "规格", "300克/盒"), ("storage", "储存条件", "冷藏"),
                                   ("port", "充电接口", "USB-C")])
        result = run_copy_workflow(data, lambda: model)
        self.assertEqual("SUCCEEDED", result["status"])
        trace = result["workflow_trace"]
        self.assertEqual("fresh", trace.category)
        self.assertEqual({"size", "storage"}, {f.id for f in trace.selected_facts})
        self.assertEqual(["size", "storage"], trace.cited_fact_ids)
        self.assertEqual(("fixture-copy", 0.2, 8), (trace.model.name, trace.model.temperature, trace.model.timeout_seconds))
        self.assertNotIn("USB-C", model.prompts[0])
        self.assertIn("check_fresh_copy", [s.node_key for s in result["executions"]])
        self.assertEqual([], trace.rewrite_reasons)

    def test_digital_rewrites_only_after_an_unsupported_battery_claim(self):
        model = ScriptedModel(candidate("USB-C 充电，续航24小时。", "port"),
                              candidate("配有 USB-C 充电接口。", "port"))
        result = run_copy_workflow(request("电子数码", [("port", "充电接口", "USB-C")]), lambda: model)
        self.assertEqual("SUCCEEDED", result["status"])
        self.assertEqual(2, len(model.prompts))
        self.assertIn("续航", model.prompts[1])
        self.assertIn("续航", " ".join(result["workflow_trace"].rewrite_reasons))
        self.assertEqual(["prepare_context", "generate_copy", "check_digital_copy", "rewrite_copy",
                          "check_digital_copy", "finalize_result"], [s.node_key for s in result["executions"]])

    def test_missing_origin_stops_after_one_unsuccessful_rewrite(self):
        bad = candidate("来自丹东的草莓，冷藏保存。", "storage")
        model = ScriptedModel(bad, bad)
        result = run_copy_workflow(request("生鲜", [("storage", "储存条件", "冷藏")]), lambda: model)
        self.assertEqual("QUALITY_CHECK_FAILED", result["error_code"])
        self.assertEqual(2, len(model.prompts))
        self.assertTrue(any(not c.passed and "产地" in c.message for c in result["quality_checks"]))

    def test_unconfirmed_numbers_and_devices_cannot_borrow_unrelated_evidence(self):
        cases = [
            ("数码", [("port", "充电接口", "USB-C")], candidate("支持 Lightning 接口。", "port")),
            ("数码", [("fit", "兼容性", "Android")], candidate("适配 iOS。", "fit")),
            ("耳机", [("model", "型号", "D1")], candidate("型号 D2。", "model")),
            ("数码", [("battery", "续航", "8小时")], candidate("续航二十四小时。", "battery")),
            ("数码", [("port", "接口", "USB-C")], candidate("兼容主流设备。", "port")),
            ("生鲜", [("size", "规格", "350克/盒")], candidate("每盒50克。", "size")),
        ]
        for category, facts, bad in cases:
            with self.subTest(body=bad["copy_body"]):
                model = ScriptedModel(bad, bad)
                result = run_copy_workflow(request(category, facts), lambda: model)
                self.assertEqual("QUALITY_CHECK_FAILED", result["error_code"])

    def test_failed_revision_keeps_the_completed_context_and_node_error(self):
        model = ScriptedModel(candidate("续航24小时。", "port"))
        result = run_copy_workflow(request("数码", [("port", "充电接口", "USB-C")]), lambda: model)
        self.assertEqual("MODEL_RESPONSE_INVALID", result["error_code"])
        self.assertEqual("port", result["workflow_trace"].selected_facts[0].id)
        self.assertTrue(result["workflow_trace"].rewrite_reasons)
        self.assertEqual(("rewrite_copy", "FAILED"),
                         (result["executions"][-1].node_key, result["executions"][-1].status))

    def test_channel_priority_and_budget_keep_whole_facts(self):
        facts = [(str(n), "规格" if n % 2 == 0 else "口感", "示" * 900 + str(n)) for n in range(16)]
        def run(channel):
            model = ScriptedModel(candidate("欢迎查看这款商品。"))
            result = run_copy_workflow(request("生鲜", facts, channel), lambda: model)
            self.assertEqual("SUCCEEDED", result["status"])
            trace = result["workflow_trace"]
            self.assertGreater(trace.omitted_fact_count, 0)
            self.assertLessEqual(len(model.prompts[0]), 6000)
            for fact in trace.selected_facts:
                self.assertEqual(facts[int(fact.id)][2], fact.value)
            return trace.selected_facts[0].name
        self.assertEqual("规格", run("电商详情页"))
        self.assertEqual("口感", run("小红书"))
