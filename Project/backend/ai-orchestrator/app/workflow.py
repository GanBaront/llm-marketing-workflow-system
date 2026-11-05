import json
import os
import time
from datetime import UTC, datetime
from typing import Any, Protocol, TypedDict

from langchain_core.messages import HumanMessage, SystemMessage
from langgraph.graph import END, START, StateGraph

from .schemas import CopyCandidate, CopyGenerationRequest, NodeExecution, QualityCheck

COPY_TONE_LABELS = {
    "FRESH_NATURAL": "清新自然",
    "PLAYFUL": "活泼有趣",
    "PROFESSIONAL": "专业可信",
    "WARM": "温暖亲切",
}


class ChatModel(Protocol):
    def invoke(self, messages: list[Any]) -> Any: ...


class WorkflowState(TypedDict, total=False):
    request: dict[str, Any]
    context: dict[str, Any]
    candidate: dict[str, Any]
    quality_checks: list[dict[str, Any]]


class WorkflowFailure(Exception):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.user_message = message


def create_chat_model() -> ChatModel:
    api_key = os.getenv("DEEPSEEK_API_KEY", "").strip()
    model_name = os.getenv("OPENAI_MODEL", "").strip()
    if not api_key or not model_name:
        raise WorkflowFailure("MODEL_NOT_CONFIGURED", "AI 模型尚未配置，请联系管理员。")

    from langchain_openai import ChatOpenAI

    base_url = os.getenv("OPENAI_BASE_URL", "").strip() or None
    try:
        timeout = float(os.getenv("OPENAI_TIMEOUT_SECONDS", "45"))
        temperature = float(os.getenv("OPENAI_TEMPERATURE", "0.7"))
    except ValueError as error:
        raise WorkflowFailure("MODEL_CONFIGURATION_INVALID", "AI 模型配置无效。") from error
    if not 0 < timeout <= 300 or not 0 <= temperature <= 2:
        raise WorkflowFailure("MODEL_CONFIGURATION_INVALID", "AI 模型配置无效。")
    return ChatOpenAI(
        model=model_name,
        api_key=api_key,
        base_url=base_url,
        timeout=timeout,
        max_retries=0,
        temperature=temperature,
    )


def _response_text(response: Any) -> str:
    content = getattr(response, "content", response)
    if isinstance(content, str):
        return content.strip()
    if isinstance(content, list):
        return "".join(str(item.get("text", "")) for item in content if isinstance(item, dict)).strip()
    return ""


