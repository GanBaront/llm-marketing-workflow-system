/*
 * 文件职责：商品目录模块的数据模型定义。
 * 主要内容：包含品牌请求/摘要/分页（BrandRequest、BrandSummary、BrandPage）、商品（ProductRequest、ManagedProduct、ManagedProductPage）与商品事实（ProductFactRequest、ProductFact、ConfirmFactRequest）等 record。
 */
package com.marketing.businessapi.catalog;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public final class CatalogModels {
    private CatalogModels() {}

    public record BrandRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 5000) String description,
            @Size(max = 500) String positioning,
            @Size(max = 120) String tone,
            @Size(max = 5000) String visualGuidelines,
            @Pattern(regexp = "ACTIVE|INACTIVE") String status) {}

    public record BrandSummary(String id, String name, String description, String positioning,
            String tone, String visualGuidelines, String status, LocalDateTime updatedAt) {}
    public record BrandPage(List<BrandSummary> items, int page, int pageSize, long total) {}

    public record ProductRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 64) String brandId,
            @Size(max = 120) String category,
            @Size(max = 1000) String imageUrl,
            @Pattern(regexp = "ACTIVE|INACTIVE") String status,
            Boolean demo,
            @Pattern(regexp = "ast_[a-f0-9]{16}") String removeImageAssetId) {}

    public record ManagedProduct(String id, String name, String brandId, String brandName,
            String category, String imageUrl, String status, boolean demo,
            long confirmedFactCount, LocalDateTime updatedAt) {}
    public record ManagedProductPage(List<ManagedProduct> items, int page, int pageSize, long total) {}

    public record ProductFactRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 2000) String value,
            @Pattern(regexp = "USER_CONFIRMED|IMAGE_OBSERVED|AI_INFERRED") String sourceType,
            @Size(max = 500) String sourceNote) {}

    public record ProductFact(long id, String productId, String name, String value,
            String sourceType, boolean confirmed, String sourceNote, LocalDateTime updatedAt) {}
    public record ConfirmFactRequest(boolean confirmed) {}
}
