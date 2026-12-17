package com.marketing.businessapi.workspace;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class Resources {
    private Resources() {}

    // Both task pages use the same lock rules as the deletion and retry endpoints.
    public static final String TASK_LOCKED = """
        (EXISTS(SELECT 1 FROM generation_candidates gc JOIN candidate_reviews cr USING(candidate_id)
            WHERE gc.task_id=t.task_id AND (cr.status='APPROVED' OR cr.published_at IS NOT NULL))
        OR EXISTS(SELECT 1 FROM generation_image_outputs io JOIN image_reviews ir USING(asset_id)
            WHERE io.task_id=t.task_id AND (ir.status='APPROVED' OR ir.published_at IS NOT NULL))
        OR EXISTS(SELECT 1 FROM generation_candidates gc JOIN image_reviews ir
            ON gc.image_url=CONCAT('/api/v1/materials/',ir.asset_id,'/file')
            WHERE gc.task_id=t.task_id AND (ir.status='APPROVED' OR ir.published_at IS NOT NULL)))
        """;

    public static void task(JdbcTemplate db,String id,boolean edit) {
        var rows = db.queryForList("""
            SELECT creator_id FROM generation_tasks WHERE space_id=? AND task_id=?
            AND (? IS NULL OR space_department=?)
            """,String.class,Workspace.key(),id,Workspace.limit(),Workspace.limit());
        if (rows.isEmpty() || (Workspace.ownTasksOnly() && !Workspace.user().equals(rows.getFirst())))
            throw missing();
        if (edit) {
            Workspace.require(editable(rows.getFirst()));
            if (Boolean.TRUE.equals(db.queryForObject("SELECT "+TASK_LOCKED+" FROM generation_tasks t WHERE t.task_id=? AND t.space_id=?",
                    Boolean.class,id,Workspace.key())))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"任务中有审核通过或已登记发布的内容");
        }
    }

    public static boolean editable(String creator) {
        return Workspace.personal() || Workspace.manager() || Workspace.user().equals(creator);
    }

    public static void editAsset(JdbcTemplate db,String id) {
        var rows = db.queryForList("""
            SELECT a.creator_id FROM marketing_assets a
            WHERE a.space_id=? AND a.asset_id=? AND a.status IN ('ACTIVE','INACTIVE')
              AND (? IS NULL OR a.space_department=?)
              AND NOT EXISTS (SELECT 1 FROM image_reviews r WHERE r.asset_id=a.asset_id AND (r.status='APPROVED' OR r.published_at IS NOT NULL))
            """,String.class,Workspace.key(),id,Workspace.limit(),Workspace.limit());
        if (rows.isEmpty()) throw missing();
        Workspace.require(editable(rows.getFirst()));
    }

    public static void references(JdbcTemplate db,String product,String campaign) {
        if (product != null && !Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM products WHERE space_id=? AND product_id=? AND (? IS NULL OR space_department=?))",
            Boolean.class,Workspace.key(),product,Workspace.limit(),Workspace.limit()))) throw missing();
        if (campaign != null && !Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM marketing_campaigns WHERE space_id=? AND campaign_id=? AND (? IS NULL OR space_department=?)
                AND (? IS NULL OR product_id=?))
            """,Boolean.class,Workspace.key(),campaign,Workspace.limit(),Workspace.limit(),product,product))) throw missing();
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,"资源不存在或不可用");
    }
}
