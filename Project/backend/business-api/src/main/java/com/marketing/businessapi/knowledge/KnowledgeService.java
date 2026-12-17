/*
 * 文件职责：知识库的业务服务层，实现资料的多版本编辑与草稿-审核-发布-停用全流程流转。
 * 主要内容：基于行锁（FOR UPDATE）与乐观修订号控制并发，按 Viewer 角色校验作者/审核人/发布人权限，直接通过 JdbcTemplate 操作 knowledge_articles、knowledge_versions 表。
 */
package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.knowledge.KnowledgeModels.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.EnumSet;
import java.util.Objects;

@Service
@Transactional
public class KnowledgeService {
    private final JdbcTemplate jdbc;
    private final KnowledgeCatalog catalog;
    private final KnowledgeAccess access;

    public KnowledgeService(JdbcTemplate jdbc, KnowledgeCatalog catalog, KnowledgeAccess access) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.access = access;
    }

    @Transactional(readOnly=true)
    public Page list(String user, String category, Status status, String keyword, int page, int pageSize) {
        return catalog.list(access.viewer(user), category, status, keyword, page, pageSize);
    }

    @Transactional(readOnly=true)
    public Detail detail(String user, String id) { return catalog.detail(id, access.viewer(user)); }

    public Detail create(String user, Create request) {
        Viewer actor = access.viewer(user);
        String id = "kb_" + request.requestId();
        jdbc.update("""
                INSERT INTO knowledge_articles(space_id,space_department,article_id,category,created_by) VALUES(?,?,?,?,?)
                ON DUPLICATE KEY UPDATE article_id=knowledge_articles.article_id
                """, Workspace.key(),Workspace.department(),id, request.category().strip(), user);
        var head = catalog.lock(id);
        require(head.creator().equals(user) && head.category().equals(request.category().strip()), "创建请求标识已被使用");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_versions WHERE article_id=?", Integer.class, id) == 0) {
            Draft draft = request.draft();
            jdbc.update("""
                    INSERT INTO knowledge_versions(article_id,version_no,title,channel,body,author_id)
                    VALUES(?,1,?,?,?,?)
                    """, id, draft.title().strip(), clean(draft.channel()), draft.body().strip(), user);
        }
        return catalog.detail(id, actor);
    }

    public Detail edit(String user, String id, int version, Edit request) {
        Viewer actor = access.viewer(user);
        catalog.lock(id);
        var current = state(id, version, request.revision());
        author(actor, current);
        require(current.status() == Status.DRAFT, "仅草稿可修改");
        Draft draft = request.draft();
        jdbc.update("""
                UPDATE knowledge_versions SET title=?,channel=?,body=?,revision=revision+1
                WHERE article_id=? AND version_no=?
                """, draft.title().strip(), clean(draft.channel()), draft.body().strip(), id, version);
        recordContributor(user,id,version,false);
        touch(id);
        return catalog.detail(id, actor);
    }

    private void recordContributor(String user, String id, int version, boolean submitted) {
        jdbc.update("""
                INSERT INTO knowledge_contributors(article_id,version_no,user_id,submitted) VALUES(?,?,?,?)
                ON DUPLICATE KEY UPDATE submitted=VALUES(submitted)
                """,id,version,user,submitted);
    }

    public Detail revise(String user, String id, NextVersion request) {
        Viewer actor = access.viewer(user);
        var head = catalog.lock(id);
        require(head.latest() == request.expectedVersion(), "版本已更新，请刷新");
        var latest = state(id, head.latest(), null);
        require(EnumSet.of(Status.PUBLISHED, Status.RETIRED, Status.REJECTED).contains(latest.status()),
                "请先处理当前修订");
        int next = head.latest() + 1;
        jdbc.update("""
                INSERT INTO knowledge_versions(article_id,version_no,title,channel,body,author_id)
                SELECT article_id,?,title,channel,body,? FROM knowledge_versions WHERE article_id=? AND version_no=?
                """, next, user, id, head.latest());
        jdbc.update("UPDATE knowledge_articles SET latest_version=? WHERE article_id=?", next, id);
        return catalog.detail(id, actor);
    }

    public Detail act(String user, String id, int version, Decision decision) {
        Viewer actor = access.viewer(user);
        var head = catalog.lock(id);
        var current = state(id, version, decision.revision());
        switch (decision.action()) {
            case SUBMIT -> {
                Workspace.require(Workspace.can("knowledge.write") && !Workspace.personal());
                author(actor, current);
                require(current.status() == Status.DRAFT, "仅草稿可提交");
                recordContributor(user,id,version,true);
                jdbc.update("""
                        UPDATE knowledge_versions SET status='PENDING',submitted_at=NOW(3),revision=revision+1
                        WHERE article_id=? AND version_no=?
                        """, id, version);
            }
            case APPROVE, REJECT -> {
                permit(actor.canReview() && !user.equals(current.author()) && !current.contributed(),
                        "请由未参与该版本编写和提交的审核员处理");
                require(current.status() == Status.PENDING, "此版本未处于待审核状态");
                String note = clean(decision.comment());
                boolean reject = decision.action() == Action.REJECT;
                if (reject && note == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写退回原因");
                jdbc.update("""
                        UPDATE knowledge_versions SET status=?,reviewer_id=?,review_note=?,reviewed_at=NOW(3),
                        revision=revision+1 WHERE article_id=? AND version_no=?
                        """, reject ? "REJECTED" : "APPROVED", user, note, id, version);
            }
            case PUBLISH -> {
                permit(actor.canPublish(), "需要指定发布人发布资料");
                boolean direct = Workspace.personal() && EnumSet.of(Status.DRAFT,Status.PENDING,Status.REJECTED).contains(current.status());
                require(head.latest() == version && (direct || current.status() == Status.APPROVED), "当前修订尚不可发布");
                if (head.published() != null) retire(id, head.published(), user);
                jdbc.update("""
                        UPDATE knowledge_versions SET status='PUBLISHED',publisher_id=?,published_at=NOW(3),
                        revision=revision+1 WHERE article_id=? AND version_no=?
                        """, user, id, version);
                jdbc.update("UPDATE knowledge_articles SET published_version=? WHERE article_id=?", version, id);
            }
            case RETIRE -> {
                permit(actor.canPublish(), "需要指定发布人停用资料");
                require(Objects.equals(head.published(), version) && current.status() == Status.PUBLISHED, "仅线上版本可停用");
                retire(id, version, user);
                jdbc.update("UPDATE knowledge_articles SET published_version=NULL WHERE article_id=?", id);
            }
        }
        touch(id);
        return catalog.detail(id, actor);
    }

    private void retire(String id, int version, String user) {
        jdbc.update("""
                UPDATE knowledge_versions SET status='RETIRED',retired_by=?,retired_at=NOW(3),revision=revision+1
                WHERE article_id=? AND version_no=?
                """, user, id, version);
    }

    private record State(Status status, String author, int revision,boolean contributed) {}

    private State state(String id, int version, Integer revision) {
        var rows = jdbc.query("""
                SELECT status,author_id,revision,EXISTS(
                    SELECT 1 FROM knowledge_contributors k WHERE k.article_id=v.article_id
                    AND k.version_no=v.version_no AND k.user_id=?)
                FROM knowledge_versions v WHERE article_id=? AND version_no=?
                """,
                (r, n) -> new State(Status.valueOf(r.getString(1)), r.getString(2), r.getInt(3),r.getBoolean(4)), Workspace.user(),id, version);
        if (rows.isEmpty()) throw KnowledgeCatalog.missing();
        State result = rows.getFirst();
        require(revision == null || revision == result.revision(), "资料已被更新，请刷新后重试");
        return result;
    }

    private void touch(String id) {
        jdbc.update("UPDATE knowledge_articles SET updated_at=NOW(3) WHERE article_id=?", id);
    }

    private void author(Viewer actor, State current) {
        permit(Workspace.manager() || Workspace.personal() || actor.userId().equals(current.author()), "仅本稿作者可编辑或提交");
    }

    private static String clean(String s) { return s == null || s.isBlank() ? null : s.strip(); }
    private static void require(boolean ok, String reason) {
        if (!ok) throw new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }
    private static void permit(boolean ok, String reason) {
        if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN, reason);
    }
}
