/*
 * 文件职责：商品目录的业务服务层，负责品牌、商品与商品事实的增删改查及校验。
 * 主要内容：校验分页/状态参数、品牌与商品的存在性；商品事实按来源类型（用户录入/AI 推断等）处理，仅用户录入的事实可确认，数据操作委托 CatalogRepository。
 */
package com.marketing.businessapi.catalog;

import com.marketing.businessapi.catalog.CatalogModels.*;
import com.marketing.businessapi.catalog.repository.CatalogRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.UUID;

@Service
public class CatalogService {
    private final CatalogRepository repository;

    private final ProductImages images;

    public CatalogService(CatalogRepository repository, ProductImages images) {
        this.repository = repository;
        this.images = images;
    }

    public BrandPage listBrands(String keyword, String status, int page, int pageSize) {
        validatePage(page, pageSize);
        return repository.listBrands(clean(keyword), normalizeStatus(status), page, pageSize);
    }

    @Transactional
    public BrandSummary createBrand(BrandRequest request) {
        String id = newId("brd");
        repository.insertBrand(id, request, statusOrDefault(request.status()));
        return repository.findBrand(id);
    }

    @Transactional
    public BrandSummary updateBrand(String id, BrandRequest request) {
        String status = statusOrDefault(request.status());
        if (!repository.brandExists(id)) throw notFound("品牌不存在");
        if (!repository.updateBrand(id, request, status)) throw notFound("品牌不可编辑");
        return repository.findBrand(id);
    }

    public ManagedProductPage listProducts(String keyword, String brandId, String status, int page, int pageSize) {
        validatePage(page, pageSize);
        String normalizedBrandId = clean(brandId);
        if (normalizedBrandId != null && !repository.brandExists(normalizedBrandId)) throw notFound("品牌不存在");
        return repository.listProducts(clean(keyword), normalizedBrandId, normalizeStatus(status), page, pageSize);
    }

    @Transactional
    public ManagedProduct createProduct(ProductRequest request) {
        validateBrand(request.brandId());
        String id = newId("prd");
        if (request.removeImageAssetId() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "新建商品无需删除原图");
        images.lockNewImage(request.imageUrl());
        repository.insertProduct(id, request, statusOrDefault(request.status()), Boolean.TRUE.equals(request.demo()));
        images.linkUnassignedCover(id, request.imageUrl());
        return repository.findProduct(id);
    }

    @Transactional
    public ManagedProduct updateProduct(String id, ProductRequest request) {
        validateBrand(request.brandId());
        boolean demo = request.demo() != null && request.demo();
        if (!repository.productExists(id)) throw notFound("商品不存在");
        images.lockNewImage(request.imageUrl());
        if (request.removeImageAssetId() != null) images.checkOriginal(id, request.removeImageAssetId(), request.imageUrl());
        if (!repository.updateProduct(id, request, statusOrDefault(request.status()), demo)) throw notFound("商品不可编辑");
        if (request.removeImageAssetId() != null) images.removeUnused(request.removeImageAssetId());
        return repository.findProduct(id);
    }

    public java.util.List<ProductFact> listFacts(String productId) {
        requireProduct(productId);
        return repository.listFacts(productId);
    }

    @Transactional
    public ProductFact createFact(String productId, ProductFactRequest request) {
        requireProduct(productId);
        String sourceType = request.sourceType() == null ? "USER_CONFIRMED" : request.sourceType();
        boolean confirmed = "USER_CONFIRMED".equals(sourceType);
        long id = repository.insertFact(productId, request, sourceType, confirmed);
        return repository.findFact(id);
    }

    @Transactional
    public ProductFact confirmFact(long factId, ConfirmFactRequest request) {
        String sourceType = repository.factSourceType(factId);
        if (sourceType == null) throw notFound("商品事实不存在");
        if (!"USER_CONFIRMED".equals(sourceType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅用户录入的商品事实可以确认");
        }
        if (!repository.updateFactConfirmation(factId, request.confirmed())) throw notFound("商品事实不可编辑");
        return repository.findFact(factId);
    }

    private void validateBrand(String brandId) {
        if (brandId != null && !brandId.isBlank() && !repository.brandExists(brandId)) throw notFound("品牌不存在");
    }

    private void requireProduct(String productId) {
        if (!repository.productExists(productId)) throw notFound("商品不存在");
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
    }

    private String normalizeStatus(String status) {
        String value = status == null || status.isBlank() ? "ALL" : status.trim().toUpperCase(Locale.ROOT);
        if (!"ALL".equals(value) && !"ACTIVE".equals(value) && !"INACTIVE".equals(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "状态参数无效");
        }
        return value;
    }

    private String statusOrDefault(String status) {
        return status == null || status.isBlank() ? "ACTIVE" : status;
    }

    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private String newId(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "");
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
