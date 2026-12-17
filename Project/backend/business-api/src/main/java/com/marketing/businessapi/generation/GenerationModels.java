/*
 * 文件职责：内容生成模块的数据模型定义。
 * 主要内容：定义生成模式/文案语气/图片比例/任务状态枚举，任务创建与响应、候选文案、质量检查等模型，以及与 AI 编排服务交互的 SnakeCase 请求/响应 record（AiCopyResponse、WorkflowTrace 等）。
 */
package com.marketing.businessapi.generation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.marketing.businessapi.generation.image.ProductImages;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

public final class GenerationModels {
    private GenerationModels() {}
    public enum GenerationMode { TEXT_ONLY, IMAGE_ONLY, TEXT_AND_IMAGE, REMIX, RETOUCH, WATERMARK, CUTOUT }
    public enum CopyTone { FRESH_NATURAL, PLAYFUL, PROFESSIONAL, WARM }
    public enum ImageRatio { SQUARE_1_1, PORTRAIT_3_4, LANDSCAPE_16_9 }
    public enum TaskStatus { QUEUED, PROCESSING, SUCCEEDED, FAILED, CANCELLED }
    public record ProductSummary(String id, String name, String brandName, String imageUrl, String demo) {}
    public record ProductPage(List<ProductSummary> items, int page, int pageSize, long total) {}
    public static final int COPY_REQUIREMENTS_LIMIT = 2000;

    public record CreateTaskRequest(@NotBlank String productId, @Size(max = 64) String campaignId, @NotNull GenerationMode mode,
            @NotNull CopyTone copyTone, @NotNull ImageRatio imageRatio, @Size(max = COPY_REQUIREMENTS_LIMIT) String requirements,
            @Size(max = 64) String referenceAssetId, @Size(max = 1000) String imageDescription,
            @Size(max = ProductImages.MAX_SHOTS) List<ProductImages.ShotInput> imageShots) {
        public CreateTaskRequest(String productId, String campaignId, GenerationMode mode, CopyTone copyTone,
                ImageRatio imageRatio, String requirements) {
            this(productId, campaignId, mode, copyTone, imageRatio, requirements, null, null, null);
        }
    }
    public record CreateTaskResponse(String taskId, TaskStatus status, OffsetDateTime createdAt) {}
    public record QualityCheck(String name, boolean passed, String message) {}
    public record Candidate(String id, String copyTitle, String copyBody, List<String> hashtags, String imageUrl,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ProductImages.Output> images, boolean published) {
        public Candidate(String id,String copyTitle,String copyBody,List<String> hashtags,String imageUrl,
                         List<ProductImages.Output> images) {
            this(id,copyTitle,copyBody,hashtags,imageUrl,images,false);
        }
    }
    public record GenerationResult(List<Candidate> candidates, List<QualityCheck> qualityChecks) {}
    public record TaskResponse(String taskId, TaskStatus status, int progress, String stage,
            GenerationResult result, TaskError error, OffsetDateTime createdAt, OffsetDateTime updatedAt,
            @JsonInclude(JsonInclude.Include.ALWAYS) WorkflowTrace workflowTrace, GenerationMode mode,
            ProductImages.Brief imageInput, Integer imageRetryCount, boolean editable) {
        public TaskResponse(String id, TaskStatus status, int progress, String stage, GenerationResult result,
                TaskError error, OffsetDateTime createdAt, OffsetDateTime updatedAt, WorkflowTrace trace,
                GenerationMode mode, ProductImages.Brief input, Integer retries) {
            this(id,status,progress,stage,result,error,createdAt,updatedAt,trace,mode,input,retries,false);
        }
        public TaskResponse(String taskId, TaskStatus status, int progress, String stage, GenerationResult result,
                TaskError error, OffsetDateTime createdAt, OffsetDateTime updatedAt, WorkflowTrace trace) {
            this(taskId, status, progress, stage, result, error, createdAt, updatedAt, trace, null, null, null);
        }
    }
    public record TaskListItem(String taskId, String productId, String productName, boolean productDemo,
            String campaignId, String campaignName,
            GenerationMode mode, TaskStatus status, int progress, String stage, String errorCode,
            OffsetDateTime createdAt, OffsetDateTime updatedAt,boolean editable) {}
    public record TaskPage(List<TaskListItem> items, int page, int pageSize, long total) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CampaignPromptContext(String id, String name, String objective,
            String targetAudience, List<String> channels, String theme) {}
    public record TaskError(String errorCode, String message) {}
    public record ApiError(String code, String message, String traceId) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ConfirmedFact(String id, String name, String value) {}
    public record ModelParameters(String name, Double temperature, @JsonAlias("timeout_seconds") Double timeoutSeconds) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PublishedKnowledge(String articleId, String category, int version, String title, String channel, String body) {}
    public record KnowledgeSource(@JsonAlias("article_id") String articleId, int version,
            @JsonAlias("chunk_index") int chunkIndex, String title, String category, String channel, String text) {}
    public record WorkflowSnapshot(String category, @JsonAlias("template_version") String templateVersion,
            List<String> channels, @JsonAlias("selected_facts") List<ConfirmedFact> selectedFacts,
            @JsonAlias("omitted_fact_count") int omittedFactCount, @JsonAlias("cited_fact_ids") List<String> citedFactIds,
            ModelParameters model, @JsonAlias("rewrite_reasons") List<String> rewriteReasons,
            @JsonAlias("knowledge_sources") List<KnowledgeSource> knowledgeSources) {}
    public record TraceNode(String nodeKey, String status, long durationMs, String errorCode) {}
    public record WorkflowTrace(WorkflowSnapshot context, List<TraceNode> nodes) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record GenerationProductContext(String id, String name, String category, String brandName,
            String brandPositioning, String brandTone, List<ConfirmedFact> confirmedFacts) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AiCopyCandidate(String copyTitle, String copyBody, List<String> hashtags, List<String> factIds) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AiNodeExecution(String nodeKey, String status, OffsetDateTime startedAt,
            OffsetDateTime finishedAt, long durationMs, String errorCode) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AiQualityCheck(String name, boolean passed, String message) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AiCopyResponse(String status, AiCopyCandidate candidate, List<AiQualityCheck> qualityChecks,
            List<AiNodeExecution> executions, String errorCode, String errorMessage, String workflowVersion,
            WorkflowSnapshot workflowTrace) {}
}