def build_workflow(model: ChatModel, executions: list[NodeExecution]):
    allowed_risk_terms = ("治疗", "治愈", "根治", "绝对有效", "百分之百有效")

    def instrument(node_key: str, operation):
        def run(state: WorkflowState) -> dict[str, Any]:
            started = datetime.now(UTC)
            clock_start = time.monotonic()
            try:
                result = operation(state)
            except Exception as error:
                executions.append(NodeExecution(
                    node_key=node_key,
                    status="FAILED",
                    started_at=started,
                    finished_at=datetime.now(UTC),
                    duration_ms=max(0, round((time.monotonic() - clock_start) * 1000)),
                    error_code=getattr(error, "code", "WORKFLOW_STEP_FAILED"),
                ))
                raise
            executions.append(NodeExecution(
                node_key=node_key,
                status="SUCCEEDED",
                started_at=started,
                finished_at=datetime.now(UTC),
                duration_ms=max(0, round((time.monotonic() - clock_start) * 1000)),
            ))
            return result
        return run

    def prepare_context(state: WorkflowState) -> dict[str, Any]:
        request = CopyGenerationRequest.model_validate(state["request"])
        facts = [fact.model_dump() for fact in request.product.confirmed_facts]
        return {
            "context": {
                "task_id": request.task_id,
                "product": {
                    "id": request.product.id,
                    "name": request.product.name,
                    "category": request.product.category,
                    "brand_name": request.product.brand_name,
                    "brand_positioning": request.product.brand_positioning,
                    "brand_tone": request.product.brand_tone,
                },
                "confirmed_facts": facts,
                "copy_tone": COPY_TONE_LABELS[request.copy_tone],
                "requirements": request.requirements,
                "campaign": request.campaign.model_dump() if request.campaign else None,
            }
        }

    def generate_copy(state: WorkflowState) -> dict[str, Any]:
        context = state["context"]
        system_prompt = (
            "你是营销文案助手。只可将 confirmed_facts 中的内容作为商品事实；"
            "不得推断成分、功效、产地、认证或性能。事实列表为空时，只能围绕商品名称和品牌语气写一般表达。"
            "campaign 中的活动目标、客群、渠道和主题只用于调整表达方向，不是商品事实或证明材料。"
            "遵循用户要求但不得编造。仅返回 JSON 对象，字段为 copy_title、copy_body、hashtags、fact_ids。"
            "fact_ids 只能引用输入中 confirmed_facts 的 id。"
        )
        try:
            response = model.invoke([
                SystemMessage(content=system_prompt),
                HumanMessage(content=json.dumps(context, ensure_ascii=False)),
            ])
            candidate = CopyCandidate.model_validate(json.loads(_response_text(response)))
        except WorkflowFailure:
            raise
        except Exception as error:
            raise WorkflowFailure("MODEL_RESPONSE_INVALID", "模型未返回可用的文案结果，请重试。") from error
        return {"candidate": candidate.model_dump()}

    def quality_check(state: WorkflowState) -> dict[str, Any]:
        candidate = CopyCandidate.model_validate(state["candidate"])
        context = state["context"]
        confirmed_ids = {fact["id"] for fact in context["confirmed_facts"]}
        references_valid = set(candidate.fact_ids).issubset(confirmed_ids)
        full_copy = f"{candidate.copy_title}\n{candidate.copy_body}"
        risk_terms = [term for term in allowed_risk_terms if term in full_copy]
        fact_message = (
            "引用均来自已确认商品事实。" if references_valid
            else "文案引用了不存在或未确认的商品事实。"
        )
        if not context["confirmed_facts"]:
            fact_message = "没有已确认商品事实；仅生成通用表达，请人工核对。"
        checks = [
            QualityCheck(name="事实引用检查", passed=references_valid, message=fact_message),
            QualityCheck(
                name="风险词提示",
                passed=not risk_terms,
                message="未命中基础风险词。" if not risk_terms else f"发现需人工复核的表达：{'、'.join(risk_terms)}。",
            ),
        ]
        return {"quality_checks": [check.model_dump() for check in checks]}

    def finalize_result(_state: WorkflowState) -> dict[str, Any]:
        return {}

    graph = StateGraph(WorkflowState)
    graph.add_node("prepare_context", instrument("prepare_context", prepare_context))
    graph.add_node("generate_copy", instrument("generate_copy", generate_copy))
    graph.add_node("quality_check", instrument("quality_check", quality_check))
    graph.add_node("finalize_result", instrument("finalize_result", finalize_result))
    graph.add_edge(START, "prepare_context")
    graph.add_edge("prepare_context", "generate_copy")
    graph.add_edge("generate_copy", "quality_check")
    graph.add_edge("quality_check", "finalize_result")
    graph.add_edge("finalize_result", END)
    return graph.compile()


def run_copy_workflow(request: CopyGenerationRequest, model_factory=create_chat_model):
    executions: list[NodeExecution] = []
    failure: WorkflowFailure | None = None
    result: dict[str, Any] = {}
    try:
        model = model_factory()
        workflow = build_workflow(model, executions)
        result = workflow.invoke({"request": request.model_dump()}, config={"recursion_limit": 8})
    except WorkflowFailure as error:
        failure = error
    except Exception as error:
        failure = WorkflowFailure("WORKFLOW_FAILED", "生成流程暂时失败，请稍后重试。")
        failure.__cause__ = error

    candidate = CopyCandidate.model_validate(result["candidate"]) if failure is None else None
    checks = [QualityCheck.model_validate(item) for item in result.get("quality_checks", [])] if failure is None else []
    failed_check = next((check for check in checks if not check.passed), None)
    if failed_check:
        failure = WorkflowFailure("QUALITY_CHECK_FAILED", "文案未通过基础质量检查，请调整要求后重试。")
    return {
        "status": "FAILED" if failure else "SUCCEEDED",
        "candidate": candidate,
        "quality_checks": checks,
        "executions": executions,
        "error_code": failure.code if failure else None,
        "error_message": failure.user_message if failure else None,
    }
