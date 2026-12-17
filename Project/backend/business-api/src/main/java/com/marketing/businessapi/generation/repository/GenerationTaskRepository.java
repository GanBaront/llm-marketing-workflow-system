/*
 * 文件职责：生成任务的数据访问层（Repository），操作 generation_tasks 及其候选文案、质量检查、节点执行等关联表。
 * 主要内容：负责任务落库、进度/失败/完成状态更新、重启后中断任务清理，以及带商品与活动联查的分页列表；用 Jackson 序列化标签、元数据与工作流快照。
 */
package com.marketing.businessapi.generation.repository;

import com.marketing.businessapi.workspace.Workspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.GenerationModels.Candidate;
import com.marketing.businessapi.generation.GenerationModels.AiCopyResponse;
import com.marketing.businessapi.generation.GenerationModels.AiCopyCandidate;
import com.marketing.businessapi.generation.GenerationModels.AiNodeExecution;
import com.marketing.businessapi.generation.GenerationModels.AiQualityCheck;
import com.marketing.businessapi.generation.GenerationModels.GenerationResult;
import com.marketing.businessapi.generation.GenerationModels.QualityCheck;
import com.marketing.businessapi.generation.GenerationModels.TaskError;
import com.marketing.businessapi.generation.GenerationModels.TaskResponse;
import com.marketing.businessapi.generation.GenerationModels.TaskListItem;
import com.marketing.businessapi.generation.GenerationModels.TaskPage;
import com.marketing.businessapi.generation.GenerationModels.GenerationMode;
import com.marketing.businessapi.generation.GenerationModels.TaskStatus;
import com.marketing.businessapi.generation.GenerationModels.TraceNode;
import com.marketing.businessapi.generation.GenerationModels.WorkflowSnapshot;
import com.marketing.businessapi.generation.GenerationModels.WorkflowTrace;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import com.marketing.businessapi.workspace.Resources;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

