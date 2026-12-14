"""
测试目标：remix.py 参考样式与商品链接解析。覆盖：STYLE/FAITHFUL 参考模式的提示词、详情图画布比例与画布覆盖、商品图数量校验、无法解码参考图与缺少成图地址的报错；链接解析的图片提取与实体解码、动态站点浏览器渲染兜底与真窗口重试、不可信渲染不污染可信候选池、装饰素材过滤与商品 CDN 优先、内嵌 JSON 与接口响应按商品 id 归属、评论区/推荐位排除、扫码登录等待、下载缩放去重与内网地址拒绝。
"""
import base64
import io
import unittest
from unittest.mock import patch

import httpx
from PIL import Image
from pydantic import ValidationError

from app import bailian_images, remix
from app.image_layout import ImageProblem


def jpeg_base64(width=1200, height=900, color="#8899aa"):
    photo = io.BytesIO()
    Image.new("RGB", (width, height), color).save(photo, format="JPEG")
    return base64.b64encode(photo.getvalue()).decode()


def remix_request(**overrides):
    fields = {"reference": jpeg_base64(), "products": [jpeg_base64(800, 800)], "mode": "STYLE", "kind": "MAIN"}
    fields.update(overrides)
    return remix.RemixRequest(**fields)


def raw_jpeg(width=1328, height=1328):
    photo = io.BytesIO()
    Image.new("RGB", (width, height), "#8899aa").save(photo, format="JPEG")
    return photo.getvalue()


