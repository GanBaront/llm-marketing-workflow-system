package com.marketing.businessapi.generation.repository;

import com.marketing.businessapi.generation.GenerationModels.ProductPage;
import com.marketing.businessapi.generation.GenerationModels.ProductSummary;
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
                WHERE p.status = 'ACTIVE'
                ORDER BY p.created_at DESC, p.product_id
                LIMIT ? OFFSET ?
                """,
                (rs, rowNum) -> new ProductSummary(
                        rs.getString("product_id"),
                        rs.getString("name"),
                        rs.getString("brand_name"),
                        rs.getString("image_url"),
                        rs.getBoolean("is_demo") ? "DEMO" : null),
                pageSize,
                offset);
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE status = 'ACTIVE'", Long.class);
        return new ProductPage(items, page, pageSize, total == null ? 0 : total);
    }

    public boolean existsActive(String productId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE product_id = ? AND status = 'ACTIVE'",
                Integer.class,
                productId);
        return count != null && count > 0;
    }
}
