"""
文件职责：服务对内/对外的 pydantic 数据模型定义（全部为 extra="forbid" 严格模型）。
主要内容：商品与活动上下文（ProductContext/CampaignContext）、已确认事实 ConfirmedFact、发布知识 PublishedKnowledge/KnowledgeSource、文案请求与响应（CopyGenerationRequest/CopyGenerationResponse/CopyCandidate）、质量检查 QualityCheck，以及工作流执行记录与快照（NodeExecution/WorkflowSnapshot/ModelParameters）。
"""
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field


class ConfirmedFact(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=120)
    value: str = Field(min_length=1, max_length=2000)


class ProductContext(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=200)
    category: str | None = Field(default=None, max_length=120)
    brand_name: str = Field(default="", max_length=120)
    brand_positioning: str | None = Field(default=None, max_length=500)
    brand_tone: str | None = Field(default=None, max_length=120)
    confirmed_facts: list[ConfirmedFact] = Field(default_factory=list, max_length=100)


class CampaignContext(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=160)
    objective: str = Field(min_length=1, max_length=500)
    target_audience: str = Field(min_length=1, max_length=500)
    channels: list[str] = Field(min_length=1, max_length=8)
    theme: str = Field(min_length=1, max_length=500)


class KnowledgeReference(BaseModel):
    model_config = ConfigDict(extra="forbid")

    article_id: str = Field(min_length=1, max_length=64)
    version: int = Field(ge=1)
    category: str = Field(min_length=1, max_length=16)
    title: str = Field(min_length=1, max_length=120)
    channel: str | None = Field(default=None, max_length=40)


class PublishedKnowledge(KnowledgeReference):
    body: str = Field(min_length=1, max_length=2000)


class KnowledgeSource(KnowledgeReference):
    chunk_index: int = Field(ge=1)
    text: str = Field(min_length=1, max_length=280)


class CopyGenerationRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    task_id: str = Field(min_length=1, max_length=64)
    product: ProductContext
    published_knowledge: list[PublishedKnowledge] = Field(default_factory=list, max_length=6)
    campaign: CampaignContext | None = None
    copy_tone: Literal["FRESH_NATURAL", "PLAYFUL", "PROFESSIONAL", "WARM"]
    requirements: str | None = Field(default=None, max_length=2000)


class CopyCandidate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    copy_title: str = Field(min_length=1, max_length=500)
    copy_body: str = Field(min_length=1, max_length=5000)
    hashtags: list[str] = Field(default_factory=list, max_length=20)
    fact_ids: list[str] = Field(default_factory=list, max_length=100)


class QualityCheck(BaseModel):
    name: str
    passed: bool
    message: str


class NodeExecution(BaseModel):
    node_key: str
    status: Literal["SUCCEEDED", "FAILED"]
    started_at: datetime
    finished_at: datetime
    duration_ms: int = Field(ge=0)
    error_code: str | None = None


class ModelParameters(BaseModel):
    name: str | None = None
    temperature: float | None = None
    timeout_seconds: float | None = None


class WorkflowSnapshot(BaseModel):
    category: Literal["fresh", "digital", "general"]
    template_version: str
    channels: list[str]
    selected_facts: list[ConfirmedFact]
    knowledge_sources: list[KnowledgeSource] = Field(default_factory=list)
    omitted_fact_count: int
    cited_fact_ids: list[str]
    model: ModelParameters
    rewrite_reasons: list[str]


class CopyGenerationResponse(BaseModel):
    status: Literal["SUCCEEDED", "FAILED"]
    candidate: CopyCandidate | None = None
    quality_checks: list[QualityCheck] = Field(default_factory=list)
    executions: list[NodeExecution] = Field(default_factory=list)
    error_code: str | None = None
    error_message: str | None = None
    workflow_version: str = "copy-v1"
    workflow_trace: WorkflowSnapshot | None = None
