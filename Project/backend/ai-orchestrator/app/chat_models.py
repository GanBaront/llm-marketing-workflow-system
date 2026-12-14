"""LangChain chat-model access for the AI service: one place that knows the provider credentials and builds
chat models from environment configuration. Chat-style calls go through LangChain (photo analysis here,
copy generation via workflow.py's own factory); image-generation endpoints are not a chat protocol and stay
on direct HTTP in bailian_images.call_bailian."""
import os
from typing import Protocol
from urllib.parse import urlsplit

from langchain_core.messages import HumanMessage
from openai import APIConnectionError, APITimeoutError, AuthenticationError, NotFoundError, \
    PermissionDeniedError, RateLimitError

from .image_layout import ImageProblem

DEFAULT_VISION_MODEL = "qwen3-vl-plus"


class ChatModel(Protocol):
    model_name: str

    def invoke(self, messages: list, **kwargs) -> object: ...


def _configured_base() -> str:
    """Bailian's OpenAI-compatible endpoint, validated the same way call_bailian validates its own."""
    base = os.getenv("DASHSCOPE_BASE_URL", "").strip().rstrip("/")
    url = urlsplit(base)
    if (url.scheme != "https" or not (url.hostname or "").endswith(".aliyuncs.com")
            or url.username or url.password or url.query or url.fragment or url.path != "/compatible-mode/v1"):
        raise ImageProblem("IMAGE_MODEL_NOT_CONFIGURED", "请使用百炼工作空间的 HTTPS 兼容模式地址。")
    return base


def vision_chat_model() -> ChatModel:
    """The multimodal model that looks at photos (Bailian compatible mode, qwen3-vl-plus by default)."""
    api_key = os.getenv("DASHSCOPE_API_KEY", "").strip()
    if not api_key:
        raise ImageProblem("IMAGE_MODEL_NOT_CONFIGURED", "AI 服务需要配置 DASHSCOPE_API_KEY。")
    from langchain_openai import ChatOpenAI

    return ChatOpenAI(model=os.getenv("DASHSCOPE_VISION_MODEL", "").strip() or DEFAULT_VISION_MODEL,
                      api_key=api_key, base_url=_configured_base(), timeout=120, max_retries=0, temperature=0.2)


def invoke_vision(source: str, instructions: str) -> tuple[str, str]:
    """Sends one photo plus instructions to the vision model and returns (content, model name)."""
    try:
        model = vision_chat_model()
        from .model_usage import count_call
        count_call("vision")
        response = model.invoke([HumanMessage(content=[
            {"type": "image_url", "image_url": {"url": source}},
            {"type": "text", "text": instructions},
        ])])
        content = response.content
        if not isinstance(content, str):
            content = "".join(str(part.get("text", "")) for part in content if isinstance(part, dict))
        return content.strip(), model.model_name
    except ImageProblem:
        raise
    except (AuthenticationError, NotFoundError, PermissionDeniedError, RateLimitError,
            APIConnectionError, APITimeoutError) as error:
        raise _map_provider_error(error) from error
    except Exception as error:
        raise _map_provider_error(error) from error


def _map_provider_error(error: Exception) -> ImageProblem:
    if isinstance(error, AuthenticationError):
        return ImageProblem("DASHSCOPE_INVALID_API_KEY", "百炼返回 401，请核对 API Key 与工作空间及地域是否匹配。")
    if isinstance(error, PermissionDeniedError | NotFoundError):
        return ImageProblem("DASHSCOPE_ACCESS_DENIED", "当前百炼工作空间无法使用视觉模型，请在控制台开通后重试。")
    if isinstance(error, RateLimitError):
        return ImageProblem("DASHSCOPE_RATE_LIMIT", "百炼额度或请求频率已达限制，请稍后重试。")
    if isinstance(error, APITimeoutError):
        return ImageProblem("IMAGE_TIMEOUT", "百炼视觉模型响应超时，请重试。")
    if isinstance(error, APIConnectionError):
        return ImageProblem("DASHSCOPE_UNAVAILABLE", "无法读取阿里云百炼的响应。")
    return ImageProblem("DASHSCOPE_REQUEST_FAILED", "百炼未完成本次请求。")
