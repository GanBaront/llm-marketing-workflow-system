package com.marketing.businessapi.reviews;

import com.marketing.businessapi.workspace.Workspace;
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
import java.util.Set;

@RestController
@RequestMapping("/api/v1/reviews")
public class ReviewController {
    private final JdbcTemplate db;
    public ReviewController(JdbcTemplate db) { this.db = db; }

    public record ReviewItem(String candidateId, String taskId, String productName, String title,
            String body, String hashtags, String status, String comment, LocalDateTime createdAt,
            String reviewer, LocalDateTime reviewedAt, String imageUrl, boolean published, boolean canDecide) {}
    public record ReviewPage(List<ReviewItem> items,int page,int pageSize,long total) {}
    public record ReviewDecision(@NotBlank String status,@Size(max=1000) String comment) {}

    private static final String COPY = """
        SELECT c.candidate_id item_id,t.task_id,p.name product,c.copy_title title,c.copy_body body,
            CAST(c.hashtags AS CHAR) tags,c.created_at,NULL image,t.creator_id,t.space_id,t.space_department
        FROM generation_tasks t JOIN generation_candidates c USING(task_id)
        LEFT JOIN products p ON p.product_id=t.product_id
        WHERE t.status='SUCCEEDED' AND t.mode='TEXT_ONLY'
        """;
    private static final String IMAGES = """
        SELECT a.asset_id item_id,COALESCE(o.task_id,c.task_id) task_id,p.name product,a.name title,
            NULL body,NULL tags,a.created_at,CONCAT('/api/v1/materials/',a.asset_id,'/file') image,
            a.creator_id,a.space_id,a.space_department
        FROM marketing_assets a LEFT JOIN products p ON p.product_id=a.product_id
        LEFT JOIN generation_image_outputs o ON o.asset_id=a.asset_id
        LEFT JOIN generation_candidates c ON c.image_url=CONCAT('/api/v1/materials/',a.asset_id,'/file')
        WHERE a.status='ACTIVE' AND a.media_type='IMAGE'
        """;

    @GetMapping
    public ReviewPage list(@RequestParam(defaultValue="PENDING") String status,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,
            @RequestParam(defaultValue="") String taskId) {
        return query(false,status,page,pageSize,taskId);
    }

    @GetMapping("/images")
    public ReviewPage images(@RequestParam(defaultValue="PENDING") String status,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize,
            @RequestParam(defaultValue="") String taskId) {
        return query(true,status,page,pageSize,taskId);
    }

