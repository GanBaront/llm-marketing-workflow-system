"""
测试目标：多平台文案生成与平台质量检查。覆盖：单平台 brief 使用各自风格指南并保留附加要求、活动渠道控制平台列表且缺篇触发改写、check_platform_sections 校验分篇顺序/空篇/重复/多余平台、表面工艺不能作为防滑或包装件数依据、已确认的优惠表述可以使用。
"""
import json
import unittest

from app.copy_platforms import check_platform_sections
from app.workflow import run_copy_workflow
from test_category_workflow import ScriptedModel, candidate, request


PLATFORMS = ["小红书", "抖音电商", "微信视频号", "拼多多电商", "淘宝电商"]


class RecordingModel(ScriptedModel):
    def invoke(self, messages):
        self.system = messages[0].content
        return super().invoke(messages)


class PlatformCopyTests(unittest.TestCase):
    def test_single_platform_uses_its_own_guide_and_preserves_extra_requirements(self):
        for name, marker in zip(PLATFORMS, ["种草笔记", "短视频口播", "家里人", "购买清单", "搜索标题"]):
            with self.subTest(name=name):
                data = request("杯具", []).model_copy(update={
                    "campaign": None, "requirements": f"按平台分别写一段文案并标出平台名（{name}）。强调通勤"})
                model = RecordingModel(candidate("通勤路上，带上自己的水杯。"))
                result = run_copy_workflow(data, lambda: model)
                self.assertEqual("SUCCEEDED", result["status"])
                self.assertEqual([name], result["workflow_trace"].channels)
                self.assertEqual("强调通勤", json.loads(model.prompts[0])["requirements"])
                self.assertIn(marker, model.system)
                self.assertTrue(all(other + "：" not in model.system for other in PLATFORMS if other != name))

    def test_campaign_controls_platforms_and_missing_sections_trigger_rewrite(self):
        data = request("杯具", [])
        data.campaign.channels = PLATFORMS
        data.requirements = "按平台分别写一段文案并标出平台名（微博）。"
        body = "\n\n".join(f"【{name}】\n{copy}" for name, copy in zip(PLATFORMS, [
            "我挑通勤水杯时，先看看自己的包有多大✨", "出门带哪个杯？先看看包里的空间！",
            "家里人出门前，可以一起把水备好。", "出门喝水，按需选杯。", "搜索标题：便携保温杯 通勤随行杯"]))
        model = RecordingModel(candidate("漏写平台"), candidate(body))
        result = run_copy_workflow(data, lambda: model)
        self.assertEqual("SUCCEEDED", result["status"])
        self.assertEqual(PLATFORMS, result["workflow_trace"].channels)
        self.assertTrue(result["workflow_trace"].rewrite_reasons)
        self.assertEqual(2, len(model.prompts))
        self.assertIn("搜索货架", model.system)

    def test_wrong_order_extra_empty_or_duplicate_copy_fails(self):
        channels = ["淘宝电商", "小红书"]
        for body in ("【小红书】\n甲\n【淘宝电商】\n乙", "【淘宝电商】\n甲\n【小红书】",
                     "【淘宝电商】\n甲\n【小红书】\n甲", "【淘宝电商】\n甲\n【小红书】\n乙\n【微博】\n丙"):
            with self.subTest(body=body):
                self.assertFalse(check_platform_sections(body, channels)[0].passed)

    def test_surface_finish_is_not_evidence_for_grip_or_pack_size(self):
        data = request("杯具", [("finish", "杯身", "磨砂杯身")], "拼多多电商")
        model = RecordingModel(candidate("磨砂杯身，手拿不打滑，单只装，包邮。", "finish"),
                               candidate("杯身采用磨砂表面。", "finish"))
        result = run_copy_workflow(data, lambda: model)
        self.assertEqual("SUCCEEDED", result["status"])
        self.assertEqual(2, len(model.prompts))
        for phrase in ["不打滑", "单只装", "包邮"]:
            self.assertIn(phrase, model.prompts[1])

    def test_confirmed_offer_can_be_used(self):
        data = request("杯具", [("pack", "包装", "单只装"), ("ship", "运费", "包邮")], "拼多多电商")
        model = RecordingModel(candidate("单只装，包邮。", "pack", "ship"))
        self.assertEqual("SUCCEEDED", run_copy_workflow(data, lambda: model)["status"])
