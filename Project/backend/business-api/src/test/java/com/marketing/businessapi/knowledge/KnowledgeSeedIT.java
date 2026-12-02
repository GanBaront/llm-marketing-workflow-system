/*
 * 测试目标：验证知识库演示种子 SQL 脚本的导入幂等性（需环境变量 KNOWLEDGE_TEST_MYSQL）。
 * 覆盖点：重复导入后每条资料正文均为完整段落；已下线的演示资料不会被重新激活。
 */
package com.marketing.businessapi.knowledge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(KnowledgeLifecycleIT.Config.class)
@EnabledIfEnvironmentVariable(named="KNOWLEDGE_TEST_MYSQL", matches="true")
class KnowledgeSeedIT {
    @Autowired JdbcTemplate jdbc;

    @Test
    void importsFullParagraphsTwiceWithoutReactivatingARetiredDemo() throws Exception {
        String sql = Files.readString(Path.of("../../database/seeds/demo_category_knowledge.sql"))
                .replace("USE `marketing_content_platform`;", "")
                .replace("knowledge_articles", "qa_seed_articles")
                .replace("knowledge_versions", "qa_seed_versions");
        var script = new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        jdbc.execute((ConnectionCallback<Void>) db -> {
            try (var cmd = db.createStatement()) {
                cmd.execute("CREATE TEMPORARY TABLE qa_seed_articles LIKE knowledge_articles");
                cmd.execute("CREATE TEMPORARY TABLE qa_seed_versions LIKE knowledge_versions");
                ScriptUtils.executeSqlScript(db, script);
                cmd.executeUpdate("UPDATE qa_seed_articles SET published_version=NULL WHERE category='fresh'");
                cmd.executeUpdate("UPDATE qa_seed_versions SET status='RETIRED' WHERE article_id='kb_demo_fresh_social'");
                ScriptUtils.executeSqlScript(db, script);
                try (var rows = cmd.executeQuery("""
                        SELECT a.category,a.is_demo,a.published_version,v.body FROM qa_seed_articles a
                        JOIN qa_seed_versions v ON a.article_id=v.article_id ORDER BY a.category
                        """)) {
                    int count = 0;
                    while (rows.next()) {
                        count++;
                        var paragraphs = rows.getString("body").lines().toList();
                        assertEquals(2, paragraphs.size(), rows.getString("category"));
                        assertTrue(paragraphs.stream().allMatch(s -> s.endsWith("。")));
                        assertTrue(rows.getBoolean("is_demo"));
                        if ("fresh".equals(rows.getString("category"))) assertNull(rows.getObject("published_version"));
                    }
                    assertEquals(2, count);
                }
            }
            return null;
        });
    }
}
