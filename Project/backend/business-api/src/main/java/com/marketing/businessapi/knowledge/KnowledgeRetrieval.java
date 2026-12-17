/*
 * 文件职责：知识库的发布内容检索组件，为 AI 内容生成挑选已发布资料。
 * 主要内容：加载 category_aliases.json 别名映射将商品类目归一到知识库分类，select() 按分类与投放渠道筛选已发布版本（最多 6 条）返回 PublishedKnowledge 列表。
 */
package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.workspace.Workspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.GenerationModels.PublishedKnowledge;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import java.io.IOException;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Repository
public class KnowledgeRetrieval {
    private final NamedParameterJdbcTemplate jdbc;
    private final Map<String, String> categories = new HashMap<>();

    public KnowledgeRetrieval(JdbcTemplate jdbc, ObjectMapper mapper) throws IOException {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        try (var input = new ClassPathResource("category_aliases.json").getInputStream()) {
            Map<String, List<String>> aliases = mapper.readValue(input, new TypeReference<>() {});
            aliases.forEach((category, names) -> names.forEach(name -> categories.put(name, category)));
        }
    }

    String category(String label) {
        var parts = Normalizer.normalize(label == null ? "" : label, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).split("[/>·、|]");
        for (int i = parts.length - 1; i >= 0; i--) {
            var key = categories.get(parts[i].strip());
            if (key != null) return key;
        }
        return "general";
    }

    public List<PublishedKnowledge> select(String productId, String label, List<String> channels) {
        String exact = label == null ? "" : label.strip();
        var documents = selectCategory(productId, exact, channels);
        String fallback = category(label);
        return documents.isEmpty() && !fallback.equals(exact) ? selectCategory(productId, fallback, channels) : documents;
    }

    private List<PublishedKnowledge> selectCategory(String productId, String category, List<String> channels) {
        return jdbc.query("""
                SELECT a.article_id,a.category,v.version_no,v.title,v.channel,v.body
                FROM knowledge_articles a JOIN knowledge_versions v
                  ON v.article_id=a.article_id AND v.version_no=a.published_version
                JOIN products p ON p.product_id=:productId
                WHERE a.space_id=:space AND p.space_id=:space AND a.category=:category AND v.status='PUBLISHED' AND (a.is_demo=0 OR p.is_demo=1)
                  AND (v.channel IS NULL OR BINARY v.channel IN (:channels))
                ORDER BY (v.channel IS NULL),v.published_at DESC,a.article_id LIMIT 6
                """, Map.of("space",Workspace.key(),"category", category, "productId", productId,
                        "channels", channels.isEmpty() ? List.of("") : channels),
                (r, n) -> new PublishedKnowledge(r.getString("article_id"), r.getString("category"),
                        r.getInt("version_no"), r.getString("title"), r.getString("channel"), r.getString("body")));
    }
}
