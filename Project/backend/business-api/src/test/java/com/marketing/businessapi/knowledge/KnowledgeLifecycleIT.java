/*
 * 测试目标：验证知识资料从创建、编辑、审核到发布、修订、下线的完整生命周期（需环境变量 KNOWLEDGE_TEST_MYSQL）。
 * 覆盖点：版本归属与审核权限、驳回后修订保留原文；仅线上版本可被检索且修订期间保留旧发布版；演示资料仅对演示商品可见并支持分类别名匹配。
 */
package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.workspace.Workspace;

import java.util.Set;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.workflow.ProjectController;
import com.marketing.businessapi.knowledge.KnowledgeModels.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(KnowledgeLifecycleIT.Config.class)
@Transactional
@EnabledIfEnvironmentVariable(named="KNOWLEDGE_TEST_MYSQL", matches="true")
class KnowledgeLifecycleIT {
    @Configuration(proxyBeanMethods=false)
    @EnableTransactionManagement
    @Import({KnowledgeService.class, KnowledgeCatalog.class, KnowledgeRetrieval.class})
    static class Config {
        @Bean DataSource db() {
            return new DriverManagerDataSource(System.getenv("DB_URL"), System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
        }
        @Bean JdbcTemplate jdbc(DataSource db) { return new JdbcTemplate(db); }
        @Bean DataSourceTransactionManager tm(DataSource db) { return new DataSourceTransactionManager(db); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean KnowledgeAccess access() { return new KnowledgeAccess(); }
    }

    @Autowired KnowledgeService service;
    @Autowired KnowledgeRetrieval retrieval;
    @Autowired JdbcTemplate jdbc;
    private final String product = "qa_" + UUID.randomUUID();
    private final String channel = UUID.randomUUID().toString();
    private final Create request = new Create(UUID.randomUUID(), "fresh", new Draft("测试资料", channel, "原始指引"));
    private String id;

    private String login(String user) {
        var roles = switch(user) {
            case "super-user" -> Set.of("OWNER");
            case "reviewer" -> Set.of("REVIEWER");
            case "author" -> Set.of("CATALOG","REVIEWER","CREATOR");
            case "reader" -> Set.of("CATALOG","CREATOR");
            default -> Set.of("CATALOG");
        };
        Workspace.bind(Workspace.team("test","测试组织",user,null,roles,false));
        return user;
    }

    @org.junit.jupiter.api.AfterEach void clear() { Workspace.clear(); }

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO products(space_id,product_id,name,category,is_demo) VALUES('o:test',?,'集成测试商品','生鲜',0)", product);
        id = service.create(login("author"), request).article().id();
    }

    @Test
    void protectsRevisionOwnershipAndReviewAndLeavesRejectedTextIntact() {
        assertEquals(1, service.create(login("author"), request).versions().size());
        fails(401, () -> service.detail(null, id));
        fails(403, () -> service.edit(login("reader"), id, 1, new Edit(1, request.draft())));
        service.edit(login("author"), id, 1, new Edit(1, new Draft("修订标题", channel, "修订正文")));
        fails(409, () -> service.edit(login("author"), id, 1, new Edit(1, request.draft())));
        act("author", 1, 2, Action.SUBMIT);
        fails(403, () -> act("author", 1, 3, Action.APPROVE));
        fails(403, () -> act("reader", 1, 3, Action.APPROVE));
        fails(409, () -> act("publisher", 1, 3, Action.PUBLISH));
        fails(400, () -> act("reviewer", 1, 3, Action.REJECT));
        service.act(login("reviewer"), id, 1, new Decision(Action.REJECT, 3, "补充适用范围"));
        var next = service.revise(login("reader"), id, new NextVersion(1));
        assertEquals(2, next.article().latestVersion());
        assertEquals("reader", next.versions().getFirst().authorId());
        assertEquals("修订正文", next.versions().getFirst().body());
        assertEquals("补充适用范围", next.versions().getLast().reviewNote());
        assertEquals(Status.REJECTED, next.versions().getLast().status());
        assertTrue(excerpts().isEmpty());
        fails(409, () -> service.revise(login("author"), id, new NextVersion(1)));
        assertTrue(service.list(login("reader"), "fresh", Status.DRAFT, "修订标题", 1, 20).items().stream()
                .anyMatch(a -> a.id().equals(id)));
    }

