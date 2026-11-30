import base64
import io
import os
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient
from PIL import Image, ImageFont

from app import bailian_images, product_images
from app.image_layout import ImageProblem
from app.main import app
from app.product_images import ImageRequest, reference_url, render_image
from app.schemas import ConfirmedFact


class ProductImageTests(unittest.TestCase):
    def setUp(self):
        photo = io.BytesIO()
        Image.new("RGB", (100, 80), "#678955").save(photo, format="PNG")
        self.photo = photo.getvalue()
        self.payload = dict(reference=base64.b64encode(self.photo).decode(), role="MAIN", product_name="D1",
                            title="D1 earbuds", text="USB-C 快充\n单只 4 克", facts=[dict(id="4", name="Port", value="USB-C")])
        self.request = ImageRequest(**self.payload)

    def test_compatible_image_request_downloads_one_signed_output_without_credentials(self):
        source = reference_url(self.request.reference)
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo) as download:
            raw, model = bailian_images.generate_photo(source, self.request)
        path, payload = call.call_args.args
        self.assertEqual(("images/generations", bailian_images.IMAGE_MODEL, "url", 1, bailian_images.MODEL_SIZES["MAIN"]),
                         (path, payload["model"], payload["response_format"], payload["n"], payload["size"]))
        self.assertEqual(source, payload["image"])
        self.assertIn("USB-C", payload["prompt"])
        self.assertIn(bailian_images.ROLE_SCENES["MAIN"], payload["prompt"])
        self.assertEqual((self.photo, bailian_images.IMAGE_MODEL), (raw, model))
        download.assert_called_once_with("https://oss.aliyuncs.com/a")

    def test_each_role_gets_its_own_scene_and_a_decodable_typeset_image(self):
        def test_font(size, bold=False):
            return ImageFont.load_default(size=size)
        with patch.object(bailian_images, "generate_photo", return_value=(self.photo, "fixture")), \
             patch("app.image_layout.font", side_effect=test_font):
            for role, height in (("MAIN", 1200), ("SCENE", 1600), ("SELLING_POINT", 1600), ("DETAIL", 1600)):
                with self.subTest(role=role):
                    result = render_image(self.request.model_copy(update={"role": role}))
                    image = Image.open(io.BytesIO(base64.b64decode(result["jpeg"])))
                    self.assertEqual((1200, height), image.size)
                    self.assertEqual("JPEG", image.format)
                    # The headline sits on the photo in the lower band; the photo itself is a plain colour there.
                    band = image.crop((60, height - 120, 500, height - 60)).convert("RGB")
                    self.assertGreater(sum(1 for r, g, b in band.getdata() if min(r, g, b) > 200), 40)

    def test_portrait_roles_request_the_canvas_ratio_and_forbid_text(self):
        scene = self.request.model_copy(update={"role": "SCENE", "composition": "木桌上的一角"})
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo):
            bailian_images.generate_photo(reference_url(scene.reference), scene)
        payload = call.call_args.args[1]
        self.assertEqual("1104x1472", payload["size"])
        self.assertIn(bailian_images.ROLE_SCENES["SCENE"], payload["prompt"])
        self.assertIn("画面重点：木桌上的一角", payload["prompt"])
        self.assertNotIn("完整展示整件商品", payload["prompt"])
        self.assertEqual(bailian_images.IMAGE_MODEL.startswith("qwen-image-3"), "negative_prompt" in payload)

    def test_scene_requests_keep_the_reference_and_use_their_own_scene(self):
        scene = self.request.model_copy(update={"role": "SCENE", "description": "Black charging case"})
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo):
            bailian_images.generate_photo(reference_url(scene.reference), scene)
        prompt = call.call_args.args[1]["prompt"]
        self.assertIn(bailian_images.ROLE_SCENES["SCENE"], prompt)
        self.assertIn("Black charging case", prompt)
        self.assertNotIn(bailian_images.ROLE_SCENES["MAIN"], prompt)

    def test_bad_reference_and_untrusted_result_are_rejected_before_use(self):
        with self.assertRaises(ImageProblem):
            reference_url("aGVsbG8=")
        for url in ("http://files.aliyuncs.com/a", "https://external.invalid/a"):
            with self.assertRaises(ImageProblem):
                bailian_images.fetch_result(url)

    def test_missing_image_credentials_do_not_send_a_request(self):
        with patch.dict(os.environ, {"DASHSCOPE_API_KEY": ""}), patch("app.bailian_images.httpx.post") as post:
            with self.assertRaises(ImageProblem) as case:
                bailian_images.call_bailian("images/generations", {}, 1)
            self.assertEqual("IMAGE_MODEL_NOT_CONFIGURED", case.exception.code)
            post.assert_not_called()

    def test_image_and_vision_endpoints_require_internal_authentication(self):
        with patch.dict(os.environ, {"AI_INTERNAL_TOKEN": "test-session"}), TestClient(app) as client:
            for path, data in (("product-image", self.payload),
                              ("image-analysis", {"reference": self.request.reference, "product_name": "D1"})):
                self.assertEqual(401, client.post("/internal/v1/generation/" + path, json=data).status_code)

    def test_invalid_workspace_key_is_distinct_from_missing_model_access(self):
        config = {"DASHSCOPE_API_KEY": "test-only", "DASHSCOPE_BASE_URL": "https://demo.cn-beijing.maas.aliyuncs.com/compatible-mode/v1"}
        failed = httpx.Response(401, json={"error": {"code": "invalid_api_key"}})
        with patch.dict(os.environ, config), patch("app.bailian_images.httpx.post", return_value=failed):
            with self.assertRaises(ImageProblem) as caught:
                bailian_images.call_bailian("images/generations", {}, 1)
        self.assertEqual("DASHSCOPE_INVALID_API_KEY", caught.exception.code)
        self.assertIn("401", str(caught.exception))
        self.assertNotIn(config["DASHSCOPE_API_KEY"], str(caught.exception))

    def test_visual_observations_are_separate_from_confirmed_product_facts(self):
        message = ('{"description":"Black case","composition":"Show the front port","shots":['
                   '{"role":"SCENE","title":"通勤伴侣","text":"USB-C 快充","fact_ids":["4","99"],"composition":"桌面近景"},'
                   '{"role":"SCENE","title":"重复","text":"","fact_ids":[]},'
                   '{"role":"MAIN","title":"D1 耳机","text":"","fact_ids":["4"]},'
                   '{"role":"UNKNOWN","title":"无效","text":"","fact_ids":[]}]}')
        facts = [dict(id="4", name="Port", value="USB-C")]
        with patch.object(bailian_images, "call_bailian", return_value={"choices": [{"message": {"content": "```json\n" + message + "\n```"}}]}) as call:
            result = bailian_images.analyze_photo(reference_url(self.request.reference), "D1", facts)
        self.assertEqual({"description", "composition", "shots", "model"}, result.keys())
        self.assertEqual(["MAIN", "SCENE"], [shot["role"] for shot in result["shots"]])
        self.assertEqual(["4"], result["shots"][1]["fact_ids"])
        self.assertEqual(bailian_images.DEFAULT_VISION_MODEL, result["model"])
        self.assertIn("id 4：Port USB-C", call.call_args.args[1]["messages"][0]["content"][1]["text"])

    def test_analysis_without_a_usable_plan_is_reported(self):
        for message in ('{"description":"Black case","composition":"x","shots":[]}',
                        '{"description":"Black case","composition":"x","shots":"none"}',
                        '{"description":"","composition":"x","shots":[]}'):
            with patch.object(bailian_images, "call_bailian", return_value={"choices": [{"message": {"content": message}}]}):
                with self.assertRaises(ImageProblem) as caught:
                    bailian_images.analyze_photo(reference_url(self.request.reference), "D1", [])
            self.assertEqual("VISION_INVALID_OUTPUT", caught.exception.code)

    def test_analysis_endpoint_accepts_confirmed_facts(self):
        # The endpoint receives pydantic models, not dicts; this must not end in a 500.
        message = ('{"description":"Red berries in a box","composition":"White background","shots":['
                   '{"role":"MAIN","title":"草莓鲜果盒","text":"300克/盒","fact_ids":["1","2"],"composition":"居中"}]}')
        analysis = product_images.AnalysisRequest(reference=self.request.reference, product_name="草莓鲜果盒",
                                                  description="草莓500g",
                                                  facts=[ConfirmedFact(id="1", name="规格", value="300克/盒"),
                                                         ConfirmedFact(id="2", name="储存条件", value="2–8℃冷藏")])
        with patch.object(bailian_images, "call_bailian",
                          return_value={"choices": [{"message": {"content": message}}]}) as call:
            result = product_images.analyze(analysis)
        prompt_text = call.call_args.args[1]["messages"][0]["content"][1]["text"]
        self.assertIn("id 1：规格 300克/盒", prompt_text)
        self.assertIn("商家对商品的描述：草莓500g", prompt_text)
        self.assertEqual(["1", "2"], result["shots"][0]["fact_ids"])

    def test_selected_modules_decide_what_the_plan_covers_and_in_which_order(self):
        message = ('{"description":"Red berries","composition":"White background","shots":['
                   '{"role":"DETAIL","title":"籽粒特写","text":"","fact_ids":[],"composition":"微距"},'
                   '{"role":"SPEC","title":"规格一览","text":"300克/盒","fact_ids":["1"],"composition":"正面平视"}]}')
        facts = [ConfirmedFact(id="1", name="规格", value="300克/盒")]
        with patch.object(bailian_images, "call_bailian",
                          return_value={"choices": [{"message": {"content": message}}]}) as call:
            result = bailian_images.analyze_photo(reference_url(self.request.reference), "草莓", facts, "草莓500g",
                                                  roles=["SPEC", "SCENE", "DETAIL"])
        instructions = call.call_args.args[1]["messages"][0]["content"][1]["text"]
        self.assertIn("必须且只包含以下 3 个模块", instructions)
        self.assertEqual(["SPEC", "SCENE", "DETAIL"], [shot["role"] for shot in result["shots"]])
        self.assertEqual(["300克/盒"], [shot["text"] for shot in result["shots"] if shot["role"] == "SPEC"])
        # The module the model skipped still gets an empty shot, named after the module, for the merchant to fill in.
        scene = result["shots"][1]
        self.assertEqual(("使用场景", "", []), (scene["title"], scene["text"], scene["fact_ids"]))

    def test_model_glossing_the_module_code_is_still_recognised(self):
        # The live model answered "SCENE：使用场景" and integer fact ids; both are accepted.
        plan = bailian_images.plan_shots([{"role": "SCENE：使用场景", "title": "早餐", "text": "", "fact_ids": [1, "1", "9"]},
                                          {"role": "规格参数", "title": "规格", "text": "300克/盒", "fact_ids": []},
                                          {"role": "UNKNOWN", "title": "x", "text": "", "fact_ids": []}], ["1"])
        self.assertEqual(["SCENE", "SPEC"], [shot["role"] for shot in plan])
        self.assertEqual(["1"], plan[0]["fact_ids"])

    def test_plan_without_any_selected_module_is_still_reported(self):
        with patch.object(bailian_images, "call_bailian",
                          return_value={"choices": [{"message": {"content": '{"description":"x","composition":"y","shots":[]}'}}]}):
            with self.assertRaises(ImageProblem) as caught:
                bailian_images.analyze_photo(reference_url(self.request.reference), "D1", [], roles=["SCENE"])
        self.assertEqual("VISION_INVALID_OUTPUT", caught.exception.code)

    @staticmethod
    def framed_photo() -> bytes:
        """A blue photo with a red patch at pixels (400, 300)–(560, 420): thousandths 500–700 on both axes."""
        photo = Image.new("RGB", (800, 600), "#2040c0")
        photo.paste((220, 30, 30), (400, 300, 560, 420))
        output = io.BytesIO()
        photo.save(output, format="PNG")
        return output.getvalue()

    def test_focus_box_must_describe_a_part_of_the_photo(self):
        from pydantic import ValidationError
        for box in ([900, 100, 950, 200], [0, 0, 1000, 1000], [600, 100, 400, 200], [0, 0, 1000, 700], [-1, 0, 300, 300]):
            with self.subTest(box=box), self.assertRaises(ValidationError):
                product_images.Focus(box=box, subject="圆孔")
        self.assertEqual([250, 300, 550, 700], product_images.Focus(box=[250, 300, 550, 700], subject="圆孔").box)

    def test_closeup_is_cut_from_the_framed_part_and_asked_for_as_a_macro_shot(self):
        framed = base64.b64encode(self.framed_photo()).decode()
        detail = ImageRequest(reference=framed, role="DETAIL", product_name="D1 入耳式耳机", title="柄部圆孔",
                              composition="侧光微距，深色磨砂背景",
                              focus={"box": [520, 520, 680, 680], "subject": "左耳机柄部侧面的圆孔"})
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo):
            bailian_images.generate_photo(product_images.model_input(detail.reference, detail.role, detail.focus, 0.75), detail,
                                          detail.focus.subject)
        path, payload = call.call_args.args
        self.assertEqual(("images/generations", "1104x1472"), (path, payload["size"]))
        # The model edits the framed part of the photo, widened to the canvas ratio, not the whole photo.
        self.assertNotEqual(reference_url(framed), payload["image"])
        part = Image.open(io.BytesIO(base64.b64decode(payload["image"].split("base64,", 1)[1])))
        self.assertAlmostEqual(0.75, part.width / part.height, places=2)
        self.assertGreaterEqual(min(part.size), product_images.MIN_CROP_SIDE)
        self.assertGreater(part.getpixel((part.width // 2, part.height // 2))[0], 150)
        self.assertGreater(part.getpixel((3, 3))[2], part.getpixel((3, 3))[0])
        prompt = payload["prompt"]
        self.assertIn("「左耳机柄部侧面的圆孔」", prompt)
        self.assertIn("电商微距特写", prompt)
        self.assertIn(bailian_images.ROLE_SCENES["DETAIL"], prompt)
        self.assertIn("画面重点：侧光微距，深色磨砂背景", prompt)
        self.assertIn("让它占满画面", prompt)
        # The instruction that kept the whole photo's framing is gone from a close-up.
        self.assertNotIn("商品必须与参考图完全一致", prompt)
        self.assertNotIn("完整展示整件商品", prompt)
        self.assertIn(bailian_images.NO_TEXT, prompt)

    def test_whole_photo_modules_ignore_a_focus_and_keep_their_prompt(self):
        framed = base64.b64encode(self.framed_photo()).decode()
        main = ImageRequest(reference=framed, role="MAIN", product_name="D1", title="D1",
                            focus={"box": [520, 520, 680, 680], "subject": "左耳机柄部侧面的圆孔"})
        self.assertEqual(reference_url(framed), product_images.model_input(main.reference, main.role, main.focus, 1.0))
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.photo):
            render_image(main)
        self.assertEqual(reference_url(framed), call.call_args.args[1]["image"])
        self.assertNotIn("左耳机柄部侧面的圆孔", call.call_args.args[1]["prompt"])
        self.assertIn("完整展示整件商品", call.call_args.args[1]["prompt"])

    def test_crop_stays_inside_the_photo_and_widens_to_the_canvas(self):
        # Large enough that the parts are not enlarged to the model's minimum size.
        photo = Image.new("RGB", (4000, 4000))
        self.assertEqual((1488, 1984), product_images.focus_crop(photo, [0, 0, 300, 300], 0.75).size)
        # A box that is the whole square photo is still widened to the portrait canvas rather than padded.
        self.assertEqual((3000, 4000), product_images.focus_crop(photo, [0, 0, 1000, 1000], 0.75).size)
        self.assertEqual(768, min(product_images.focus_crop(Image.new("RGB", (1000, 1000)), [0, 0, 120, 120], 0.75).size))

    def test_analysis_frames_a_part_for_closeup_modules_only(self):
        message = ('{"description":"Black case","composition":"x","shots":['
                   '{"role":"DETAIL","title":"柄部圆孔","text":"","fact_ids":[],"composition":"侧光微距",'
                   '"focus":{"box":[500,300,1000,900],"subject":"左耳机柄部侧面的圆孔"}},'
                   '{"role":"SELLING_POINT","title":"卖点","text":"","fact_ids":[],"composition":"x","focus":null},'
                   '{"role":"SCENE","title":"场景","text":"","fact_ids":[],"composition":"x",'
                   '"focus":{"box":[0,0,500,500],"subject":"不应保留"}}]}')
        reply = {"choices": [{"message": {"content": message}}]}
        with patch.object(bailian_images, "call_bailian", return_value=reply) as call:
            result = bailian_images.analyze_photo(reference_url(self.request.reference), "D1", [],
                                                  roles=["DETAIL", "SELLING_POINT", "SCENE"], size=(2000, 1500))
        instructions = call.call_args.args[1]["messages"][0]["content"][1]["text"]
        self.assertIn("宽 2000 高 1500 像素", instructions)
        self.assertIn("DETAIL、SELLING_POINT 是近景模块", instructions)
        # Pixels of the analysed photo come back as thousandths of its width and height.
        self.assertEqual({"box": [250, 200, 500, 600], "subject": "左耳机柄部侧面的圆孔"}, result["shots"][0]["focus"])
        self.assertIsNone(result["shots"][1]["focus"])
        self.assertIsNone(result["shots"][2]["focus"])

    def test_unusable_focus_boxes_are_dropped(self):
        size = (2000, 1500)
        self.assertEqual({"box": [900, 867, 1000, 1000], "subject": "仓体边缘"},
                         bailian_images.parse_focus({"box": [1800, 1300, 2400, 1800], "subject": "仓体边缘"}, "DETAIL", size))
        for value in ({"box": [0, 0, 100, 100], "subject": "太小"}, {"box": [0, 0, 2000, 1500], "subject": "整图"},
                      {"box": [0, 0, 300, 300]}, {"box": [0, 0, 300], "subject": "缺坐标"},
                      {"box": ["a", 0, 300, 300], "subject": "非数字"}, None, "focus"):
            with self.subTest(value=value):
                self.assertIsNone(bailian_images.parse_focus(value, "DETAIL", size))
        self.assertIsNone(bailian_images.parse_focus({"box": [0, 0, 300, 300], "subject": "无尺寸"}, "DETAIL", None))

    def test_analysis_endpoint_passes_the_photo_size_so_closeups_get_a_focus(self):
        message = ('{"description":"Black case","composition":"x","shots":['
                   '{"role":"DETAIL","title":"柄部圆孔","text":"","fact_ids":[],"composition":"侧光微距",'
                   '"focus":{"box":[10,8,50,40],"subject":"圆孔"}}]}')
        with patch.object(bailian_images, "call_bailian", return_value={"choices": [{"message": {"content": message}}]}):
            result = product_images.analyze(product_images.AnalysisRequest(reference=self.request.reference,
                                                                           product_name="D1", roles=["DETAIL"]))
        # The 100 × 80 test photo is what the analysis looked at, so its pixel box converts against that size.
        self.assertEqual({"box": [100, 100, 500, 500], "subject": "圆孔"}, result["shots"][0]["focus"])
