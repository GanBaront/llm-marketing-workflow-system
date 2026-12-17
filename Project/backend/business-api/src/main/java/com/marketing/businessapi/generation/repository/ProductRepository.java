/*
 * 文件职责：生成模块的商品数据访问层（Repository），读取启用中的商品及其生成上下文。
 * 主要内容：提供活跃商品分页查询与存在性检查，findGenerationContext() 联查品牌信息与已确认商品事实（最多 100 条）组装 AI 生成所需的 GenerationProductContext。
 */
package com.marketing.businessapi.generation.repository;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.generation.GenerationModels.ProductPage;
import com.marketing.businessapi.generation.GenerationModels.ProductSummary;
import com.marketing.businessapi.generation.GenerationModels.ConfirmedFact;
import com.marketing.businessapi.generation.GenerationModels.GenerationProductContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class ProductRepository {
    private final JdbcTemplate jdbc;

    public ProductRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ProductPage listActive(int page, int pageSize) {
        long offset = (long) (page - 1) * pageSize;
        List<ProductSummary> items = jdbc.query("""
                SELECT p.product_id, p.name, COALESCE(b.name, '') AS brand_name, p.image_url, p.is_demo
                FROM products p
                LEFT JOIN brands b ON b.brand_id = p.brand_id
                WHERE p.space_id=? AND (? IS NULL OR p.space_department=?) AND p.status = 'ACTIVE'
                ORDER BY p.created_at DESC, p.product_id
                LIMIT ? OFFSET ?
                """,
                (rs, rowNum) -> new ProductSummary(
                        rs.getString("product_id"),
                        rs.getString("name"),
                        rs.getString("brand_name"),
                        rs.getString("image_url"),
                        rs.getBoolean("is_demo") ? "DEMO" : null),
                Workspace.key(), Workspace.limit(), Workspace.limit(), pageSize,
                offset);
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE space_id=? AND (? IS NULL OR space_department=?) AND status = 'ACTIVE'", Long.class, Workspace.key(), Workspace.limit(), Workspace.limit());
        return new ProductPage(items, page, pageSize, total == null ? 0 : total);
    }

    public boolean existsActive(String productId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE product_id = ? AND space_id=? AND (? IS NULL OR space_department=?) AND status = 'ACTIVE'",
                Integer.class,
                productId, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public GenerationProductContext findGenerationContext(String productId) {
        List<GenerationProductContext> products = jdbc.query("""
                SELECT p.product_id, p.name, p.category, COALESCE(b.name, '') AS brand_name,
                       b.positioning AS brand_positioning, b.tone AS brand_tone
                FROM products p
                LEFT JOIN brands b ON b.brand_id = p.brand_id
                WHERE p.product_id = ? AND p.space_id=? AND (? IS NULL OR p.space_department=?) AND p.status = 'ACTIVE'
                """,
                (rs, rowNum) -> new GenerationProductContext(
                        rs.getString("product_id"), rs.getString("name"), rs.getString("category"),
                        rs.getString("brand_name"), rs.getString("brand_positioning"),
                        rs.getString("brand_tone"), List.of()),
                productId, Workspace.key(), Workspace.limit(), Workspace.limit());
        if (products.isEmpty()) return null;
        GenerationProductContext product = products.get(0);
        List<ConfirmedFact> facts = jdbc.query("""
                SELECT CAST(fact_id AS CHAR) AS fact_id, fact_name, fact_value
                FROM product_facts
                WHERE product_id = ? AND product_id IN (SELECT product_id FROM products WHERE space_id=? AND (? IS NULL OR space_department=?)) AND source_type = 'USER_CONFIRMED' AND is_confirmed = 1
                ORDER BY fact_id
                LIMIT 100
                """,
                (rs, rowNum) -> new ConfirmedFact(
                        rs.getString("fact_id"), rs.getString("fact_name"), rs.getString("fact_value")),
                productId, Workspace.key(), Workspace.limit(), Workspace.limit());
        return new GenerationProductContext(product.id(), product.name(), product.category(),
                product.brandName(), product.brandPositioning(), product.brandTone(), facts);
    }
}
