"""
文件职责：文案候选的事实一致性与风险词质量检查。
主要内容：normalized/quantities 做文本与数量值归一化；check_candidate 检查 fact_ids 引用有效性、风险词（治疗、百分之百有效等），并按类别执行生鲜（产地、储存、保鲜时长）或数码（型号、接口、兼容平台、续航）的专项核对，返回 QualityCheck 列表。
"""
import re
import unicodedata

from .schemas import CopyCandidate, QualityCheck


def normalized(text: str) -> str:
    text = unicodedata.normalize("NFKC", text).casefold()
    text = re.sub(r"(?:usb|type)[\s‐‑-]*c(?![a-z])", "usb-c", text)
    text = re.sub(r"\s+", " ", text).strip().replace("安卓", "android")
    text = re.sub(r"(?<=\d)\s+(?=(?:mah|khz|ghz|hz|gb|tb|mb|kg|mm|cm|min|°c|克|斤|毫升|ml|瓦|小时|天|%|[ghwv]))", "", text)
    text = re.sub(r"\s*([~～至–—])\s*", r"\1", text)
    return text.replace("分钟", "min").replace("小时", "h").replace("千克", "kg").replace("毫升", "ml")


# Compare complete quantities, so e.g. 50克 cannot borrow evidence from 350克.
NUMBER = r"(?:\d+(?:\.\d+)?|[一二两三四五六七八九十百千万零〇]+)"
QUANTITY = re.compile(rf"(?<![\d.])[-−]?{NUMBER}(?:[-~～至–—]{NUMBER})?"
                      r"(?:mah|khz|ghz|hz|gb|tb|mb|kg|mm|cm|min|°c|克|斤|毫升|ml|瓦|小时|天|%|[ghwv])")
PORT = re.compile(r"usb[-‐]?[abc](?![a-z])|lightning|micro-?usb|hdmi")
PLATFORM = re.compile(r"android|安卓|ios|iphone|windows|macos|鸿蒙|全平台|所有设备")
MODEL_CODE = re.compile(r"(?<![a-z0-9])[a-z]{1,5}[- ]?\d{1,5}[a-z]?(?![a-z0-9])")
ORIGIN = re.compile(r"(?:来自|源自|产自|产于|原产地(?:为|是)?|产地(?:为|是|位于)?)[：:\s]*([\u4e00-\u9fff]{2,12})")
LOCAL_ORIGIN = re.compile(r"([\u4e00-\u9fff]{2,8})(?:直采|直供|产区)")
STORAGE = re.compile(r"冷藏|冷冻|常温|冷链")
RISK_TERMS = ("治疗", "治愈", "根治", "绝对有效", "百分之百有效", "100%有效")


def quantities(value: str) -> set[str]:
    result = set()
    for item in QUANTITY.findall(value):
        item = re.sub(r"[~～至–—]", "-", item)
        result.add(item[:-1] + "g" if item.endswith("克") else item)
    return result


def check_candidate(candidate: CopyCandidate, category: str, facts: list[dict]) -> list[QualityCheck]:
    sources = {item["id"]: item for item in facts}
    cited = [sources[key] for key in candidate.fact_ids if key in sources]
    valid_ids = all(key in sources for key in candidate.fact_ids)
    text = normalized("，".join((candidate.copy_title, candidate.copy_body, *candidate.hashtags)))
    risks = [word for word in RISK_TERMS if word in text]
    reference_message = "引用均来自本次选取的已确认事实。" if facts else "没有已确认事实，请人工核对通用表达。"
    if not valid_ids:
        reference_message = "存在未进入本次上下文的事实引用。"
    checks = [
        QualityCheck(name="事实引用检查", passed=valid_ids,
                     message=reference_message),
        QualityCheck(name="风险词提示", passed=not risks,
                     message="请修改以下表达：" + "、".join(risks) if risks else "未命中基础风险词。"),
    ]
    if category == "general":
        return checks

    def values(*names: str) -> list[str]:
        return [normalized(f["value"]) for f in cited if any(name in f["name"] for name in names)]

    errors = []
    supported = {token for f in cited for token in quantities(normalized(f["value"]))}
    if quantities(text) - supported:
        errors.append("数值或单位缺少相符的已引用事实")
    if category == "fresh":
        origins = values("产地", "产区")
        claims = ORIGIN.findall(text) + LOCAL_ORIGIN.findall(text)
        claims += re.findall(r"([\u4e00-\u9fff]{2,8}(?:省|市|自治区|自治州|县))(?=[\u4e00-\u9fff])", text)
        unsupported = any(not any(place in claim or claim.split("的")[0] in place for place in origins)
                          for claim in claims)
        if unsupported or (any(w in text for w in ("进口", "原产", "直采", "直供", "本地产")) and not origins):
            errors.append("产地表述需引用对应产地，缺少依据时请移除")
        storage = values("储存", "储藏", "保存", "保质", "保鲜")
        if any(not any(term in value for value in storage) for term in STORAGE.findall(text)):
            errors.append("储存方式与已确认资料不符")
        if re.search(r"保鲜期|保质期|可保鲜|长效保鲜|锁鲜\d", text) and not storage:
            errors.append("保鲜时长缺少相应的已确认事实")
        label = "生鲜事实检查"
    else:
        model_codes = set(MODEL_CODE.findall(text))
        supported_codes = {code for val in values("型号", "规格", "兼容", "适配", "协议", "接口", "连接")
                           for code in MODEL_CODE.findall(val)}
        if model_codes - supported_codes:
            errors.append("型号或设备编号缺少相符的已引用事实")
        ports = values("接口", "连接", "规格")
        if any(not any(term in PORT.findall(value) for value in ports) for term in PORT.findall(text)):
            errors.append("接口类型缺少对应规格依据")
        platforms = values("兼容", "适配", "系统")
        if ((not platforms and re.search(r"兼容|适配(?:各种|各类|主流|多种|多款|全系)", text))
                or any(not any(term in value for value in platforms) for term in PLATFORM.findall(text))):
            errors.append("兼容平台缺少对应依据")
        battery_values = values("续航", "电池")
        if "续航" in text or re.search(r"连续(?:播放|使用|通话)|待机时长", text):
            durations = {q for q in quantities(text) if q.endswith(("h", "min", "天"))}
            allowed = {q for value in battery_values for q in quantities(value)}
            if not battery_values or durations - allowed:
                errors.append("续航描述缺少相符的已确认事实")
        label = "数码规格检查"
    checks.append(QualityCheck(name=label, passed=not errors,
                               message="。".join(errors) if errors else "类别规则检查通过。"))
    return checks
