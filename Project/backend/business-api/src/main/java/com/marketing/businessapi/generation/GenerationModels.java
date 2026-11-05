package com.marketing.businessapi.generation;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

public final class GenerationModels {
    private GenerationModels() {}
    public enum GenerationMode { TEXT_ONLY, IMAGE_ONLY, TEXT_AND_IMAGE }
    public enum CopyTone { FRESH_NATURAL, PLAYFUL, PROFESSIONAL, WARM }
    public enum ImageRatio { SQUARE_1_1, PORTRAIT_3_4, LANDSCAPE_16_9 }
    public enum TaskStatus { QUEUED, PROCESSING, SUCCEEDED, FAILED, CANCELLED }
    public record ProductSummary(String id, String name, String brandName, String imageUrl, String demo) {}
    public record ProductPage(List<ProductSummary> items, int page, int pageSize, long total) {}
    public record CreateTaskRequest(@NotBlank String productId, @Size(max = 64) String campaignId, @NotNull GenerationMode mode,
            @NotNull CopyTone copyTone, @NotNull ImageRatio imageRatio, @Size(max = 200) String requirements) {}
    public record CreateTaskResponse(String taskId, TaskStatus status, OffsetDateTime createdAt) {}
    public record QualityCheck(String name, boolean passed, String message) {}
    public record Candidate(String id, String copyTitle, String copyBody, List<String> hashtags, String imageUrl) {}
    public record GenerationResult(List<Candidate> candidates, List<QualityCheck> qualityChecks) {}
    public record TaskResponse(String taskId, TaskStatus status, int progress, String stage,
            GenerationResult result, TaskError error, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
    public record TaskListItem(String taskId, String productId, String productName, boolean productDemo,
            String campaignId, String campaignName,
            GenerationMode mode, TaskStatus status, int progress, String stage, String errorCode,
            OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
    public record TaskPage(List<TaskListItem> items, int page, int pageSize, long total) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CampaignPromptContext(String id, String name, String objective,
            String targetAudience, List<String> channels, String theme) {}
    public record TaskError(String errorCode, String message) {}
    public record ApiError(String code, String message, String traceId) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ConfirmedFact(String id, String name, String value) {}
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
            List<AiNodeExecution> executions, String errorCode, String errorMessage, String workflowVersion) {}
}
