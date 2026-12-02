"""
文件职责：AI 编排服务的命令行启动入口（python -m app）。
主要内容：先从项目根目录的 .env 加载环境变量，再用 uvicorn 启动 FastAPI 应用 app.main:app，监听 AI_HOST/AI_PORT 指定的地址与端口（默认 127.0.0.1:8000）。
"""
import os
from pathlib import Path

import uvicorn
from dotenv import load_dotenv


if __name__ == "__main__":
    load_dotenv(Path(__file__).resolve().parents[1] / ".env", override=False)
    uvicorn.run(
        "app.main:app",
        host=os.getenv("AI_HOST", "127.0.0.1"),
        port=int(os.getenv("AI_PORT", "8000")),
    )
