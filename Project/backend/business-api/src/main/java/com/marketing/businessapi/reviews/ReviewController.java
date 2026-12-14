/*
 * 文件职责：候选文案审核模块的 REST 控制器，提供文案审核列表查询与审核决定接口（/api/v1/reviews）。
 * 主要内容：联查 generation_candidates、generation_tasks、candidate_reviews、users 表分页展示待审/已审文案，用 INSERT ... ON DUPLICATE KEY UPDATE 记录审核结论，直接依赖 JdbcTemplate。
 */
package com.marketing.businessapi.reviews;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/reviews")
public class ReviewController {
    private final JdbcTemplate jdbc;
    public ReviewController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record ReviewItem(String candidateId, String taskId, String productName, String title,
            String body, String hashtags, String status, String comment, LocalDateTime createdAt,
            @JsonInclude(JsonInclude.Include.ALWAYS) String reviewer,
            @JsonInclude(JsonInclude.Include.ALWAYS) LocalDateTime reviewedAt) {}
    public record ReviewPage(List<ReviewItem> items, int page, int pageSize, long total) {}
    public record ReviewDecision(@NotBlank String status, @Size(max=1000) String comment,
            @Size(max=120) String reviewer) {}

    @GetMapping
    public ReviewPage list(@RequestParam(defaultValue="PENDING") String status,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int pageSize, @RequestParam(defaultValue="") String taskId) {
        if (page < 1 || pageSize < 1 || pageSize > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        if (!List.of("PENDING", "APPROVED", "REJECTED", "ALL").contains(status)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "审核状态筛选无效");
        String filter = "ALL".equals(status) ? "" : " AND COALESCE(r.status,'PENDING')='" + status + "'";
        filter += " AND (?='' OR t.task_id=?)";
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM generation_candidates c JOIN generation_tasks t ON t.task_id=c.task_id JOIN products p ON p.product_id=t.product_id LEFT JOIN candidate_reviews r ON r.candidate_id=c.candidate_id WHERE t.status='SUCCEEDED'"+filter, Long.class,taskId,taskId);
        List<ReviewItem> items = jdbc.query("""
                SELECT c.candidate_id,t.task_id,p.name,c.copy_title,c.copy_body,CAST(c.hashtags AS CHAR) hashtags,
                       COALESCE(r.status,'PENDING') status,r.comment,c.created_at,
                       COALESCE(u.account,r.reviewer) reviewer,r.reviewed_at
                FROM generation_candidates c
                JOIN generation_tasks t ON t.task_id=c.task_id
                JOIN products p ON p.product_id=t.product_id
                LEFT JOIN candidate_reviews r ON r.candidate_id=c.candidate_id
                LEFT JOIN users u ON u.user_id=r.reviewer
                WHERE t.status='SUCCEEDED'
                """ + filter + " ORDER BY c.created_at DESC LIMIT ? OFFSET ?",
                (rs,n) -> new ReviewItem(rs.getString("candidate_id"), rs.getString("task_id"), rs.getString("name"),
                        rs.getString("copy_title"), rs.getString("copy_body"), rs.getString("hashtags"),
                        rs.getString("status"), rs.getString("comment"), rs.getObject("created_at", LocalDateTime.class),
                        rs.getString("reviewer"), rs.getObject("reviewed_at", LocalDateTime.class)), taskId,taskId,pageSize,(page-1)*pageSize);
        return new ReviewPage(items,page,pageSize,total==null?0:total);
    }

    @PutMapping("/{candidateId}") @Transactional
    public void decide(@PathVariable String candidateId, @Valid @RequestBody ReviewDecision decision,
            @RequestAttribute(value="authenticatedUserId", required=false) String userId) {
        if (!List.of("APPROVED","REJECTED").contains(decision.status())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"审核状态无效");
        if (userId == null || userId.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");
        int updated=jdbc.update("""
                INSERT INTO candidate_reviews(candidate_id,status,reviewer,comment,reviewed_at)
                SELECT ?,?,?,?,CURRENT_TIMESTAMP(3) FROM generation_candidates WHERE candidate_id=?
                ON DUPLICATE KEY UPDATE status=VALUES(status),reviewer=VALUES(reviewer),
                    comment=VALUES(comment),reviewed_at=VALUES(reviewed_at)
                """,candidateId,decision.status(),userId,decision.comment(),candidateId);
        if(updated==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"候选文案不存在");
    }
}
