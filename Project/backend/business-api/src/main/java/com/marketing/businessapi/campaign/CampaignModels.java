/*
 * 文件职责：营销活动模块的数据模型定义。
 * 主要内容：包含活动创建/更新请求 CampaignRequest（含渠道列表、文案语气、状态校验）、响应实体 Campaign 及分页 CampaignPage。
 */
package com.marketing.businessapi.campaign;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public final class CampaignModels {
    private CampaignModels() {}

    public record CampaignRequest(
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Size(max = 64) String productId,
            @NotBlank @Size(max = 500) String objective,
            @NotBlank @Size(max = 500) String targetAudience,
            @NotEmpty @Size(max = 8) List<@NotBlank @Size(max = 40) String> channels,
            @NotBlank @Size(max = 500) String theme,
            @NotNull com.marketing.businessapi.generation.GenerationModels.CopyTone copyTone,
            @Size(max = 200) String requirements,
            @Pattern(regexp = "DRAFT|ACTIVE|COMPLETED|ARCHIVED") String status,
            LocalDateTime startAt,
            LocalDateTime endAt) {}

    public record Campaign(String id, String name, String productId, String productName,
            boolean productDemo, String objective, String targetAudience, List<String> channels,
            String theme, com.marketing.businessapi.generation.GenerationModels.CopyTone copyTone,
            String requirements, String status, LocalDateTime startAt, LocalDateTime endAt,
            LocalDateTime createdAt, LocalDateTime updatedAt) {}
    public record CampaignPage(List<Campaign> items, int page, int pageSize, long total) {}
}
