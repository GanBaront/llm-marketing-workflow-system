/*
 * 文件职责：商品目录的数据访问层（Repository），操作 brands、products、product_facts 表。
 * 主要内容：提供品牌/商品的分页查询与增改、存在性检查，以及商品事实的查询、插入与确认状态更新，均基于 JdbcTemplate 动态拼接筛选条件。
 */
package com.marketing.businessapi.catalog.repository;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.catalog.CatalogModels.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class CatalogRepository {
    private final JdbcTemplate jdbc;

    public CatalogRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public BrandPage listBrands(String keyword, String status, int page, int pageSize) {
        String filter = " WHERE space_id=? AND (? IS NULL OR space_department=?) AND (? IS NULL OR name LIKE CONCAT('%', ?, '%'))"
                + " AND (? = 'ALL' OR status = ?)";
        List<BrandSummary> items = jdbc.query("""
                SELECT brand_id, name, description, positioning, tone, visual_guidelines, status, updated_at
                FROM brands
                """ + filter + " ORDER BY updated_at DESC, brand_id LIMIT ? OFFSET ?",
                (rs, row) -> new BrandSummary(rs.getString("brand_id"), rs.getString("name"),
                        rs.getString("description"), rs.getString("positioning"), rs.getString("tone"),
                        rs.getString("visual_guidelines"), rs.getString("status"),
                        rs.getTimestamp("updated_at").toLocalDateTime()),
                Workspace.key(), Workspace.limit(), Workspace.limit(), keyword, keyword, status, status, pageSize, (long) (page - 1) * pageSize);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM brands" + filter, Long.class,
                Workspace.key(), Workspace.limit(), Workspace.limit(), keyword, keyword, status, status);
        return new BrandPage(items, page, pageSize, total == null ? 0 : total);
    }

    public BrandSummary findBrand(String id) {
        List<BrandSummary> rows = jdbc.query("""
                SELECT brand_id, name, description, positioning, tone, visual_guidelines, status, updated_at
                FROM brands WHERE brand_id = ? AND space_id=? AND (? IS NULL OR space_department=?)
                """, (rs, row) -> new BrandSummary(rs.getString("brand_id"), rs.getString("name"),
                rs.getString("description"), rs.getString("positioning"), rs.getString("tone"),
                rs.getString("visual_guidelines"), rs.getString("status"),
                rs.getTimestamp("updated_at").toLocalDateTime()), id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void insertBrand(String id, BrandRequest request, String status) {
        jdbc.update("""
                INSERT INTO brands (space_id, space_department, brand_id, name, description, positioning, tone, visual_guidelines, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Workspace.key(), Workspace.department(), id, request.name().trim(), request.description(), request.positioning(),
                request.tone(), request.visualGuidelines(), status);
    }

    public boolean updateBrand(String id, BrandRequest request, String status) {
        return jdbc.update("""
                UPDATE brands SET name = ?, description = ?, positioning = ?, tone = ?,
                    visual_guidelines = ?, status = ? WHERE brand_id = ? AND space_id=? AND (? IS NULL OR space_department=?)
                """, request.name().trim(), request.description(), request.positioning(),
                request.tone(), request.visualGuidelines(), status, id, Workspace.key(), Workspace.limit(), Workspace.limit()) > 0;
    }

    public boolean brandExists(String id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM brands WHERE brand_id = ? AND space_id=? AND (? IS NULL OR space_department=?)", Integer.class, id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public ManagedProductPage listProducts(String keyword, String brandId, String status, int page, int pageSize) {
        String filter = " WHERE p.space_id=? AND (? IS NULL OR p.space_department=?) AND (? IS NULL OR p.name LIKE CONCAT('%', ?, '%'))"
                + " AND (? IS NULL OR p.brand_id = ?) AND (? = 'ALL' OR p.status = ?)";
        List<ManagedProduct> items = jdbc.query("""
                SELECT p.product_id, p.name, p.brand_id, COALESCE(b.name, '') AS brand_name,
                    p.category, p.image_url, p.status, p.is_demo, p.updated_at,
                    (SELECT COUNT(*) FROM product_facts f WHERE f.product_id = p.product_id
                        AND f.source_type = 'USER_CONFIRMED' AND f.is_confirmed = 1) AS confirmed_fact_count
                FROM products p LEFT JOIN brands b ON b.brand_id = p.brand_id
                """ + filter + " ORDER BY p.updated_at DESC, p.product_id LIMIT ? OFFSET ?",
                (rs, row) -> new ManagedProduct(rs.getString("product_id"), rs.getString("name"),
                        rs.getString("brand_id"), rs.getString("brand_name"), rs.getString("category"),
                        rs.getString("image_url"), rs.getString("status"), rs.getBoolean("is_demo"),
                        rs.getLong("confirmed_fact_count"), rs.getTimestamp("updated_at").toLocalDateTime()),
                Workspace.key(), Workspace.limit(), Workspace.limit(), keyword, keyword, brandId, brandId, status, status, pageSize, (long) (page - 1) * pageSize);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM products p" + filter, Long.class,
                Workspace.key(), Workspace.limit(), Workspace.limit(), keyword, keyword, brandId, brandId, status, status);
        return new ManagedProductPage(items, page, pageSize, total == null ? 0 : total);
    }

    public ManagedProduct findProduct(String id) {
        List<ManagedProduct> rows = jdbc.query("""
                SELECT p.product_id, p.name, p.brand_id, COALESCE(b.name, '') AS brand_name,
                    p.category, p.image_url, p.status, p.is_demo, p.updated_at,
                    (SELECT COUNT(*) FROM product_facts f WHERE f.product_id = p.product_id
                        AND f.source_type = 'USER_CONFIRMED' AND f.is_confirmed = 1) AS confirmed_fact_count
                FROM products p LEFT JOIN brands b ON b.brand_id = p.brand_id
                WHERE p.product_id = ? AND p.space_id=? AND (? IS NULL OR p.space_department=?)
                """, (rs, row) -> new ManagedProduct(rs.getString("product_id"), rs.getString("name"),
                rs.getString("brand_id"), rs.getString("brand_name"), rs.getString("category"),
                rs.getString("image_url"), rs.getString("status"), rs.getBoolean("is_demo"),
                rs.getLong("confirmed_fact_count"), rs.getTimestamp("updated_at").toLocalDateTime()), id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void insertProduct(String id, ProductRequest request, String status, boolean demo) {
        jdbc.update("""
                INSERT INTO products (space_id, space_department, product_id, brand_id, name, category, image_url, status, is_demo)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Workspace.key(), Workspace.department(), id, request.brandId(), request.name().trim(), request.category(), request.imageUrl(), status, demo);
    }

    public boolean updateProduct(String id, ProductRequest request, String status, boolean demo) {
        return jdbc.update("""
                UPDATE products SET brand_id = ?, name = ?, category = ?, image_url = ?, status = ?, is_demo = ?
                WHERE product_id = ? AND space_id=? AND (? IS NULL OR space_department=?)
                """, request.brandId(), request.name().trim(), request.category(), request.imageUrl(),
                status, demo, id, Workspace.key(), Workspace.limit(), Workspace.limit()) > 0;
    }

    public boolean productExists(String id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE product_id = ? AND space_id=? AND (? IS NULL OR space_department=?)", Integer.class, id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public List<ProductFact> listFacts(String productId) {
        return jdbc.query("""
                SELECT fact_id, product_id, fact_name, fact_value, source_type, is_confirmed, source_note, updated_at
                FROM product_facts WHERE product_id = ? AND product_id IN (SELECT product_id FROM products WHERE space_id=? AND (? IS NULL OR space_department=?)) ORDER BY updated_at DESC, fact_id DESC
                """, (rs, row) -> new ProductFact(rs.getLong("fact_id"), rs.getString("product_id"),
                rs.getString("fact_name"), rs.getString("fact_value"), rs.getString("source_type"),
                rs.getBoolean("is_confirmed"), rs.getString("source_note"),
                rs.getTimestamp("updated_at").toLocalDateTime()), productId, Workspace.key(), Workspace.limit(), Workspace.limit());
    }

    public long insertFact(String productId, ProductFactRequest request, String sourceType, boolean confirmed) {
        int inserted = jdbc.update("""
                INSERT INTO product_facts (product_id, fact_name, fact_value, source_type, is_confirmed, source_note)
                SELECT product_id, ?, ?, ?, ?, ? FROM products WHERE product_id=? AND space_id=? AND (? IS NULL OR space_department=?)
                """, request.name().trim(), request.value().trim(), sourceType, confirmed, request.sourceNote(),
                productId, Workspace.key(), Workspace.limit(), Workspace.limit());
        Workspace.require(inserted == 1);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return id == null ? 0 : id;
    }

    public String factSourceType(long factId) {
        List<String> values = jdbc.query("SELECT source_type FROM product_facts WHERE fact_id = ? AND product_id IN (SELECT product_id FROM products WHERE space_id=? AND (? IS NULL OR space_department=?))",
                (rs, row) -> rs.getString(1), factId, Workspace.key(), Workspace.limit(), Workspace.limit());
        return values.isEmpty() ? null : values.get(0);
    }

    public boolean updateFactConfirmation(long factId, boolean confirmed) {
        return jdbc.update("""
                UPDATE product_facts SET is_confirmed = ?
                WHERE fact_id = ? AND product_id IN (SELECT product_id FROM products WHERE space_id=? AND (? IS NULL OR space_department=?)) AND source_type = 'USER_CONFIRMED'
                """, confirmed, factId, Workspace.key(), Workspace.limit(), Workspace.limit()) > 0;
    }

    public ProductFact findFact(long factId) {
        List<ProductFact> rows = jdbc.query("""
                SELECT fact_id, product_id, fact_name, fact_value, source_type, is_confirmed, source_note, updated_at
                FROM product_facts WHERE fact_id = ? AND product_id IN (SELECT product_id FROM products WHERE space_id=? AND (? IS NULL OR space_department=?))
                """, (rs, row) -> new ProductFact(rs.getLong("fact_id"), rs.getString("product_id"),
                rs.getString("fact_name"), rs.getString("fact_value"), rs.getString("source_type"),
                rs.getBoolean("is_confirmed"), rs.getString("source_note"),
                rs.getTimestamp("updated_at").toLocalDateTime()), factId, Workspace.key(), Workspace.limit(), Workspace.limit());
        return rows.isEmpty() ? null : rows.get(0);
    }
}
