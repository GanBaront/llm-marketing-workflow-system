package com.marketing.businessapi.generation;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.materials.MaterialFiles;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/generation-tasks")
public class TaskDeletionController {
    private final JdbcTemplate jdbc;
    private final Path materials;

    public TaskDeletionController(JdbcTemplate jdbc, @Value("${app.storage-dir:./storage}") String storage) {
        this.jdbc = jdbc;
        this.materials = Path.of(storage).toAbsolutePath().normalize().resolve("materials");
    }

    private List<String> outputs(String id) {
        return jdbc.queryForList("""
                SELECT a.asset_id FROM generation_image_outputs o
                JOIN marketing_assets a ON a.asset_id=o.asset_id
                WHERE o.task_id=? AND a.status<>'DELETED'
                UNION
                SELECT a.asset_id FROM generation_candidates c
                JOIN generation_tasks t ON t.task_id=c.task_id
                JOIN marketing_assets a ON c.image_url=CONCAT('/api/v1/materials/',a.asset_id,'/file')
                WHERE c.task_id=? AND t.mode IN ('REMIX','RETOUCH','CUTOUT','WATERMARK') AND a.status<>'DELETED'
                ORDER BY asset_id
                """, String.class, id, id);
    }

    @GetMapping("/{id}/deletion-preview")
    public int preview(@PathVariable String id) {
        return outputs(id).size();
    }

    @Transactional
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        // Completion and image writes lock the same task before publishing outputs.
        if (jdbc.queryForList("SELECT task_id FROM generation_tasks WHERE task_id=? AND space_id=? FOR UPDATE", String.class, id,Workspace.key()).isEmpty())
            return;
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM candidate_reviews r JOIN generation_candidates c USING(candidate_id)
                    WHERE c.task_id=? AND (r.status='APPROVED' OR r.published_at IS NOT NULL))
                """,Boolean.class,id))) throw new ResponseStatusException(HttpStatus.CONFLICT,"任务包含已通过审核或已发布的内容");
        for (String asset : outputs(id)) MaterialFiles.delete(jdbc, materials, asset);
        jdbc.update("DELETE r FROM candidate_reviews r JOIN generation_candidates c ON c.candidate_id=r.candidate_id WHERE c.task_id=?", id);
        jdbc.update("DELETE FROM generation_candidates WHERE task_id=?", id);
        jdbc.update("DELETE FROM generation_quality_checks WHERE task_id=?", id);
        jdbc.update("DELETE FROM generation_node_executions WHERE task_id=?", id);
        jdbc.update("DELETE FROM generation_image_outputs WHERE task_id=?", id);
        jdbc.update("DELETE FROM generation_image_inputs WHERE task_id=?", id);
        jdbc.update("DELETE FROM generation_tasks WHERE task_id=?", id);
    }
}
