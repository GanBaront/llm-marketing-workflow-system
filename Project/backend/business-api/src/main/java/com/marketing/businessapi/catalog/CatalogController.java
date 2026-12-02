/*
 * 文件职责：商品目录模块的 REST 控制器，提供品牌、商品管理与商品事实的增删改查接口。
 * 主要内容：品牌（/api/v1/brands）、商品（/api/v1/management/products）的分页/创建/更新，以及商品事实（/api/v1/products/{id}/facts）的查询、添加与确认接口，均委托 CatalogService。
 */
package com.marketing.businessapi.catalog;

import com.marketing.businessapi.catalog.CatalogModels.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {
    private final CatalogService service;

    public CatalogController(CatalogService service) { this.service = service; }

    @GetMapping("/brands")
    public BrandPage brands(@RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "100") int pageSize) {
        return service.listBrands(keyword, status, page, pageSize);
    }

    @PostMapping("/brands")
    @ResponseStatus(HttpStatus.CREATED)
    public BrandSummary createBrand(@Valid @RequestBody BrandRequest request) {
        return service.createBrand(request);
    }

    @PutMapping("/brands/{brandId}")
    public BrandSummary updateBrand(@PathVariable String brandId, @Valid @RequestBody BrandRequest request) {
        return service.updateBrand(brandId, request);
    }

    @GetMapping("/management/products")
    public ManagedProductPage products(@RequestParam(required = false) String keyword,
            @RequestParam(required = false) String brandId,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.listProducts(keyword, brandId, status, page, pageSize);
    }

    @PostMapping("/management/products")
    @ResponseStatus(HttpStatus.CREATED)
    public ManagedProduct createProduct(@Valid @RequestBody ProductRequest request) {
        return service.createProduct(request);
    }

    @PutMapping("/management/products/{productId}")
    public ManagedProduct updateProduct(@PathVariable String productId, @Valid @RequestBody ProductRequest request) {
        return service.updateProduct(productId, request);
    }

    @GetMapping("/products/{productId}/facts")
    public List<ProductFact> facts(@PathVariable String productId) {
        return service.listFacts(productId);
    }

    @PostMapping("/products/{productId}/facts")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductFact addFact(@PathVariable String productId, @Valid @RequestBody ProductFactRequest request) {
        return service.createFact(productId, request);
    }

    @PatchMapping("/product-facts/{factId}/confirmation")
    public ProductFact confirmFact(@PathVariable long factId, @RequestBody ConfirmFactRequest request) {
        return service.confirmFact(factId, request);
    }
}