    private ReviewPage query(boolean image,String status,int page,int pageSize,String taskId) {
        if (page<1 || pageSize<1 || pageSize>100 || !Set.of("PENDING","APPROVED","REJECTED","ALL").contains(status))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"无效的状态或分页参数");
        Workspace.require(Workspace.can("review") || (Workspace.can("publish") && status.equals("APPROVED")));
        String from = " FROM (" + (image ? IMAGES : COPY) + ") t LEFT JOIN "
                + (image ? "image_reviews r ON r.asset_id" : "candidate_reviews r ON r.candidate_id") + """
                =t.item_id LEFT JOIN users u ON u.user_id=r.reviewer
                WHERE t.space_id=? AND (? IS NULL OR t.space_department=?)
                AND (?='' OR t.task_id=?) AND (?='ALL' OR COALESCE(r.status,'PENDING')=?)
                """;
        Long total=db.queryForObject("SELECT COUNT(*)"+from,Long.class,Workspace.key(),Workspace.limit(),
                Workspace.limit(),taskId,taskId,status,status);
        var items=db.query("""
                SELECT t.*,COALESCE(r.status,'PENDING') state,r.comment,r.reviewed_at,
                  COALESCE(u.account,r.reviewer) reviewer,r.published_at
                """+from+" ORDER BY t.created_at DESC,t.item_id LIMIT ? OFFSET ?",(r,n)->new ReviewItem(
                r.getString("item_id"),r.getString("task_id"),r.getString("product"),r.getString("title"),
                r.getString("body"),r.getString("tags"),r.getString("state"),r.getString("comment"),
                r.getObject("created_at",LocalDateTime.class),r.getString("reviewer"),
                r.getObject("reviewed_at",LocalDateTime.class),r.getString("image"),r.getObject("published_at")!=null,
                Workspace.can("review") && !Workspace.user().equals(r.getString("creator_id")) && r.getObject("published_at")==null),
                Workspace.key(),Workspace.limit(),Workspace.limit(),taskId,taskId,status,status,pageSize,(long)(page-1)*pageSize);
        return new ReviewPage(items,page,pageSize,total==null?0:total);
    }

    @PutMapping("/{id}") @Transactional
    public void decide(@PathVariable String id,@Valid @RequestBody ReviewDecision decision) {
        decide(false,id,decision);
    }

    @PutMapping("/images/{id}") @Transactional
    public void decideImage(@PathVariable String id,@Valid @RequestBody ReviewDecision decision) {
        decide(true,id,decision);
    }

    @PostMapping("/{id}/publish") @Transactional
    public void publish(@PathVariable String id) { publish(false,id); }

    @PostMapping("/images/{id}/publish") @Transactional
    public void publishImage(@PathVariable String id) { publish(true,id); }

    private String lock(boolean image,String id) {
        String sql = image ? """
            SELECT creator_id FROM marketing_assets WHERE asset_id=? AND status='ACTIVE'
              AND media_type='IMAGE' AND space_id=? AND (? IS NULL OR space_department=?) FOR UPDATE
            """ : """
            SELECT t.creator_id FROM generation_tasks t JOIN generation_candidates c USING(task_id)
            WHERE c.candidate_id=? AND t.status='SUCCEEDED' AND t.mode='TEXT_ONLY'
              AND t.space_id=? AND (? IS NULL OR t.space_department=?) FOR UPDATE
            """;
        var authors=db.queryForList(sql,String.class,id,Workspace.key(),Workspace.limit(),Workspace.limit());
        if (authors.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"内容不存在");
        return authors.getFirst();
    }

    private void decide(boolean image,String id,ReviewDecision decision) {
        if (!Set.of("APPROVED","REJECTED").contains(decision.status()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"审核结果无效");
        Workspace.require(Workspace.can("review"));
        if (Workspace.user().equals(lock(image,id)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"请由其他成员审核自己的内容");
        String table=image?"image_reviews":"candidate_reviews";
        String key=image?"asset_id":"candidate_id";
        if (!db.queryForList("SELECT 1 FROM "+table+" WHERE "+key+"=? AND published_at IS NOT NULL",id).isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"已登记发布的内容不可改审");
        db.update("INSERT INTO "+table+"("+key+"""
                ,status,reviewer,comment,reviewed_at) VALUES(?,?,?,?,NOW(3))
                ON DUPLICATE KEY UPDATE status=VALUES(status),reviewer=VALUES(reviewer),
                  comment=VALUES(comment),reviewed_at=NOW(3)
                """,id,decision.status(),Workspace.user(),decision.comment());
    }

    private void publish(boolean image,String id) {
        Workspace.require(Workspace.personal() || Workspace.can("publish"));
        lock(image,id);
        String table=image?"image_reviews":"candidate_reviews";
        String key=image?"asset_id":"candidate_id";
        if (Workspace.personal()) {
            db.update("INSERT INTO "+table+"("+key+"""
                    ,status,reviewer,reviewed_at) VALUES(?,'DIRECT',NULL,NULL)
                    ON DUPLICATE KEY UPDATE status='DIRECT'
                    """,id);
        }
        int changed=db.update("UPDATE "+table+" SET published_by=?,published_at=NOW(3) WHERE "+key+
                "=? AND published_at IS NULL AND status=?",Workspace.user(),id,Workspace.personal()?"DIRECT":"APPROVED");
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"内容尚未通过审核或已登记发布");
    }
}
