# AI Orchestrator

FastAPI + LangGraph service for marketing copy and reference-based product photography. Spring Boot owns the task records and materials. Python 3.11 or newer is required.

## Configuration

Set variables in the AI service environment. Local startup with `python -m app` also reads this directory's private `.env`. Existing process variables take precedence. Restart the AI process after updating its credentials.

| Variable | Required | Purpose |
|---|---|---|
| `AI_INTERNAL_TOKEN` | Yes | Shared token for Spring Boot to call the internal endpoint |
| `DEEPSEEK_API_KEY` | For copy | DeepSeek API credential |
| `OPENAI_MODEL` | For copy | Text model name |
| `OPENAI_BASE_URL` | No | Provider-compatible API base URL; omit for the provider default |
| `OPENAI_TIMEOUT_SECONDS` | No | Model request timeout, defaults to `45` |
| `OPENAI_TEMPERATURE` | No | Sampling temperature from `0` to `2`, defaults to `0.7` |
| `DASHSCOPE_API_KEY` | For images | Alibaba Cloud Model Studio pay-as-you-go key for the configured workspace and region |
| `DASHSCOPE_BASE_URL` | For images | Workspace HTTPS endpoint, e.g. `https://<workspace-id>.cn-beijing.maas.aliyuncs.com/compatible-mode/v1` |
| `DASHSCOPE_VISION_MODEL` | No | Optional “AI 分析原图” text-output vision model, defaults to `qwen3-vl-plus` |
| `IMAGE_FONT_PATH` | No | Font file for Chinese titles and facts. Linux can use Noto Sans CJK, Windows uses Microsoft YaHei when installed |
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

## 参考样式 (remix)

`POST /internal/v1/generation/remix` takes one hot-item reference photo plus 1–5 of the merchant's own product photos (base64 JPEGs), a replication mode (`STYLE` follows the reference's look and adapts the scene to the merchant's product; `FAITHFUL` keeps the reference's layout closely), a kind (`MAIN` square main image / `DETAIL` follows the reference's ratio) and optional `requirements`. The prompt pins the product's look to the merchant's photos and lets the reference guide composition only; the multi-image request goes to `qwen-image-3.0-pro` as an array of data URLs.

`POST /internal/v1/generation/remix-parse` resolves a product link into reference pictures. It first scrapes the HTML (og:image, script JSON, markup) which works for server-rendered storefronts; script-driven ones (淘宝、天猫、京东、1688、拼多多) fall back to a browser render that collects image URLs from **JSON detail-API responses** (the item's real picture lists), the rendered DOM, lazy-load attributes and network responses, then downloads and downscales them (max 12, longest side 1536, ≥200 px, Referer forwarded). The render prefers the real system browser (`msedge`/`chrome` channel) over bundled Chromium, applies anti-automation patches and uses a persistent profile (`.browser-profile`) so cookies survive. Headless runs first; when a storefront walls headless browsers (淘宝 login/slider pages, detected via `login.`/`punish.` URLs or slider wording), the retry opens a real browser window and **waits up to ~2 minutes for the merchant's QR login**, watches for the session cookie (`unb`…), then reloads the item page and continues — one login is remembered for good. The render needs the optional component: `python -m pip install playwright` and `python -m playwright install chromium`. Without it, or when a site still demands login, the endpoint answers with a readable error that points to the upload-reference tab.

## Product images

`POST /internal/v1/generation/product-image` requires the internal token, a Base64 reference, product name, description, the confirmed title and text, the confirmed facts and a module role (`MAIN`, `SELLING_POINT`, `SCENE`, `DETAIL`, `SPEC`, `COMPARISON`, `STEPS`, `INGREDIENTS`, `BRAND_STORY` or `SERVICE`). The graph validates the reference and available text space before calling `qwen-image-3.0-pro` at `/images/generations`; each role gets its own scene instruction and the facts only constrain what the image may show. It downloads the signed image, adds the approved Chinese copy locally, and returns a 1200 × 1200 (MAIN) or 1200 × 1600 JPEG to Spring Boot. Each shot is saved as a separate material. [Model Studio Image API](https://help.aliyun.com/zh/model-studio/qwen-image-generation-and-editing-api-reference)

The close-up modules (`DETAIL`, `SELLING_POINT`, `INGREDIENTS`) are shot on a part of the photo rather than the whole product. The request carries it as `focus` (`box` in thousandths of the photo's width and height, and a `subject` name); the graph cuts that part from the full-resolution photo with a little room around it, widens it to the canvas ratio, and hands the crop to the model with a prompt that asks for a macro shot of that part filling the frame. Without a `focus` the module falls back to the whole photo and the general prompt. Sending the whole photo with a "micro detail" instruction is what produced re-skinned copies of the original, which is why the part is cut out first.

`POST /internal/v1/generation/image-analysis` takes a Base64 reference, the product name, up to six confirmed facts, the merchant's own wording (`description`, e.g. "女士拖鞋"). The vision model returns `description`, a 180–320 character image prompt that expands the merchant's wording with what is visible in the photo, a `composition` suggestion and the selected `roles` and `shots`: one proposal per selected module, in that order, with a title, the lines of typeset text, the fact ids it relies on and a composition hint. Close-up modules also get a `focus`: the model frames the part in pixels of the photo it was shown and the service converts the box to thousandths; a box that is too small, too large or unusable is dropped and the shot stays on the whole photo. Unknown modules, duplicates and fact ids that were not supplied are dropped; a selected module the model skipped comes back as an empty shot, and a response without any usable shot is reported as `VISION_INVALID_OUTPUT`. The merchant edits the proposal in the workbench before generation, so nothing from this step reaches an image unreviewed. [Workspace endpoints and credentials](https://help.aliyun.com/zh/model-studio/base-url)

Install development dependencies with `python -m pip install -r requirements-dev.txt` and run `python -m unittest discover -s tests`. These tests use controlled images and make no billable requests.
