"""
文件职责：多平台文案的平台风格定义、系统指令生成与平台相关质量检查。
主要内容：PLATFORM_STYLES 定义小红书、抖音电商、微信视频号、拼多多电商、淘宝电商五个平台的写作风格；resolve_brief 解析活动渠道或工作台 brief 中的平台列表；platform_instructions 生成平台文体系统指令；check_platform_claims 校验价格/优惠/卖点等表述有已确认事实支撑；check_platform_sections 校验多平台文案按【平台名】分篇且顺序正确。
"""
import re

from .schemas import QualityCheck


PLATFORM_STYLES = {
    "小红书": "写成适合配图的种草笔记。用第一人称表达挑选偏好，从通勤或出游等具体场景切入，"
           "接住一个痛点，再写能从资料核对的细节和一个小提醒。短段落，适量 emoji，末尾放相关话题。"
           "避免参数堆砌、低价叫卖或假装亲测。",
    "抖音电商": "写成可以直接念的短视频口播。前三秒用提问或反差吸引停留，短句快速切换，"
             "从痛点转到一个镜头可展示的商品细节，最后给出简短行动提示。只在有依据时写福利或售后。",
    "微信视频号": "写成能转给家里人的生活分享。从家人一起出门、日常使用或送长辈的需要切入，"
              "用温和朴实的完整句子解释选用建议。避免网络热梗、夸张承诺、捏造家人的使用经历。",
    "拼多多电商": "写成直白的购买清单。先说商品和适用需求，再用短行交代单件规格、份量或组合。"
              "有已确认价格、运费或售后时写清实付和条件。资料不足就只写能核对的实用信息，省去氛围铺垫。",
    "淘宝电商": "写成搜索货架商品页。依次给出搜索标题、主图卖点、详情说明。标题自然组合品名、"
            "已确认规格和用途关键词；主图用短语，详情按已知参数分项，让买家方便对比。",
}

# This is the brief already emitted by the standalone workbench. Campaigns carry channels directly.
WORKBENCH_BRIEF = re.compile(r"^按平台分别写一段文案并标出平台名（([^（）\n]+)）。")
OFFER_OR_FEATURE = re.compile(
    r"(?:单|[一二两三四五六七八九十\d]+)[只件个支]装|包邮|免运费|破损包赔|运费险|工厂直[供发]|"
    r"防滑|不打滑|防指纹|不留指纹|防漏|不漏水|[¥￥]\s*\d+(?:\.\d+)?|\d+(?:\.\d+)?\s*元"
)


def resolve_brief(request):
    if request.campaign:
        return list(dict.fromkeys(request.campaign.channels)), request.requirements
    match = WORKBENCH_BRIEF.match(request.requirements or "")
    if match:
        return list(dict.fromkeys(match[1].split("、"))), request.requirements[match.end():].strip() or None
    return [], request.requirements


def platform_instructions(channels):
    styles = [f"{name}：{guide}" for name, guide in PLATFORM_STYLES.items() if name in channels]
    if not styles:
        return ""
    instructions = (
        "\n按目标平台决定文体和结构，整体语气仅微调用词。各平台独立成稿。"
        "第一人称可描述选购角度，不得编造购买、试用、测评或用户证言。"
        "价格、优惠、发货、包邮、售后、材质安全与性能都须有 confirmed_facts 依据，缺资料就省略。\n"
        "购物条件和承诺应保留原文限定。容量不能推断重量或能装进某个包，表面工艺不能推断防滑防指纹，"
        "商品名称也不能说明包装件数。场景写成选购建议。话题标签只用于适合标签的文体。\n"
    )
    if len(channels) > 1:
        instructions += ("按输入平台顺序在 copy_body 中逐个成稿。每篇以独占一行的【平台全名】开始，"
                         "仅平台标题使用这种括号。每篇须有独立内容，话题放在对应篇末，hashtags 返回空数组。\n")
    return instructions + "\n".join(styles)


def check_platform_claims(candidate, channels, facts):
    if not any(channel in PLATFORM_STYLES for channel in channels):
        return []
    text = "\n".join([candidate.copy_title, candidate.copy_body, *candidate.hashtags])
    # Require the cited clause, including conditions such as 满99元包邮.
    clauses = [part.strip() for fact in facts if fact["id"] in candidate.fact_ids
               for part in re.split(r"[。；;\n]", fact["value"]) if part.strip()]
    covered = [span.span() for clause in set(clauses) if OFFER_OR_FEATURE.search(clause)
               for span in re.finditer(re.escape(clause), text)]
    unsupported = list(dict.fromkeys(match[0] for match in OFFER_OR_FEATURE.finditer(text)
                                     if not any(a <= match.start() and match.end() <= b for a, b in covered)))
    if unsupported:
        return [QualityCheck(name="平台卖点依据", passed=False, message="移除或按已引用事实完整表述：" +
                             "、".join(unsupported))]
    return []


def check_platform_sections(body, channels):
    if len(channels) < 2 or not any(channel in PLATFORM_STYLES for channel in channels):
        return []
    parts = re.split(r"(?m)^[ \t]*【([^【】\r\n]+)】[ \t]*\r?$", body)
    texts = [text.strip() for text in parts[2::2]]
    passed = (not parts[0].strip() and parts[1::2] == channels and all(texts)
              and len(set(texts)) == len(channels))
    return [QualityCheck(name="平台分篇检查", passed=passed,
                         message="所选平台均有独立文案。" if passed else
                         "按顺序为每个平台写不同的正文，每篇开头单列标题：" +
                         "、".join(f"【{name}】" for name in channels))]
