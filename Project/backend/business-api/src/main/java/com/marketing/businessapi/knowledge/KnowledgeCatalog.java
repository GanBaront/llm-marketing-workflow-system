/*
 * 文件职责：知识库的数据查询层（Repository），负责资料列表与详情的读取。
 * 主要内容：按分类/状态/关键词分页查询最新版本摘要，联查 users 表补充作者/审核人/发布人名称，并提供带 FOR UPDATE 行锁的文章头信息查询 lock()。
 */
package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.knowledge.KnowledgeModels.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Repository
public class KnowledgeCatalog {
    private static final String HEAD = """
            FROM knowledge_articles a JOIN knowledge_versions v
            ON v.article_id=a.article_id AND v.version_no=a.latest_version
            """;
    private static final String SUMMARY = "SELECT a.*,v.title,v.status ";
    private final JdbcTemplate jdbc;

    public KnowledgeCatalog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Page list(Viewer viewer, String category, Status status, String keyword, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
        StringBuilder filter = new StringBuilder(HEAD + " WHERE a.space_id=? AND (? IS NULL OR a.space_department=?)");
        List<Object> args = new ArrayList<>();
        args.add(Workspace.key()); args.add(Workspace.limit()); args.add(Workspace.limit());
        if (category != null) { filter.append(" AND a.category=?"); args.add(category); }
        if (status != null) { filter.append(" AND v.status=?"); args.add(status.name()); }
        if (keyword != null && !keyword.isBlank()) {
            filter.append(" AND LOCATE(?,v.title)>0");
            args.add(keyword.strip());
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + filter, Long.class, args.toArray());
        args.add(pageSize);
        args.add((long) (page - 1) * pageSize);
        var items = jdbc.query(SUMMARY + filter + " ORDER BY a.updated_at DESC,a.article_id LIMIT ? OFFSET ?",
                this::summary, args.toArray());
        return new Page(items, page, pageSize, total, viewer,
                jdbc.queryForList("SELECT DISTINCT category FROM knowledge_articles WHERE space_id=? AND (? IS NULL OR space_department=?) ORDER BY category", String.class,Workspace.key(),Workspace.limit(),Workspace.limit()));
    }

    public Detail detail(String id, Viewer viewer) {
        var articles = jdbc.query(SUMMARY + HEAD + " WHERE a.article_id=? AND a.space_id=? AND (? IS NULL OR a.space_department=?)", this::summary, id,Workspace.key(),Workspace.limit(),Workspace.limit());
        if (articles.isEmpty()) throw missing();
        var versions = jdbc.query("""
                SELECT v.*,EXISTS(SELECT 1 FROM knowledge_contributors k WHERE k.article_id=v.article_id
                       AND k.version_no=v.version_no AND k.user_id=?) AS contributed,
                       COALESCE(au.account,v.author_id) author, COALESCE(ru.account,v.reviewer_id) reviewer,
                       COALESCE(pu.account,v.publisher_id) publisher, COALESCE(tu.account,v.retired_by) retired
                FROM knowledge_versions v
                LEFT JOIN users au ON au.user_id=v.author_id LEFT JOIN users ru ON ru.user_id=v.reviewer_id
                LEFT JOIN users pu ON pu.user_id=v.publisher_id LEFT JOIN users tu ON tu.user_id=v.retired_by
                WHERE v.article_id=? ORDER BY v.version_no DESC
                """, this::version, viewer.userId(),id);
        return new Detail(articles.getFirst(), versions, viewer);
    }

    record Head(int latest, Integer published, String creator, String category) {}

    Head lock(String id) {
        var rows = jdbc.query("SELECT * FROM knowledge_articles WHERE article_id=? AND space_id=? AND (? IS NULL OR space_department=?) FOR UPDATE",
                (row, n) -> new Head(row.getInt("latest_version"), row.getObject("published_version", Integer.class),
                        row.getString("created_by"), row.getString("category")), id,Workspace.key(),Workspace.limit(),Workspace.limit());
        if (rows.isEmpty()) throw missing();
        return rows.getFirst();
    }

    static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "资料或版本不存在"); }

    private Summary summary(ResultSet r, int n) throws SQLException {
        return new Summary(r.getString("article_id"), r.getString("category"), r.getBoolean("is_demo"),
                r.getString("title"), Status.valueOf(r.getString("status")), r.getInt("latest_version"),
                r.getObject("published_version", Integer.class), r.getObject("updated_at", LocalDateTime.class));
    }

    private Version version(ResultSet r, int n) throws SQLException {
        return new Version(r.getInt("version_no"), r.getInt("revision"), r.getString("title"), r.getString("channel"),
                r.getString("body"), Status.valueOf(r.getString("status")), r.getString("author_id"),
                r.getString("author"), r.getString("reviewer"), r.getString("review_note"), r.getString("publisher"),
                r.getString("retired"), r.getObject("submitted_at", LocalDateTime.class),
                r.getObject("reviewed_at", LocalDateTime.class), r.getObject("published_at", LocalDateTime.class),
                r.getObject("retired_at", LocalDateTime.class), r.getObject("updated_at", LocalDateTime.class),
                r.getBoolean("contributed"));
    }
}
