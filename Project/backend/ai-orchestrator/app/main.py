import hmac
import os

from fastapi import Depends, FastAPI, Header, HTTPException, Request, status
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

from .schemas import CopyGenerationRequest, CopyGenerationResponse
from .workflow import run_copy_workflow

app = FastAPI(title="Marketing AI Orchestrator", version="0.1.0")
MAX_REQUEST_BYTES = 256 * 1024


@app.middleware("http")
async def limit_internal_request_size(request: Request, call_next):
    if request.url.path == "/internal/v1/generation/copy":
        content_length = request.headers.get("content-length")
        if content_length and int(content_length) > MAX_REQUEST_BYTES:
            return JSONResponse(status_code=413, content={"detail": "内部请求内容过大"})
    return await call_next(request)


def require_internal_token(x_internal_token: str | None = Header(default=None)) -> None:
    expected = os.getenv("AI_INTERNAL_TOKEN", "").strip()
    if not expected:
        raise HTTPException(status_code=503, detail="AI 服务内部认证尚未配置")
    if not x_internal_token or not hmac.compare_digest(expected, x_internal_token):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="未授权的内部请求")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post(
    "/internal/v1/generation/copy",
    response_model=CopyGenerationResponse,
    dependencies=[Depends(require_internal_token)],
)
async def generate_copy(request: CopyGenerationRequest,
                        x_workflow_timeout_seconds: int | None = Header(default=None, gt=0)) -> CopyGenerationResponse:
    result = await run_in_threadpool(run_copy_workflow, request, timeout_seconds=x_workflow_timeout_seconds)
    return CopyGenerationResponse(**result)