@Repository
public class GenerationTaskRepository {
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    private static final TypeReference<List<String>> HASHTAGS_TYPE = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public GenerationTaskRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void save(TaskResponse task, String productId, String campaignId, String mode, String copyTone,
            String imageRatio, String requirements) {
        jdbc.update("""
                INSERT INTO generation_tasks
                    (space_id, space_department, creator_id, task_id, product_id, campaign_id, mode, copy_tone, image_ratio, requirements,
                     status, progress, stage, error_code, error_message, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Workspace.key(), Workspace.department(), Workspace.user(),
                task.taskId(),
                productId,
                campaignId,
                mode,
                copyTone,
                imageRatio,
                requirements,
                task.status().name(),
                task.progress(),
                task.stage(),
                task.error() == null ? null : task.error().errorCode(),
                task.error() == null ? null : task.error().message(),
                toDatabaseTime(task.createdAt()),
                toDatabaseTime(task.updatedAt()));

        if (task.result() == null) return;
        for (int index = 0; index < task.result().candidates().size(); index++) {
            Candidate candidate = task.result().candidates().get(index);
            jdbc.update("""
                    INSERT INTO generation_candidates
                        (candidate_id, task_id, sort_order, copy_title, copy_body, hashtags, image_url)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    candidate.id(),
                    task.taskId(),
                    index + 1,
                    candidate.copyTitle(),
                    candidate.copyBody(),
                    writeHashtags(candidate.hashtags()),
                    candidate.imageUrl());
        }
        for (QualityCheck check : task.result().qualityChecks()) {
            jdbc.update("""
                    INSERT INTO generation_quality_checks (task_id, name, passed, message)
                    VALUES (?, ?, ?, ?)
                    """,
                    task.taskId(),
                    check.name(),
                    check.passed(),
                    check.message());
        }
    }

    public boolean startTool(String id) {
        return jdbc.update("UPDATE generation_tasks SET status='PROCESSING', progress=10, stage='正在生成' WHERE task_id=? AND status='QUEUED'", id) == 1;
    }

    public void cancelQueuedReplica(String id) {
        Resources.task(jdbc,id,true);
        jdbc.update("UPDATE generation_tasks SET status='CANCELLED',progress=100,stage='已取消' WHERE task_id=? AND mode='REMIX' AND status='QUEUED'", id);
    }

    public void markProcessing(String taskId, int progress, String stage) {
        int updated = jdbc.update("""
                UPDATE generation_tasks
                SET status = 'PROCESSING', progress = ?, stage = ?, error_code = NULL, error_message = NULL
                WHERE task_id = ? AND status IN ('QUEUED', 'PROCESSING')
                """, progress, stage, taskId);
        if (updated == 0) throw new IllegalStateException("任务已取消或删除");
    }

    public void failTask(String taskId, String errorCode, String message) {
        jdbc.update("""
                UPDATE generation_tasks
                SET status = 'FAILED', progress = 100, stage = 'FAILED', error_code = ?, error_message = ?
                WHERE task_id = ? AND status IN ('QUEUED', 'PROCESSING')
                """, errorCode, message, taskId);
    }

    @Transactional
    public void completeTask(String taskId, AiCopyResponse response) {
        boolean succeeded = "SUCCEEDED".equals(response.status()) && response.candidate() != null;
        int updated = jdbc.update("""
                UPDATE generation_tasks
                SET status = ?, progress = 100, stage = ?, error_code = ?, error_message = ?, workflow_trace = ?
                WHERE task_id = ? AND status IN ('QUEUED','PROCESSING')
                """,
                succeeded ? "SUCCEEDED" : "FAILED",
                succeeded ? "COMPLETED" : "FAILED",
                succeeded ? null : response.errorCode(),
                succeeded ? null : response.errorMessage(),
                writeSnapshot(response.workflowTrace()),
                taskId);
        if (updated == 0) return;
        if (response.executions() != null) {
            for (AiNodeExecution execution : response.executions()) {
                jdbc.update("""
                        INSERT INTO generation_node_executions
                            (task_id, node_key, status, started_at, finished_at, duration_ms, error_code)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        taskId,
                        execution.nodeKey(),
                        execution.status(),
                        toDatabaseTime(execution.startedAt()),
                        toDatabaseTime(execution.finishedAt()),
                        execution.durationMs(),
                        execution.errorCode());
            }
        }
        if (response.qualityChecks() != null) {
            for (AiQualityCheck check : response.qualityChecks()) {
                jdbc.update("""
                        INSERT INTO generation_quality_checks (task_id, name, passed, message)
                        VALUES (?, ?, ?, ?)
                        """, taskId, check.name(), check.passed(), check.message());
            }
        }
        if (!succeeded) return;
        AiCopyCandidate candidate = response.candidate();
        jdbc.update("""
                INSERT INTO generation_candidates
                    (candidate_id, task_id, sort_order, copy_title, copy_body, hashtags, image_url, metadata)
                VALUES (?, ?, 1, ?, ?, ?, NULL, ?)
                """,
                "candidate_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                taskId,
                candidate.copyTitle(),
                candidate.copyBody(),
                writeHashtags(candidate.hashtags() == null ? List.of() : candidate.hashtags()),
                writeMetadata(candidate.factIds(), response.workflowVersion()));
    }

    public int failTasksLeftProcessingAfterRestart() {
        return jdbc.update("""
                UPDATE generation_tasks
                SET status = 'FAILED', progress = 100, stage = 'FAILED',
                    error_code = 'SERVICE_RESTARTED', error_message = '服务重启导致任务中断，请重新提交。'
                WHERE status = 'PROCESSING' OR (status='QUEUED' AND mode IN ('REMIX','CUTOUT','RETOUCH','WATERMARK'))
                """);
    }

    @Transactional(readOnly = true)
    public TaskResponse findById(String taskId) {
        List<TaskHeader> headers = jdbc.query("""
                SELECT task_id, status, progress, stage, error_code, error_message, created_at, updated_at, workflow_trace, mode, creator_id,
                """ + Resources.TASK_LOCKED + """
                AS content_locked FROM generation_tasks t
                WHERE task_id = ? AND space_id=? AND (? IS NULL OR space_department=?) AND (? OR creator_id=?)
                """,
                (rs, rowNum) -> new TaskHeader(
                        rs.getString("task_id"),
                        TaskStatus.valueOf(rs.getString("status")),
                        rs.getInt("progress"),
                        rs.getString("stage"),
                        rs.getString("error_code"),
                        rs.getString("error_message"),
                        fromDatabaseTime(rs.getObject("created_at", LocalDateTime.class)),
                        fromDatabaseTime(rs.getObject("updated_at", LocalDateTime.class)), rs.getString("workflow_trace"),
                        GenerationMode.valueOf(rs.getString("mode")),rs.getString("creator_id"),rs.getBoolean("content_locked")),
                taskId, Workspace.key(), Workspace.limit(), Workspace.limit(), !Workspace.ownTasksOnly(), Workspace.user());
        if (headers.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "生成任务不存在");
        }
        TaskHeader header = headers.get(0);
        List<Candidate> candidates = jdbc.query("""
                SELECT candidate_id, copy_title, copy_body, hashtags, image_url, r.published_at
                FROM generation_candidates LEFT JOIN candidate_reviews r USING(candidate_id)
                WHERE task_id = ?
                ORDER BY sort_order, candidate_id
                """,
                (rs, rowNum) -> new Candidate(
                        rs.getString("candidate_id"),
                        rs.getString("copy_title"),
                        rs.getString("copy_body"),
                        readHashtags(rs.getString("hashtags")),
                        rs.getString("image_url"), null, rs.getObject("published_at")!=null),
                taskId);
        List<QualityCheck> checks = jdbc.query("""
                SELECT name, passed, message
                FROM generation_quality_checks
                WHERE task_id = ?
                ORDER BY check_id
                """,
                (rs, rowNum) -> new QualityCheck(
                        rs.getString("name"),
                        rs.getBoolean("passed"),
                        rs.getString("message")),
                taskId);
        GenerationResult result = candidates.isEmpty() && checks.isEmpty()
                ? null
                : new GenerationResult(candidates, checks);
        TaskError error = header.errorCode() == null
                ? null
                : new TaskError(header.errorCode(), header.errorMessage());
        return new TaskResponse(
                header.taskId(), header.status(), header.progress(), header.stage(),
                result, error, header.createdAt(), header.updatedAt(), readTrace(taskId, header.snapshot()), header.mode(), null, null,
                Workspace.can("task.write") && !header.locked() && Resources.editable(header.creator()));
    }

    private String writeSnapshot(WorkflowSnapshot snapshot) {
        if (snapshot == null) return null;
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("无法保存工作流快照", e);
        }
    }

    private WorkflowTrace readTrace(String taskId, String json) {
        if (json == null) return null;
        WorkflowSnapshot snapshot;
        try {
            snapshot = objectMapper.readValue(json, WorkflowSnapshot.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("无法读取工作流快照", e);
        }
        List<TraceNode> nodes = jdbc.query("""
                SELECT node_key, status, duration_ms, error_code FROM generation_node_executions
                WHERE task_id = ? ORDER BY execution_id
                """, (rs,n) -> new TraceNode(rs.getString("node_key"), rs.getString("status"),
                        rs.getLong("duration_ms"), rs.getString("error_code")), taskId);
        return new WorkflowTrace(snapshot, nodes);
    }

    public TaskPage listTasks(TaskStatus status, String productId, String keyword, int page, int pageSize) {
        String filter = " WHERE t.space_id=? AND (? IS NULL OR t.space_department=?) AND (? OR t.creator_id=?)"
                + " AND (? IS NULL OR t.status = ?)"
                + " AND (? IS NULL OR t.product_id = ?)"
                + " AND (? IS NULL OR t.task_id LIKE CONCAT('%', ?, '%') OR p.name LIKE CONCAT('%', ?, '%'))";
        List<TaskListItem> items = jdbc.query("""
                SELECT t.task_id, t.product_id, p.name AS product_name, p.is_demo, t.mode, t.status,
                       t.campaign_id, c.name AS campaign_name, t.progress, t.stage, t.error_code,
                       t.created_at, t.updated_at, t.creator_id,
                """ + Resources.TASK_LOCKED + """
                AS content_locked FROM generation_tasks t LEFT JOIN products p ON p.product_id = t.product_id
                LEFT JOIN marketing_campaigns c ON c.campaign_id = t.campaign_id
                """ + filter + " ORDER BY t.created_at DESC, t.task_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> new TaskListItem(rs.getString("task_id"), rs.getString("product_id"),
                        rs.getString("product_name"), rs.getBoolean("is_demo"),
                        rs.getString("campaign_id"), rs.getString("campaign_name"),
                        GenerationMode.valueOf(rs.getString("mode")), TaskStatus.valueOf(rs.getString("status")),
                        rs.getInt("progress"), rs.getString("stage"), rs.getString("error_code"),
                        fromDatabaseTime(rs.getObject("created_at", LocalDateTime.class)),
                        fromDatabaseTime(rs.getObject("updated_at", LocalDateTime.class)),
                        Workspace.can("task.write") && !rs.getBoolean("content_locked") && Resources.editable(rs.getString("creator_id"))),
                Workspace.key(), Workspace.limit(), Workspace.limit(), !Workspace.ownTasksOnly(), Workspace.user(),
                status == null ? null : status.name(), status == null ? null : status.name(),
                productId, productId, keyword, keyword, keyword,
                pageSize, (long) (page - 1) * pageSize);
        Long total = jdbc.queryForObject("""
                SELECT COUNT(*) FROM generation_tasks t LEFT JOIN products p ON p.product_id = t.product_id
                LEFT JOIN marketing_campaigns c ON c.campaign_id = t.campaign_id
                """ + filter, Long.class, Workspace.key(), Workspace.limit(), Workspace.limit(), !Workspace.ownTasksOnly(), Workspace.user(), status == null ? null : status.name(),
                status == null ? null : status.name(), productId, productId, keyword, keyword, keyword);
        return new TaskPage(items, page, pageSize, total == null ? 0 : total);
    }

    private String writeHashtags(List<String> hashtags) {
        try {
            return objectMapper.writeValueAsString(hashtags);
        } catch (Exception exception) {
            throw new IllegalStateException("无法保存生成标签", exception);
        }
    }

    private String writeMetadata(List<String> factIds, String workflowVersion) {
        try {
            return objectMapper.writeValueAsString(java.util.Map.of(
                    "factIds", factIds == null ? List.of() : factIds,
                    "workflowVersion", workflowVersion == null ? "copy-v1" : workflowVersion));
        } catch (Exception exception) {
            throw new IllegalStateException("无法保存生成元数据", exception);
        }
    }

    private List<String> readHashtags(String value) {
        try {
            return objectMapper.readValue(value, HASHTAGS_TYPE);
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取生成标签", exception);
        }
    }

    private static LocalDateTime toDatabaseTime(OffsetDateTime value) {
        return value.atZoneSameInstant(APP_ZONE).toLocalDateTime();
    }

    private static OffsetDateTime fromDatabaseTime(LocalDateTime value) {
        return value.atZone(APP_ZONE).toOffsetDateTime();
    }

    private record TaskHeader(
            String taskId,
            TaskStatus status,
            int progress,
            String stage,
            String errorCode,
            String errorMessage,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            String snapshot, GenerationMode mode, String creator,boolean locked) {}
}
