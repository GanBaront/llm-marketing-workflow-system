/*
 * 文件职责：知识库模块的数据模型定义。
 * 主要内容：定义分类/状态/动作枚举（Category、Status、Action），以及创建、编辑、新版本、审批决策等请求 record 和 Viewer、Summary、Version、Detail、Page 等响应模型。
 */
package com.marketing.businessapi.knowledge;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class KnowledgeModels {
    private KnowledgeModels() {}

    public enum Status { DRAFT, PENDING, APPROVED, REJECTED, PUBLISHED, RETIRED }
    public enum Action { SUBMIT, APPROVE, REJECT, PUBLISH, RETIRE }
    public record Draft(@NotBlank @Size(max=120) String title, @Size(max=40) String channel,
                        @NotBlank @Size(max=2000) String body) {}
    public record Create(@NotNull UUID requestId, @NotBlank @Size(max=16) String category, @NotNull @Valid Draft draft) {}
    public record Edit(@Positive int revision, @NotNull @Valid Draft draft) {}
    public record NextVersion(@Positive int expectedVersion) {}
    public record Decision(@NotNull Action action, @Positive int revision, @Size(max=500) String comment) {}
    public record Viewer(String userId, boolean canReview, boolean canPublish) {}
    public record Summary(String id, String category, boolean demo, String title, Status status,
                          int latestVersion, Integer publishedVersion, LocalDateTime updatedAt) {}
    public record Version(int version, int revision, String title, String channel, String body, Status status,
                          String authorId, String author, String reviewer, String reviewNote, String publisher,
                          String retiredBy, LocalDateTime submittedAt, LocalDateTime reviewedAt,
                          LocalDateTime publishedAt, LocalDateTime retiredAt, LocalDateTime updatedAt,boolean contributed) {}
    public record Detail(Summary article, List<Version> versions, Viewer viewer) {}
    public record Page(List<Summary> items, int page, int pageSize, long total, Viewer viewer, List<String> categories) {}
}
