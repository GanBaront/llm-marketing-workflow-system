/*
 * 文件职责：工作台仪表盘的 REST 控制器，提供运营概览数据接口（/api/v1/dashboard）。
 * 主要内容：汇总启用商品数、活动数、待审核文案数、各状态生成任务分布及最近 8 条任务，全部通过 JdbcTemplate 聚合查询实现。
 */
package com.marketing.businessapi.dashboard;

import com.marketing.businessapi.workspace.Workspace;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {
    private final JdbcTemplate jdbc;
    public DashboardController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Summary(long products, long campaigns, long pendingReviews,
                          Map<String, Long> taskStatuses, List<RecentTask> recentTasks) {}
    public record RecentTask(String taskId, String productName, String status, int progress,
                             String campaignName, String createdAt) {}

    @GetMapping
    public Summary summary() {
        String space=Workspace.key(), dept=Workspace.limit();
        Long products = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE status='ACTIVE' AND space_id=? AND (? IS NULL OR space_department=?)",
                Long.class,space,dept,dept);
        Long campaigns = jdbc.queryForObject("SELECT COUNT(*) FROM marketing_campaigns WHERE space_id=? AND (? IS NULL OR space_department=?)",
                Long.class,space,dept,dept);
        long pending = 0;
        if (Workspace.can("review")) {
            pending = n(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM generation_candidates c JOIN generation_tasks t ON t.task_id=c.task_id
                    LEFT JOIN candidate_reviews r ON r.candidate_id=c.candidate_id
                    WHERE t.space_id=? AND (? IS NULL OR t.space_department=?) AND t.mode='TEXT_ONLY'
                      AND t.status='SUCCEEDED' AND COALESCE(r.status,'PENDING')='PENDING'
                    """,Long.class,space,dept,dept)) + n(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM marketing_assets a LEFT JOIN image_reviews r USING(asset_id)
                    WHERE a.space_id=? AND (? IS NULL OR a.space_department=?) AND a.status='ACTIVE'
                      AND a.media_type='IMAGE' AND COALESCE(r.status,'PENDING')='PENDING'
                    """,Long.class,space,dept,dept));
        }
        if (!Workspace.can("task.read")) return new Summary(n(products),n(campaigns),pending,Map.of(),List.of());
        String scope=" WHERE t.space_id=? AND (? IS NULL OR t.space_department=?) AND (? OR t.creator_id=?) ";
        Object[] args={space,dept,dept,!Workspace.ownTasksOnly(),Workspace.user()};
        Map<String, Long> statuses = jdbc.query("SELECT status, COUNT(*) total FROM generation_tasks t"+scope+"GROUP BY status", rs -> {
            java.util.Map<String, Long> values = new java.util.LinkedHashMap<>();
            while (rs.next()) values.put(rs.getString("status"), rs.getLong("total"));
            for (String state : List.of("QUEUED", "PROCESSING", "SUCCEEDED", "FAILED", "CANCELLED")) values.putIfAbsent(state, 0L);
            return values;
        },args);
        List<RecentTask> recent = jdbc.query("SELECT t.task_id,p.name,t.status,t.progress,c.name campaign_name,DATE_FORMAT(t.created_at,'%Y-%m-%d %H:%i') created_at FROM generation_tasks t JOIN products p ON p.product_id=t.product_id LEFT JOIN marketing_campaigns c ON c.campaign_id=t.campaign_id"+scope+"ORDER BY t.created_at DESC LIMIT 8", (rs,n) -> new RecentTask(rs.getString("task_id"),rs.getString("name"),rs.getString("status"),rs.getInt("progress"),rs.getString("campaign_name"),rs.getString("created_at")),args);
        return new Summary(n(products), n(campaigns), n(pending), statuses, recent);
    }
    private static long n(Long value) { return value == null ? 0 : value; }
}
