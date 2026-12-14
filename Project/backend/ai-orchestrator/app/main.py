"""
文件职责：FastAPI 应用与全部内部 HTTP 端点的定义。
主要内容：app 暴露 /health 与 /internal/v1/generation/* 系列端点（文案 copy、商品图 product-image、图片分析 image-analysis、去水印 watermark-erase、精修 product-retouch、抠图 cutout、参考样式 remix/remix-parse）；中间件按端点限制请求体大小；require_internal_token 用 AI_INTERNAL_TOKEN 做 HMAC 常量时间比较认证；ImageProblem 异常统一转为 422 响应。
"""
import hmac
import os

from fastapi import Depends, FastAPI, Header, HTTPException, Request, status
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

from .schemas import CopyGenerationRequest, CopyGenerationResponse
from .workflow import run_copy_workflow
from . import cutout, product_images, product_retouch, remix, watermarks
from .image_layout import ImageProblem

app = FastAPI(title="Marketing AI Orchestrator", version="0.1.0")
MAX_REQUEST_BYTES = 256 * 1024


@app.middleware("http")
async def limit_internal_request_size(request: Request, call_next):
    if request.url.path.startswith("/internal/v1/generation/"):
        limit = 4 * 1024 * 1024 if request.url.path.endswith(("/watermark-erase", "/product-retouch", "/cutout")) else (
            12 * 1024 * 1024 if request.url.path.endswith("/remix") else (
            15 * 1024 * 1024 if request.url.path.endswith(("/product-image", "/image-analysis")) else MAX_REQUEST_BYTES))
        content_length = request.headers.get("content-length")
        if content_length and (not content_length.isdigit() or int(content_length) > limit):
            return JSONResponse(status_code=413, content={"detail": "内部请求内容过大"})
    return await call_next(request)


def require_internal_token(x_internal_token: str | None = Header(default=None)) -> None:
    expected = os.getenv("AI_INTERNAL_TOKEN", "").strip()
    if not expected:
        raise HTTPException(status_code=503, detail="AI 服务内部认证尚未配置")
    if not x_internal_token or not hmac.compare_digest(expected, x_internal_token):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="未授权的内部请求")


@app.get("/internal/v1/models", dependencies=[Depends(require_internal_token)])
def models() -> dict:
    from .model_usage import snapshot
    from .bailian_images import IMAGE_MODEL
    from .chat_models import DEFAULT_VISION_MODEL
    return {"calls": snapshot(), "copy": os.getenv("OPENAI_MODEL", "").strip(),
            "image": IMAGE_MODEL,
            "vision": os.getenv("DASHSCOPE_VISION_MODEL", "").strip() or DEFAULT_VISION_MODEL}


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


@app.exception_handler(ImageProblem)
async def image_problem(request: Request, problem: ImageProblem):
    return JSONResponse(status_code=422, content={"code": problem.code, "message": str(problem)})


@app.post("/internal/v1/generation/product-image", dependencies=[Depends(require_internal_token)])
def product_image(request: product_images.ImageRequest):
    return product_images.render_image(request)


@app.post("/internal/v1/generation/image-analysis", dependencies=[Depends(require_internal_token)])
def analyze_product(request: product_images.AnalysisRequest):
    return product_images.analyze(request)


@app.post("/internal/v1/generation/watermark-erase", dependencies=[Depends(require_internal_token)])
def erase_marks(request: watermarks.EraseRequest):
    return watermarks.erase(request)


@app.post("/internal/v1/generation/product-retouch", dependencies=[Depends(require_internal_token)])
def retouch_product(request: product_retouch.RetouchRequest):
    return product_retouch.retouch(request)


@app.post("/internal/v1/generation/cutout", dependencies=[Depends(require_internal_token)])
def cutout_product(request: cutout.CutoutRequest):
    return cutout.cutout(request)


@app.post("/internal/v1/generation/remix-parse", dependencies=[Depends(require_internal_token)])
def parse_product_page(request: remix.ParseRequest):
    return {"images": remix.parse_product_link(request.url)}


@app.post("/internal/v1/generation/remix", dependencies=[Depends(require_internal_token)])
def remix_image(request: remix.RemixRequest):
    return remix.remix(request)