    @Test
    void retrievesOnlyTheLiveVersionAndKeepsPriorReleaseWhileRevising() {
        assertTrue(excerpts().isEmpty());
        act("author", 1, 1, Action.SUBMIT);
        act("reviewer", 1, 2, Action.APPROVE);
        assertTrue(excerpts().isEmpty());
        fails(403, () -> act("reviewer", 1, 3, Action.PUBLISH));
        act("publisher", 1, 3, Action.PUBLISH);
        assertEquals(List.of(1), excerpts());
        assertTrue(retrieval.select(product, "电子数码", List.of(channel)).stream().noneMatch(k -> k.articleId().equals(id)));
        assertTrue(retrieval.select(product, "水果", List.of()).stream().noneMatch(k -> k.articleId().equals(id)));
        service.revise(login("author"), id, new NextVersion(1));
        service.edit(login("author"), id, 2, new Edit(1, new Draft("新标题", channel, "新版本指引")));
        act("author", 2, 2, Action.SUBMIT);
        act("reviewer", 2, 3, Action.APPROVE);
        assertEquals(List.of(1), excerpts());
        var published = act("publisher", 2, 4, Action.PUBLISH);
        assertEquals(2, published.article().publishedVersion());
        var old = published.versions().getLast();
        assertEquals("原始指引", old.body());
        assertEquals(Status.RETIRED, old.status());
        assertEquals("reviewer", old.reviewer());
        assertEquals("publisher", old.retiredBy());
        assertEquals(List.of(2), excerpts());
        service.revise(login("author"), id, new NextVersion(2));
        var retired = act("publisher", 2, 5, Action.RETIRE);
        assertNull(retired.article().publishedVersion());
        assertEquals(Status.DRAFT, retired.article().status());
        assertTrue(excerpts().isEmpty());
    }

    @Test
    void limitsDemoGuidanceToDemoProductsAndMatchesNestedCategoryAliases() {
        jdbc.update("UPDATE knowledge_articles SET is_demo=1 WHERE article_id=?", id);
        act("author", 1, 1, Action.SUBMIT);
        act("reviewer", 1, 2, Action.APPROVE);
        act("publisher", 1, 3, Action.PUBLISH);
        assertTrue(excerpts().isEmpty());
        jdbc.update("UPDATE products SET is_demo=1 WHERE product_id=?", product);
        assertEquals(List.of(1), excerpts());
        assertEquals("digital", retrieval.category("生鲜 ＞ ＤＩＧＩＴＡＬ"));
        assertEquals("general", retrieval.category("数码配饰周边"));
    }

    @Test
    void customCategoryCanBeListedFilteredAndRetrievedAfterPublication() {
        id = service.create(login("author"), new Create(UUID.randomUUID(), "服装", request.draft())).article().id();
        var page = service.list(login("reader"), "服装", null, null, 1, 100);
        assertTrue(page.categories().contains("服装"));
        assertTrue(page.items().stream().anyMatch(article -> article.id().equals(id)));
        act("author", 1, 1, Action.SUBMIT);
        act("reviewer", 1, 2, Action.APPROVE);
        act("publisher", 1, 3, Action.PUBLISH);
        assertTrue(retrieval.select(product, "服装", List.of(channel)).stream().anyMatch(k -> k.articleId().equals(id)));
    }

    @Test
    void neitherAuthorNorAdministratorSubmittingOnTheirBehalfCanApprove() {
        act("super-user",1,1,Action.SUBMIT);
        fails(403,() -> act("author",1,2,Action.APPROVE));
        fails(403,() -> act("super-user",1,2,Action.APPROVE));
        assertEquals(Status.APPROVED,act("reviewer",1,2,Action.APPROVE).article().status());
    }

    @Test
    void administratorEditingAnotherDraftCannotReviewTheirOwnChanges() {
        service.edit(login("super-user"),id,1,new Edit(1,new Draft("管理员修订",channel,"修订说明")));
        act("author",1,2,Action.SUBMIT);
        fails(403,() -> act("super-user",1,3,Action.APPROVE));
        assertEquals(Status.APPROVED,act("reviewer",1,3,Action.APPROVE).article().status());
    }

    @Test
    void administratorCanEditOthersButCannotApproveOwnDraft() {
        service.edit(login("super-user"), id, 1, new Edit(1, request.draft()));
        id = service.create(login("super-user"), new Create(UUID.randomUUID(), "服装", request.draft())).article().id();
        act("super-user", 1, 1, Action.SUBMIT);
        fails(403, () -> act("super-user", 1, 2, Action.APPROVE));
        act("reviewer", 1, 2, Action.APPROVE);
        assertEquals(1, act("super-user", 1, 3, Action.PUBLISH).article().publishedVersion());
        act("super-user", 1, 4, Action.RETIRE);
    }

    @Test
    void administratorCanManageAnotherOwnersProject() {
        var projects = new ProjectController(jdbc, new ObjectMapper());
        var project = projects.create(login("author"), new ProjectController.Name("权限测试"));
        assertFalse(projects.list(login("reader")).stream().anyMatch(item -> item.id().equals(project.id())));
        fails(404, () -> projects.get(login("reader"), project.id()));
        assertTrue(projects.list(login("super-user")).stream().anyMatch(item -> item.id().equals(project.id())));
        projects.update(login("super-user"), project.id(), new ProjectController.Edit(0, project.board()));
        assertEquals(1, projects.get(login("author"), project.id()).revision());
        projects.delete(login("super-user"), project.id());
        fails(404, () -> projects.get(login("author"), project.id()));
    }

    private List<Integer> excerpts() {
        return retrieval.select(product, "食品／水果", List.of(channel)).stream()
                .filter(k -> k.articleId().equals(id)).map(k -> k.version()).toList();
    }

    private Detail act(String actor, int version, int revision, Action action) {
        return service.act(login(actor), id, version, new Decision(action, revision, null));
    }

    private static void fails(int status, Runnable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action::run).getStatusCode().value());
    }
}
