package com.marketing.businessapi.generation.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.GenerationModels.Candidate;
import com.marketing.businessapi.generation.GenerationModels.GenerationResult;
import com.marketing.businessapi.generation.GenerationModels.QualityCheck;
import com.marketing.businessapi.generation.GenerationModels.TaskError;
import com.marketing.businessapi.generation.GenerationModels.TaskResponse;
import com.marketing.businessapi.generation.GenerationModels.TaskStatus;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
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
    public void save(TaskResponse task, String productId, String mode, String copyTone,
            String imageRatio, String requirements) {
        jdbc.update("""
                INSERT INTO generation_tasks
                    (task_id, product_id, mode, copy_tone, image_ratio, requirements,
                     status, progress, stage, error_code, error_message, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                task.taskId(),
                productId,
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

    public TaskResponse findById(String taskId) {
        List<TaskHeader> headers = jdbc.query("""
                SELECT task_id, status, progress, stage, error_code, error_message, created_at, updated_at
                FROM generation_tasks
                WHERE task_id = ?
                """,
                (rs, rowNum) -> new TaskHeader(
                        rs.getString("task_id"),
                        TaskStatus.valueOf(rs.getString("status")),
                        rs.getInt("progress"),
                        rs.getString("stage"),
                        rs.getString("error_code"),
                        rs.getString("error_message"),
                        fromDatabaseTime(rs.getObject("created_at", LocalDateTime.class)),
                        fromDatabaseTime(rs.getObject("updated_at", LocalDateTime.class))),
                taskId);
        if (headers.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "生成任务不存在");
        }
        TaskHeader header = headers.get(0);
        List<Candidate> candidates = jdbc.query("""
                SELECT candidate_id, copy_title, copy_body, hashtags, image_url
                FROM generation_candidates
                WHERE task_id = ?
                ORDER BY sort_order, candidate_id
                """,
                (rs, rowNum) -> new Candidate(
                        rs.getString("candidate_id"),
                        rs.getString("copy_title"),
                        rs.getString("copy_body"),
                        readHashtags(rs.getString("hashtags")),
                        rs.getString("image_url")),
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
                result, error, header.createdAt(), header.updatedAt());
    }

    private String writeHashtags(List<String> hashtags) {
        try {
            return objectMapper.writeValueAsString(hashtags);
        } catch (Exception exception) {
            throw new IllegalStateException("无法保存生成标签", exception);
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
            OffsetDateTime updatedAt) {}
}
