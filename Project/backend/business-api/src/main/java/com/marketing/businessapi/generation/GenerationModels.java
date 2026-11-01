package com.marketing.businessapi.generation;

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
    public record CreateTaskRequest(@NotBlank String productId, @NotNull GenerationMode mode,
            @NotNull CopyTone copyTone, @NotNull ImageRatio imageRatio, @Size(max = 200) String requirements) {}
    public record CreateTaskResponse(String taskId, TaskStatus status, OffsetDateTime createdAt) {}
    public record QualityCheck(String name, boolean passed, String message) {}
    public record Candidate(String id, String copyTitle, String copyBody, List<String> hashtags, String imageUrl) {}
    public record GenerationResult(List<Candidate> candidates, List<QualityCheck> qualityChecks) {}
    public record TaskResponse(String taskId, TaskStatus status, int progress, String stage,
            GenerationResult result, TaskError error, OffsetDateTime createdAt, OffsetDateTime updatedAt) {}
    public record TaskError(String errorCode, String message) {}
    public record ApiError(String code, String message, String traceId) {}
}
