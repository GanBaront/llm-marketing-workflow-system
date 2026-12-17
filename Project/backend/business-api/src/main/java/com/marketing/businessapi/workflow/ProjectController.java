package com.marketing.businessapi.workflow;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.workspace.Resources;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/creative-projects")
public class ProjectController {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public ProjectController(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public record Name(@NotBlank @Size(max=120) String name) {}
    public record Edit(@PositiveOrZero long revision, @NotNull JsonNode board) {}
    public record Summary(String id, String name, String updatedAt,boolean editable) {}
    public record Project(String id, String name, long revision, JsonNode board,boolean editable) {}

    @GetMapping
    public List<Summary> list(@RequestAttribute("authenticatedUserId") String owner) {
        return db.query("SELECT id,name,updated_at,owner_id FROM creative_projects WHERE space_id=? AND (? IS NULL OR space_department=?) AND (owner_id=? OR ?) ORDER BY updated_at DESC,id",
                (rs,i) -> new Summary(rs.getString(1),rs.getString(2),rs.getString(3),editable(rs.getString(4))),
                Workspace.key(),Workspace.limit(),Workspace.limit(),owner, !Workspace.ownTasksOnly());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Project create(@RequestAttribute("authenticatedUserId") String owner, @Valid @RequestBody Name input) {
        var id = UUID.randomUUID().toString();
        var board = json.createObjectNode().put("productId", "");
        board.putArray("nodes");
        db.update("INSERT INTO creative_projects(space_id,space_department,id,owner_id,name,board) VALUES(?,?,?,?,?,?)",
                Workspace.key(),Workspace.department(),id,owner,input.name().strip(),board.toString());
        return new Project(id,input.name().strip(),0,board,true);
    }

    @GetMapping("/{id}")
    public Project get(@RequestAttribute("authenticatedUserId") String owner, @PathVariable String id) {
        return db.query("SELECT name,revision,board,owner_id FROM creative_projects WHERE id=? AND space_id=? AND (? IS NULL OR space_department=?) AND (owner_id=? OR ?)", (rs,i) -> {
            try { return new Project(id,rs.getString(1),rs.getLong(2),json.readTree(rs.getString(3)),editable(rs.getString(4))); }
            catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new SQLException("项目读取失败",e); }
        },id,Workspace.key(),Workspace.limit(),Workspace.limit(),owner,!Workspace.ownTasksOnly()).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static boolean editable(String owner) {
        return Workspace.can("workflow.write") && Resources.editable(owner);
    }

    public record SaveResult(@PositiveOrZero long revision) {}

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestAttribute("authenticatedUserId") String owner, @PathVariable String id) {
        if (db.update("DELETE FROM creative_projects WHERE id=? AND space_id=? AND (? IS NULL OR space_department=?) AND (owner_id=? OR ?)", id, Workspace.key(),Workspace.limit(),Workspace.limit(),owner,Workspace.manager()) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "项目不存在");
    }

    @PostMapping("/{id}/runs/{taskId}/save")
    @org.springframework.transaction.annotation.Transactional
    public long saveResult(@RequestAttribute("authenticatedUserId") String owner, @PathVariable String id,
                           @PathVariable String taskId, @Valid @RequestBody SaveResult request) {
        Project project = get(owner, id);
        if (project.revision() != request.revision())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "画布已发生变化，请重新打开项目");
        for (var node : project.board().path("nodes")) {
            for (var run : node.path("runs")) {
                if (!taskId.equals(run.path("id").asText())) continue;
                if (!"SUCCEEDED".equals(run.path("status").asText()) || run.path("results").isEmpty())
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "本次运行没有可保存的结果");
                if (run.path("saved").asBoolean(true)) return project.revision();
                ((com.fasterxml.jackson.databind.node.ObjectNode) run).put("saved", true);
                update(owner, id, new Edit(project.revision(), project.board()));
                if (taskId.startsWith(WorkflowPreview.prefix(UUID.fromString(id)))) {
                    db.update("""
                        UPDATE marketing_assets a SET a.status='ACTIVE'
                        WHERE a.space_id=? AND a.status='WORKFLOW_PREVIEW' AND (
                            EXISTS (SELECT 1 FROM generation_image_outputs o WHERE o.task_id=? AND o.asset_id=a.asset_id)
                            OR EXISTS (SELECT 1 FROM generation_candidates c WHERE c.task_id=?
                                AND c.image_url=CONCAT('/api/v1/materials/',a.asset_id,'/file')))
                        """, Workspace.key(), taskId, taskId);
                }
                return project.revision() + 1;
            }
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "运行记录不存在");
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@RequestAttribute("authenticatedUserId") String owner, @PathVariable String id,
                       @Valid @RequestBody Edit edit) {
        if (!edit.board().path("nodes").isArray() || !edit.board().path("productId").isTextual())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"项目画布格式无效");
        String product = edit.board().path("productId").asText();
        if (!product.isBlank()) Resources.references(db,product,null);
        int count = db.update("UPDATE creative_projects SET board=?,revision=revision+1 WHERE id=? AND space_id=? AND (? IS NULL OR space_department=?) AND (owner_id=? OR ?) AND revision=?",
                edit.board().toString(),id,Workspace.key(),Workspace.limit(),Workspace.limit(),owner,Workspace.manager(),edit.revision());
        if(count != 1) throw new ResponseStatusException(HttpStatus.CONFLICT,"画布已发生变化，请重新打开项目");
    }
}