class RemixGenerateTests(unittest.TestCase):
    def setUp(self):
        self.result_bytes = raw_jpeg()
        self.result_jpeg = base64.b64encode(self.result_bytes).decode()

    def test_style_mode_prompts_the_model_to_adapt_the_scene_to_my_product(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.result_bytes) as download:
            result = remix.remix(remix_request(requirements="配色改为品牌蓝"))
        path, body = call.call_args.args
        self.assertEqual(("images/generations", bailian_images.IMAGE_MODEL), (path, body["model"]))
        # A MAIN replica defaults to the square main-image canvas.
        self.assertEqual("1328x1328", body["size"])
        prompt = body["prompt"]
        for expected in ("图1是参考商品图", "图2是我的商品实拍图", "不要照搬参考图中的商品", "色系、背景和道具",
                         "必须与实拍图完全一致", "统一生成要求：配色改为品牌蓝", "电商主图"):
            self.assertIn(expected, prompt)
        self.assertEqual(["变形的商品", "模糊", "低画质"], body["negative_prompt"].split(", ")[:3])
        # Two inputs go to the model as an array of data URLs.
        self.assertEqual(2, len(body["image"]))
        self.assertTrue(body["image"][0].startswith("data:image/jpeg;base64,"))
        self.assertEqual((self.result_jpeg, bailian_images.IMAGE_MODEL, 1328, 1328),
                         (result["jpeg"], result["model"], result["width"], result["height"]))
        download.assert_called_once_with("https://oss.aliyuncs.com/a")

    def test_faithful_mode_asks_the_model_to_keep_the_reference_structure(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.result_bytes):
            remix.remix(remix_request(mode="FAITHFUL", products=[jpeg_base64() for _ in range(5)]))
        prompt = call.call_args.args[1]["prompt"]
        for expected in ("布局参考", "版面结构、元素层次和画面氛围尽量贴近参考图", "图2到图6", "保留文字", "无文案时不添加文字", "不得残留"):
            self.assertIn(expected, prompt)
        self.assertEqual(6, len(call.call_args.args[1]["image"]))

    def test_reference_controls_framing_in_all_replica_modes(self):
        for mode in ("STYLE", "FAITHFUL"):
            for kind in ("MAIN", "DETAIL"):
                with self.subTest(mode=mode, kind=kind):
                    prompt = remix.remix_prompt(remix_request(mode=mode, kind=kind), 1)
                    self.assertIn("图1的景别、拍摄角度和裁切边界", prompt)
                    self.assertIn("我的商品的对应部位", prompt)
                    self.assertNotIn("商品主体完整突出", prompt)

    def test_detail_kind_follows_the_reference_ratio_and_the_canvas_override_wins(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": [{"url": "https://oss.aliyuncs.com/a"}]}) as call, \
             patch.object(bailian_images, "fetch_result", return_value=self.result_bytes):
            remix.remix(remix_request(kind="DETAIL"))
            self.assertEqual("1472x1104", call.call_args.args[1]["size"])  # 1200x900 reference is landscape
            remix.remix(remix_request(kind="DETAIL", canvas="PORTRAIT"))
            self.assertEqual("1104x1472", call.call_args.args[1]["size"])
            remix.remix(remix_request(canvas="SQUARE"))
            self.assertEqual("1328x1328", call.call_args.args[1]["size"])

    def test_rejects_requests_without_product_photos_or_with_too_many(self):
        with self.assertRaises(ValidationError):
            remix_request(products=[])
        with self.assertRaises(ValidationError):
            remix_request(products=[jpeg_base64(400, 400) for _ in range(6)])
        self.assertEqual(remix_request(requirements="一" * 1000).requirements, "一" * 1000)
        with self.assertRaises(ValidationError):
            remix_request(requirements="一" * 1001)

    def test_undecodable_reference_is_rejected(self):
        with self.assertRaises(ImageProblem) as raised:
            remix.input_url(base64.b64encode(b"not an image").decode())
        self.assertEqual("IMAGE_INVALID", raised.exception.code)

    def test_missing_output_url_is_reported(self):
        with patch.object(bailian_images, "call_bailian", return_value={"data": []}), \
             self.assertRaises(ImageProblem) as raised:
            remix.remix(remix_request())
        self.assertEqual("IMAGE_MODEL_INVALID_OUTPUT", raised.exception.code)


class LinkParseTests(unittest.TestCase):
    PAGE = """
    <html><head>
      <meta property="og:image" content="https://img.example.com/hero.jpg">
    </head><body><script>
      var cfg = {"auctionImages":["https:\\/\\/img.example.com\\/pic\\/1.jpg_400x400.jpg",
                  "https:\\/\\/img.example.com\\/pic\\/2.jpg"],
                 "icon":"https:\\/\\/img.example.com\\/logo.png"};
      var more = ["https://img.example.com/pic/1.jpg", "//img.example.com/pic/3.webp?x-oss-process=1"];
    </script></body></html>
    """

    def test_extracts_unique_picture_urls_from_the_page(self):
        links = remix.extract_image_links(self.PAGE)
        self.assertEqual("https://img.example.com/hero.jpg", links[0])
        self.assertIn("https://img.example.com/pic/1.jpg", links)
        self.assertIn("https://img.example.com/pic/2.jpg", links)
        self.assertIn("https://img.example.com/pic/3.webp?x-oss-process=1", links)
        # The 1.jpg duplicate (same path) and the logo are dropped.
        self.assertEqual(1, [l for l in links if "pic/1.jpg" in l].count("https://img.example.com/pic/1.jpg"))
        self.assertFalse(any("logo" in l for l in links))

    def test_html_entities_are_unescaped_in_matched_urls(self):
        links = remix.extract_image_links('<meta property="og:image" content="https://img.example.com/a.jpg?x=1&amp;y=2">')
        self.assertEqual(["https://img.example.com/a.jpg?x=1&y=2"], links)

    def test_dynamic_storefronts_fall_back_to_a_browser_render(self):
        page_response = httpx.Response(200, text="<html><script>var app = 'shell only';</script></html>",
                                       request=httpx.Request("GET", "https://detail.tmall.com/item.htm?id=1"))
        renders = [({"MAIN": [], "DETAIL": []}, True),
                   ({"MAIN": ["https://img.example.com/window.jpg"], "DETAIL": []}, False)]
        with patch.object(remix.httpx, "get", return_value=page_response) as get, \
             patch.object(remix, "_rendered_images", side_effect=renders) as render, \
             patch.object(remix, "_download", return_value=raw_jpeg(800, 800)) as download:
            images = remix.parse_product_link("https://detail.tmall.com/item.htm?id=1")
        self.assertEqual(1, len(images))
        # 无头渲染出图不足 3 张大图时，仍会弹真窗口再试一次。
        self.assertEqual([(("https://detail.tmall.com/item.htm?id=1",), {"headed": False}),
                          (("https://detail.tmall.com/item.htm?id=1",), {"headed": True})],
                         [(call.args, call.kwargs) for call in render.call_args_list])
        # Downloads carry the page as Referer so hot-link protection lets them through.
        self.assertEqual("https://detail.tmall.com/item.htm?id=1", download.call_args.kwargs["referer"])
        self.assertEqual(1, get.call_count)  # Static page fetch only; the render downloads inside _download.

    def test_a_headless_failure_does_not_stop_the_real_window_attempt(self):
        page_response = httpx.Response(200, text="<html><script>var app = 'shell only';</script></html>",
                                       request=httpx.Request("GET", "https://detail.tmall.com/item.htm?id=1"))
        with patch.object(remix.httpx, "get", return_value=page_response), \
             patch.object(remix, "_rendered_images",
                          side_effect=[ImageProblem("RENDER_FAILED", "boom"),
                                       ({"MAIN": ["https://img.example.com/window.jpg"], "DETAIL": []}, False)]) as render, \
             patch.object(remix, "_download", return_value=raw_jpeg(800, 800)):
            images = remix.parse_product_link("https://detail.tmall.com/item.htm?id=1")
        self.assertEqual(1, len(images))
        self.assertEqual(2, render.call_count)
        self.assertTrue(render.call_args_list[1].kwargs["headed"])

    def test_section_filter_preserves_order_and_excludes_reviews(self):
        url = "https://shop.example.com/item"
        html = ('<section class="PicGallery--abc"><img src="/hero.jpg"></section>'
                '<article id="descContent"><img data-src="/detail1.jpg">'
                '<div class="recommend"><img src="/other.jpg"></div>'
                '<img src="/detail2.jpg"></article><img src="/outside.jpg">')
        with patch.object(remix, "_fetch_page", return_value=(html, url)), \
             patch.object(remix, "_download", side_effect=[raw_jpeg(800, 800), raw_jpeg(800, 800),
                                                            raw_jpeg(801, 800)]) as download:
            result = remix.parse_product_link(url)
        self.assertEqual(["MAIN", "DETAIL", "DETAIL"], [img["kind"] for img in result])
        self.assertEqual(["hero.jpg", "detail1.jpg", "detail2.jpg"],
                         [call.args[0].rsplit("/", 1)[1] for call in download.call_args_list])

    def test_static_hosts_do_not_attempt_a_render(self):
        page_response = httpx.Response(200, text="<html></html>",
                                       request=httpx.Request("GET", "https://shop.example.com/item"))
        with patch.object(remix.httpx, "get", return_value=page_response), \
             patch.object(remix, "_rendered_images") as render, \
             self.assertRaises(ImageProblem) as raised:
            remix.parse_product_link("https://shop.example.com/item")
        render.assert_not_called()
        self.assertEqual("LINK_NO_IMAGE", raised.exception.code)
        self.assertIn("识别出", str(raised.exception))

    def test_render_requires_the_optional_component(self):
        with patch.dict("sys.modules", {"playwright.sync_api": None}), \
             self.assertRaises(ImageProblem) as raised:
            remix._rendered_images("https://detail.tmall.com/item.htm?id=1", headed=False)
        self.assertEqual("RENDER_UNAVAILABLE", raised.exception.code)

    def test_too_small_matches_are_dropped_after_decode(self):
        tiny = io.BytesIO()
        Image.new("RGB", (120, 120), "#8899aa").save(tiny, format="JPEG")
        photo = io.BytesIO()
        Image.new("RGB", (900, 1200), "#8899aa").save(photo, format="JPEG")
        with patch.object(remix, "_download", side_effect=[tiny.getvalue(), photo.getvalue()]):
            images = remix._download_images(["https://img.example.com/icon.jpg", "https://img.example.com/pic.jpg"])
        self.assertEqual(1, len(images))
        self.assertEqual((900, 1200), (images[0]["width"], images[0]["height"]))  # 900x1200 fits the 1536 cap

    def test_merged_pictures_are_deduped_quality_gated_and_biggest_first(self):
        big = remix._shrink_to_jpeg(Image.new("RGB", (900, 1200), "#8899aa"))
        again = remix._shrink_to_jpeg(Image.new("RGB", (900, 1200), "#8899aa"))  # same pixels, re-encoded
        small = remix._shrink_to_jpeg(Image.new("RGB", (300, 300), "#8899aa"))  # 面积不足最大图 15%，属凑数
        merged = remix._merge_images([small, big, again])
        self.assertEqual([900], [image["width"] for image in merged])

    def test_size_constrained_urls_get_an_upscaled_variant_first(self):
        jd = "https://img14.360buyimg.com/n1/s200x200_jfs/t1/abc.jpg"
        self.assertEqual(["https://img14.360buyimg.com/n1/jfs/t1/abc.jpg", jd], remix._upscaled_variants(jd))
        plain = "https://img.example.com/pic.jpg"
        self.assertEqual([plain], remix._upscaled_variants(plain))

    def test_decor_assets_are_dropped_and_product_cdn_pictures_come_first(self):
        links = remix._clean_candidates([
            "//g.alicdn.com/sj/app-ui/banner.png",               # UI 资源：丢弃
            "https://img.alicdn.com/tps/i3/T1OjaV-114-114.png",  # 海报系统横幅：丢弃
            "https://www.example-shop.com/pic/late.jpg",
            "https://gw.alicdn.com/imgextra/i2/O1CN01abc.jpg",   # 商品图：提前
            "https://img.alicdn.com/imgextra/i4/O1CN02def.jpg",
        ])
        self.assertEqual([
            "https://gw.alicdn.com/imgextra/i2/O1CN01abc.jpg",
            "https://img.alicdn.com/imgextra/i4/O1CN02def.jpg",
            "https://www.example-shop.com/pic/late.jpg",
        ], links)

    def test_json_payloads_split_gallery_keys_from_the_rest_and_skip_video(self):
        payload = {"api": "mtop.taobao.detail", "data": {
            "item": {"images": ["https://img.alicdn.com/imgextra/main-1.jpg", "//img.alicdn.com/imgextra/main-2.jpg"],
                     "title": "棉拖"},
            "video": {"thumb_url": "https://img.alicdn.com/imgextra/video-frame.jpg"},
            "rateInfo": {"rateList": [{"picUrl": "https://img.alicdn.com/imgextra/buyer-show.jpg"}]},
            "debug": {"sketch": "https://img.alicdn.com/tps/banner.png"},
        }}
        gallery, other = remix._json_images(payload)
        self.assertEqual(["https://img.alicdn.com/imgextra/main-1.jpg", "https://img.alicdn.com/imgextra/main-2.jpg"],
                         [remix._normalize(link) for link in gallery])
        collected = " ".join(gallery + other)
        self.assertNotIn("video-frame", collected)  # 视频帧跳过
        self.assertNotIn("buyer-show", collected)  # 评论区买家秀跳过
        self.assertFalse(any("tps/banner" in link for link in gallery))  # 装饰图不进主图桶

    def test_review_api_urls_are_not_collected_at_all(self):
        self.assertFalse(remix._looks_api_response("https://h5api.m.taobao.com/h5/mtop.taobao.rate.orderlist/1.0/",
                                                   "application/json"))
        self.assertFalse(remix._looks_api_response("https://mobile.yangkeduo.com/proxy/api/review/list", "application/json"))
        self.assertTrue(remix._looks_api_response("https://h5api.m.taobao.com/h5/mtop.taobao.detail.getdetail/6.0/",
                                                  "application/json"))

    def test_page_ids_come_from_goods_or_item_query_params(self):
        self.assertEqual({"655449472842"},
                         remix._page_ids("https://item.taobao.com/item.htm?id=655449472842&sku=xx"))
        self.assertEqual({"123456"},
                         remix._page_ids("https://mobile.yangkeduo.com/goods2.htm?goods_id=123456&refer=share"))
        self.assertEqual(set(), remix._page_ids("https://main.m.taobao.com/detail/item.html"))

    def test_api_buckets_prefer_the_item_detail_response_and_drop_recommendation_feeds(self):
        detail = {"goods": {"goods_id": 123456, "gallery": [
            "https://img.pddpic.com/g1.jpeg", "https://img.pddpic.com/g2.jpeg", "https://img.pddpic.com/g3.jpeg"]}}
        recommendation = {"items": [{"thumb_url": "https://img.pddpic.com/other-1.jpeg",
                                     "goods_id": 999}, {"thumb_url": "https://img.pddpic.com/other-2.jpeg"}]}
        links, matched_enough = remix._api_image_buckets([recommendation, detail], {"123456"})
        self.assertTrue(matched_enough)
        # 详情接口命中商品 id：主图列表即全部候选，推荐位的其他商品图被整体排除。
        self.assertEqual(["https://img.pddpic.com/g1.jpeg", "https://img.pddpic.com/g2.jpeg",
                          "https://img.pddpic.com/g3.jpeg"], links)

    def test_api_buckets_fall_back_to_every_source_when_the_detail_response_is_thin(self):
        detail = {"goods": {"goods_id": 123456, "gallery": ["https://img.pddpic.com/g1.jpeg"]}}
        recommendation = {"items": [{"thumb_url": "https://img.pddpic.com/other-1.jpeg"}]}
        links, matched_enough = remix._api_image_buckets([recommendation, detail], {"123456"})
        self.assertFalse(matched_enough)
        self.assertEqual(2, len(links))

    def test_payload_ownership_requires_the_id_as_a_goods_id_value(self):
        self.assertTrue(remix._payload_has_id({"goods": {"goods_id": 987654321}}, {"987654321"}))
        self.assertTrue(remix._payload_has_id({"itemDO": {"itemId": "987654321"}}, {"987654321"}))
        self.assertTrue(remix._payload_has_id({"proxy": {"params": "goods_id=987654321&page=1"}}, {"987654321"}))
        # id 只在文本里出现（URL 路径、推荐位恰好带了别的 goods_id）不能证明这是本商品的数据。
        self.assertFalse(remix._payload_has_id({"items": [{"goods_id": 999,
                                                           "link": "https://x.com/r/987654321.html"}]},
                                               {"987654321"}))
        self.assertFalse(remix._payload_has_id({"note": "随便一段没有 id 的文本"}, {"987654321"}))
        self.assertFalse(remix._payload_has_id({"goods": {}}, set()))

    def test_recommendation_subtrees_are_excluded_even_with_gallery_keys(self):
        payload = {"goods": {"gallery": ["https://img.pddpic.com/g1.jpeg", "https://img.pddpic.com/g2.jpeg"]},
                   "recommend": {"list": [{"thumb_url": "https://img.pddpic.com/other.jpeg"}]},
                   "guess_goods": [{"img": "https://img.pddpic.com/hot.jpeg"}]}
        gallery, other = remix._json_images(payload)
        self.assertEqual(["https://img.pddpic.com/g1.jpeg", "https://img.pddpic.com/g2.jpeg"], gallery)
        self.assertEqual([], other)  # 推荐位用了同样的 thumb_url/img 键名，但它是别的商品。

    def test_embedded_json_objects_read_window_assignments_script_tags_and_json_parse(self):
        page = ('<script>window.rawData = {"goods": {"gallery": ["a.jpeg"]}};</script>'
                '<script>window["goodsInfo"] = {"item": {"itemId": "123"}};</script>'
                '<script>window.state = JSON.parse("{\\"goods_id\\": 987654321}");</script>'
                '<script type="application/json">{"itemDO": {"images": ["b.jpeg"]}}</script>'
                '<script>var local = {"not": "collected"};</script>'
                '<script>window.setup = function () {};</script>')
        self.assertEqual([{"goods": {"gallery": ["a.jpeg"]}}, {"item": {"itemId": "123"}},
                          {"goods_id": 987654321}, {"itemDO": {"images": ["b.jpeg"]}}],
                         remix._embedded_json_objects(page))

    def test_embedded_goods_data_wins_over_page_recommendations(self):
        def colored_jpeg(color):
            photo = io.BytesIO()
            Image.new("RGB", (800, 800), color).save(photo, format="JPEG", quality=88)
            return photo.getvalue()

        def expected(color):
            return base64.b64encode(colored_jpeg(color)).decode()

        page = ('<html><body>'
                '<script>window.rawData = {"goods": {"goods_id": 987654321, "gallery": ['
                '"https://img.pddpic.com/g1.jpeg", "https://img.pddpic.com/g2.jpeg", '
                '"https://img.pddpic.com/g3.jpeg"], "thumb_url": "https://img.pddpic.com/thumb.jpeg"}, '
                '"recommend": {"items": [{"thumb_url": "https://img.pddpic.com/other.jpeg"}]}};</script>'
                '<img src="https://img.pddpic.com/banner-other.jpeg">'
                '</body></html>')
        page_response = httpx.Response(200, text=page,
                                       request=httpx.Request("GET", "https://mobile.yangkeduo.com/goods2.html"))
        downloads = [colored_jpeg("#111111"), colored_jpeg("#222222"),
                     colored_jpeg("#333333"), colored_jpeg("#444444")]
        with patch.object(remix.httpx, "get", return_value=page_response), \
             patch.object(remix, "_download", side_effect=downloads) as download, \
             patch.object(remix, "_rendered_images", return_value=({"MAIN": [], "DETAIL": []}, False)) as render:
            images = remix.parse_product_link("https://mobile.yangkeduo.com/goods2.html?goods_id=987654321")
        # 内嵌商品数据命中本商品 id：只下主图列表，页面上的推荐图/横幅不下载，顺序保持主图在前。
        self.assertEqual(4, len(images))
        self.assertEqual([expected("#111111"), expected("#222222"),
                          expected("#333333"), expected("#444444")],
                         [image["jpeg"] for image in images])
        self.assertEqual(4, download.call_count)
        render.assert_called_once()

    def test_pdd_login_wall_retries_original_goods_url_in_visible_window(self):
        url = "https://mobile.yangkeduo.com/goods2.html?goods_id=123456"
        empty = {"MAIN": [], "DETAIL": []}
        main = {"MAIN": ["https://img.pddpic.com/main.jpg"], "DETAIL": []}
        with patch.object(remix, "_fetch_page", return_value=("", "https://mobile.yangkeduo.com/login.html")), \
             patch.object(remix, "_rendered_images", side_effect=[(empty, True), (main, False)]) as render, \
             patch.object(remix, "_download_images", side_effect=[[{"jpeg": "sample"}], []]):
            self.assertEqual("MAIN", remix.parse_product_link(url)[0]["kind"])
        self.assertEqual([(url, False), (url, True)],
                         [(c.args[0], c.kwargs["headed"]) for c in render.call_args_list])

    def test_pdd_never_downloads_unverified_images(self):
        url = "https://mobile.yangkeduo.com/goods2.html?goods_id=1034260565320"
        page = '<img src="https://img.pddpic.com/unrelated.jpg">'
        with patch.object(remix, "_fetch_page", return_value=(page, url)), \
             patch.object(remix, "_rendered_images", return_value=({"MAIN": [], "DETAIL": []}, False)), \
             patch.object(remix, "_download") as download, self.assertRaises(ImageProblem):
            remix.parse_product_link(url)
        download.assert_not_called()

    def test_pdd_scopes_main_and_detail_to_target_record(self):
        payload = {"items": [
            {"goodsID": 123456, "topGallery": [{"url": "//img.pddpic.com/main.jpg"}],
             "detailGallery": [{"url": "//img.pddpic.com/detail.jpg"}]},
            {"goodsID": 654321, "gallery": ["//img.pddpic.com/other.jpg"]}]}
        self.assertEqual((["https://img.pddpic.com/main.jpg", "https://img.pddpic.com/detail.jpg"], True),
                         remix._pdd_images([payload], {"123456"}))

    def test_detail_api_responses_are_intercepted_but_tracking_calls_are_not(self):
        self.assertTrue(remix._looks_api_response("https://h5api.m.taobao.com/h5/mtop.taobao.detail.getdetail/6.0/",
                                                  "application/json;charset=UTF-8"))
        self.assertFalse(remix._looks_api_response("https://log.taobao.com/gif.gif", "image/gif"))
        self.assertFalse(remix._looks_api_response("https://h5api.m.taobao.com/h5/mtop.taobao.detail.getdetail/6.0/",
                                                   "text/javascript"))

    def test_desktop_product_links_and_visible_login_boundary(self):
        cases = {
            "https://pages-g.m.taobao.com/wow/z/app/detail-next/item/index?id=123456": "https://item.taobao.com/item.htm?id=123456",
            "https://detail.m.tmall.com/item.htm?id=123456": "https://detail.tmall.com/item.htm?id=123456",
            "https://item.m.jd.com/product/123456.html": "https://item.jd.com/123456.html",
        }
        for share, desktop in cases.items():
            self.assertEqual(desktop, remix.desktop.product_url(share))
            self.assertTrue(remix.desktop.visible_site(desktop))
            self.assertFalse(remix.desktop.visible_site(share))
        self.assertFalse(remix.desktop.visible_site("https://mobile.yangkeduo.com/login.html"))
        self.assertFalse(remix.desktop.visible_site("https://item.jd.com.example.org/123456.html"))

    def test_mobile_login_path_is_detected_after_redirect(self):
        self.assertTrue(remix._login_page("https://mobile.yangkeduo.com/login.html?from=goods"))
        self.assertFalse(remix._login_page("https://mobile.yangkeduo.com/goods.html?refer=login.html"))

    def test_login_wait_ends_when_a_taobao_session_cookie_appears(self):
        class FakeContext:
            def __init__(self, rounds):
                self.rounds = rounds
                self.calls = 0
            def cookies(self):
                self.calls += 1
                return self.rounds[min(self.calls, len(self.rounds)) - 1]

        class FakePage:
            def is_closed(self): return False
            def wait_for_timeout(self, ms): pass

        logged_in = [{"name": "unb", "domain": ".taobao.com", "value": "123"}]
        empty = [{"name": "isg", "domain": ".taobao.com", "value": "x"}]
        self.assertTrue(remix._wait_for_login(FakePage(), FakeContext([empty, logged_in]), deadline_seconds=5))
        self.assertFalse(remix._wait_for_login(FakePage(), FakeContext([empty]), deadline_seconds=0.05))

    def test_parse_downloads_and_downscales_the_pictures(self):
        def response(width, height):
            photo = io.BytesIO()
            Image.new("RGB", (width, height), "#8899aa").save(photo, format="JPEG")
            return httpx.Response(200, content=photo.getvalue(),
                                  request=httpx.Request("GET", "https://img.example.com/pic.jpg"))
        page_response = httpx.Response(200, text=self.PAGE + '<div id="descContent"><img src="/a.jpg"><img src="/b.jpg"><img src="/c.jpg"></div>', request=httpx.Request("GET", "https://detail.example.com/x"))
        # The fixture offers four distinct pictures; every download succeeds.
        with patch.object(remix.httpx, "get",
                          side_effect=[page_response] + [response(2400, 1600), response(1200, 900),
                                                         response(1000, 1000), response(800, 800)]) as get:
            images = remix.parse_product_link("https://detail.example.com/x")
        self.assertEqual(4, len(images))
        self.assertEqual((1536, 1024), (images[0]["width"], images[0]["height"]))
        self.assertTrue(images[0]["jpeg"].startswith("/9j/"))
        self.assertEqual(5, get.call_count)
        for call in get.call_args_list[1:]:
            self.assertEqual("https://detail.example.com/x", call.kwargs["headers"]["Referer"])

    def test_unreachable_pages_and_empty_results_are_reported(self):
        with patch.object(remix.httpx, "get", side_effect=httpx.ConnectError("down")), \
             self.assertRaises(ImageProblem) as raised:
            remix.parse_product_link("https://detail.example.com/x")
        self.assertEqual("LINK_FETCH_FAILED", raised.exception.code)
        page_response = httpx.Response(200, text="<html></html>", request=httpx.Request("GET", "https://detail.example.com/x"))
        with patch.object(remix.httpx, "get", return_value=page_response), \
             self.assertRaises(ImageProblem) as raised:
            remix.parse_product_link("https://detail.example.com/x")
        self.assertEqual("LINK_NO_IMAGE", raised.exception.code)

    def test_internal_addresses_are_rejected(self):
        for url in ("http://localhost:8080/item", "http://127.0.0.1/x", "http://192.168.1.4/x",
                    "http://10.0.0.1/x", "ftp://detail.example.com/x", "https://intranet.local/x",
                    "https://user:pass@example.com/x"):
            with self.assertRaises(ImageProblem, msg=url):
                remix.public_host(url)
        self.assertEqual("detail.tmall.com", remix.public_host("https://detail.tmall.com/item.htm?id=1"))


if __name__ == "__main__":
    unittest.main()
