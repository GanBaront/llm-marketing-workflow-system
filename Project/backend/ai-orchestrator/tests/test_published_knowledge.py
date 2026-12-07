"""
测试目标：published_knowledge 注入文案工作流（copy_knowledge.include_knowledge）。覆盖：仅匹配类别与渠道的资料进入提示词与 workflow_trace、知识 id 不能作为商品事实引用、事实优先于知识的预算占用且长指导被截断。
"""
import json
import unittest

from app.schemas import CopyGenerationRequest
from app.workflow import run_copy_workflow
from test_category_workflow import ScriptedModel, candidate, request


def doc(article, category, body, channel=None):
    return {"article_id": article, "category": category, "version": 2, "title": "表达规范",
            "body": body, "channel": channel}


def with_knowledge(docs, facts=(("f1", "规格", "300克"),)):
    data = request("生鲜水果", facts, "小红书").model_dump()
    data["published_knowledge"] = docs
    return CopyGenerationRequest.model_validate(data)


class PublishedKnowledgeTests(unittest.TestCase):
    def test_only_matching_published_material_reaches_prompt_and_trace(self):
        model = ScriptedModel(candidate("每盒300克。", "f1"))
        data = with_knowledge([doc("fresh-guide", "fresh", "先写规格。\n\n建议给出核对提示。", "小红书"),
                               doc("electronics", "digital", "仅面向电子数码。"),
                               doc("detail", "fresh", "仅面向电商详情页。", "电商详情页")])
        result = run_copy_workflow(data, lambda: model)
        self.assertEqual("SUCCEEDED", result["status"])
        inputs = json.loads(model.prompts[0])
        sources = [s.model_dump() for s in result["workflow_trace"].knowledge_sources]
        self.assertEqual(sources, inputs["category_knowledge"])
        self.assertEqual([("fresh-guide", 2, 1), ("fresh-guide", 2, 2)],
                         [(s["article_id"], s["version"], s["chunk_index"]) for s in sources])
        self.assertEqual(["f1"], result["workflow_trace"].cited_fact_ids)

    def test_custom_category_reaches_prompt(self):
        data = request("服装", []).model_dump()
        data["published_knowledge"] = [doc("clothes", "服装", "描述面料。"), doc("other", "家居", "描述尺寸。")]
        model = ScriptedModel(candidate("欢迎了解商品。"))
        run_copy_workflow(CopyGenerationRequest.model_validate(data), lambda: model)
        sources = json.loads(model.prompts[0]).get("category_knowledge", [])
        self.assertEqual(["clothes"], [s["article_id"] for s in sources])

    def test_knowledge_ids_cannot_be_cited_as_product_facts(self):
        bad = candidate("商品推荐。", "fresh-guide")
        model = ScriptedModel(bad, bad)
        result = run_copy_workflow(with_knowledge([doc("fresh-guide", "fresh", "建议核对产地。")]), lambda: model)
        self.assertEqual("QUALITY_CHECK_FAILED", result["error_code"])
        self.assertEqual([], result["workflow_trace"].cited_fact_ids)

    def test_facts_have_budget_priority_and_long_guidance_is_bounded(self):
        facts = [(str(i), "规格", "甲" * 850 + str(i)) for i in range(7)]
        plain = ScriptedModel(candidate("欢迎了解商品。"))
        guided = ScriptedModel(candidate("欢迎了解商品。"))
        data = with_knowledge([doc("large", "fresh", "看" * 1800)], facts)
        a = run_copy_workflow(data.model_copy(update={"published_knowledge": []}), lambda: plain)
        b = run_copy_workflow(data, lambda: guided)
        self.assertEqual(a["workflow_trace"].selected_facts, b["workflow_trace"].selected_facts)
        self.assertLessEqual(len(guided.prompts[0]), 6000)
        for s in b["workflow_trace"].knowledge_sources:
            self.assertLessEqual(len(s.text), 280)
