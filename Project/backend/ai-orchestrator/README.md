# AI Orchestrator

FastAPI + LangGraph service for the first real text-generation workflow. The service requires Python 3.11 or newer, does not connect to MySQL, and is intended to be called by the Spring Boot business API.

## Configuration

Set these environment variables in the local shell or deployment environment; do not commit `.env` files or print secret values:

| Variable | Required | Purpose |
|---|---|---|
| `AI_INTERNAL_TOKEN` | Yes | Shared token for Spring Boot to call the internal endpoint |
| `DEEPSEEK_API_KEY` | Yes for generation | DeepSeek API credential |
| `OPENAI_MODEL` | Yes for generation | Provider model name |
| `OPENAI_BASE_URL` | No | Provider-compatible API base URL; omit for the provider default |
| `OPENAI_TIMEOUT_SECONDS` | No | Model request timeout, defaults to `45` |
| `OPENAI_TEMPERATURE` | No | Sampling temperature from `0` to `2`, defaults to `0.7` |
| `AI_HOST` | No | Bind address, defaults to `127.0.0.1` |
| `AI_PORT` | No | Listen port, defaults to `8000` |

## Run locally

```powershell
cd Project/backend/ai-orchestrator
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
python -m app
```

`GET /health` checks process liveness. `POST /internal/v1/generation/copy` requires `X-Internal-Token` and accepts only the product context selected by Spring Boot. It returns a structured workflow result and node execution summaries. Missing model credentials produce a sanitized task failure; the service never returns fabricated copy as a real model result.

The copy graph routes fresh goods and consumer electronics to category-specific checks. Other categories use the general template. A failed quality check can trigger one revision. When Spring Boot supplies `X-Workflow-Timeout-Seconds`, the first call and the revision share that time budget. The service returns a structured `workflow_trace` for persistence alongside the ordered node executions. See the [category workflow and demo records](../../docs/workflows/category-copy.md).

Install development test dependencies with `python -m pip install -r requirements-dev.txt`; run tests from this directory with `python -m unittest discover -s tests`.
