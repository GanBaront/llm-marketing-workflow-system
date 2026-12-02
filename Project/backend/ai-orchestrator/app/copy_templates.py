"""
文件职责：按商品类别选择文案模板并组装模型输入上下文。
主要内容：CopyTemplate 数据类与 FRESH/DIGITAL/GENERAL 三个类别模板（含类别别名、详情感字段优先级与写作指令）；select_template 依据商品类别别名匹配模板；prepare_context 按渠道与字段优先级为已确认事实排序，在 CONTEXT_CHAR_BUDGET 字符预算内组装包含商品、活动、语气、渠道与事实的上下文。
"""
import json
import re
import unicodedata
from dataclasses import dataclass
from pathlib import Path

from .schemas import CopyGenerationRequest
from .copy_platforms import resolve_brief

CONTEXT_CHAR_BUDGET = 6000
TONE_LABELS = {"FRESH_NATURAL": "清新自然", "PLAYFUL": "活泼有趣",
               "PROFESSIONAL": "专业可信", "WARM": "温暖亲切"}


@dataclass(frozen=True)
class CopyTemplate:
    key: str
    version: str
    aliases: tuple[str, ...]
    detail_fields: tuple[str, ...]
    social_fields: tuple[str, ...]
    instructions: str


CATEGORY_ALIASES = json.loads(Path(__file__).with_name("category_aliases.json").read_text(encoding="utf-8"))

FRESH = CopyTemplate(
    "fresh", "fresh-copy-v1", tuple(CATEGORY_ALIASES["fresh"]),
    ("规格", "净含量", "重量", "产地", "产区", "储存", "储藏", "保存", "保质期", "包装", "品种"),
    ("口感", "风味", "食用", "场景", "外观", "颜色"),
    "围绕可核实的食用场景和鲜品属性组织文案。产地、保鲜时间、温度和储存方式都需要对应事实。",
)
DIGITAL = CopyTemplate(
    "digital", "digital-copy-v1", tuple(CATEGORY_ALIASES["digital"]),
    ("型号", "接口", "兼容", "适配", "系统", "规格", "续航", "电池", "容量", "功率", "连接", "协议", "尺寸"),
    ("佩戴", "使用场景", "重量", "设计", "外观", "颜色", "包装"),
    "围绕使用场景解释已确认的规格。保留型号、数值和单位，兼容平台、续航和接口须有对应依据。",
)
GENERAL = CopyTemplate("general", "general-copy-v2", (), (), (), "根据已有商品资料撰写通用文案。")


def compact_json(value) -> str:
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def select_template(category: str | None) -> CopyTemplate:
    parts = re.split(r"[/／>＞·、|]", unicodedata.normalize("NFKC", category or "").casefold())
    for part in reversed(parts):
        for template in (FRESH, DIGITAL):
            if part.strip() in template.aliases:
                return template
    return GENERAL


def prepare_context(request: CopyGenerationRequest, template: CopyTemplate) -> dict:
    product = request.product
    campaign = request.campaign
    channels, requirements = resolve_brief(request)
    context = {
        "product": product.model_dump(exclude={"confirmed_facts"}),
        "campaign": campaign.model_dump() if campaign else None,
        "copy_tone": TONE_LABELS[request.copy_tone],
        "requirements": requirements,
        "target_platforms": channels,
        "confirmed_facts": [],
    }
    social = any(c in ("小红书", "抖音电商", "微信视频号", "抖音", "微博", "微信公众号") for c in channels)
    detail = any(c in ("淘宝电商", "拼多多电商", "电商详情页") for c in channels) or not social
    primary, secondary = (template.detail_fields, template.social_fields) if detail else (
        template.social_fields, template.detail_fields)
    fields = primary + secondary + ("价格", "售价", "优惠", "件数", "运费", "发货", "售后")
    ranked = []
    for fact in product.confirmed_facts:
        rank = next((i for i, field in enumerate(fields) if field in fact.name), len(fields))
        if template is GENERAL or rank < len(fields):
            ranked.append((rank, fact))
    used = len(compact_json(context))
    if used > CONTEXT_CHAR_BUDGET:
        raise ValueError("活动资料超过上下文预算")
    for _, fact in sorted(ranked, key=lambda pair: pair[0]):
        item = fact.model_dump()
        size = len(compact_json(item)) + int(bool(context["confirmed_facts"]))
        if used + size <= CONTEXT_CHAR_BUDGET:
            context["confirmed_facts"].append(item)
            used += size
    return context
