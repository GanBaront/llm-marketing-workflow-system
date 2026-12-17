/*
 * 文件职责：图片生成任务的持久化组件，管理出图确认稿、原图读取、生成结果落盘与任务状态流转。
 * 主要内容：创建任务时校验用途/标题/卖点/特写框等输入并保存 Brief，读取 marketing_assets 素材作为原图，生成的图片写入存储目录并登记到 marketing_assets 与 generation_image_outputs 表，支持失败任务一次性补图。
 */
package com.marketing.businessapi.generation.image;

import com.marketing.businessapi.workspace.Workspace;

import com.marketing.businessapi.materials.ImageFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ProductImages.*;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class ImageTaskStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final GenerationTaskRepository tasks;
    private final Path materials;

    public ImageTaskStore(JdbcTemplate jdbc, ObjectMapper json,
            GenerationTaskRepository tasks, @Value("${app.storage-dir:./storage}") String storage) {
        this.jdbc = jdbc;
        this.json = json;
        this.tasks = tasks;
        this.materials = Path.of(storage).toAbsolutePath().normalize().resolve("materials");
    }

    @Transactional
    public CreateTaskResponse create(CreateTaskRequest request) {
        return create(request, null);
    }

    @Transactional
    public CreateTaskResponse create(CreateTaskRequest request, UUID project) {
        String productId = request.productId();
        String productName = productName(productId);
        if (request.campaignId() != null && !request.campaignId().isBlank()) throw invalid("商品详情图从商品工作台独立创建。");
        if (request.referenceAssetId() == null || request.referenceAssetId().isBlank()) throw invalid("请选择商品原图。");
        source(productId, request.referenceAssetId());
        var inputs = request.imageShots();
        if (inputs == null || inputs.isEmpty() || inputs.size() > Role.values().length)
            throw invalid("请规划 1 至 " + Role.values().length + " 张图片。");
        List<Shot> shots = new ArrayList<>();
        for (ShotInput input : inputs) {
            if (input == null || input.role() == null) throw invalid("请为每张图片选择用途。");
            int position = shots.size() + 1;
            if (shots.stream().anyMatch(shot -> shot.role() == input.role()))
                throw invalid("每种用途只能生成一张图片，请调整第 " + position + " 张。");
            String title = input.title() == null ? "" : input.title().trim();
            if (title.length() > 80) throw invalid("第 " + position + " 张图片的标题不能超过 80 字。");
            String text = limit(input.text(), 160, "第 " + position + " 张图片的图中文字不能超过 160 字。");
            String composition = limit(input.composition(), 200, "第 " + position + " 张图片的构图要求不能超过 200 字。");
            shots.add(new Shot(input.role(), title, text, facts(productId, input.confirmedFactIds()), composition,
                    focus(input.role(), input.focus(), position)));
        }
        var brief = new Brief(productId, productName, request.referenceAssetId(), fileUrl(request.referenceAssetId()),
                limit(request.imageDescription(), 1000, "商品描述不能超过 1000 字。"), List.copyOf(shots));
        String id = com.marketing.businessapi.workflow.WorkflowPreview.taskId(project);
        var now = OffsetDateTime.now();
        tasks.save(new TaskResponse(id, TaskStatus.QUEUED, 0, "等待出图", null, null, now, now, null),
                productId, null, "IMAGE_ONLY", request.copyTone().name(), request.imageRatio().name(), null);
        try {
            jdbc.update("INSERT INTO generation_image_inputs(task_id, reference_asset_id, brief) VALUES(?,?,?)",
                    id, brief.referenceAssetId(), json.writeValueAsString(brief));
        } catch (JsonProcessingException e) { throw new IllegalStateException("无法保存出图确认稿", e); }
        return new CreateTaskResponse(id, TaskStatus.QUEUED, now);
    }

    public String productName(String productId) {
        var names = jdbc.queryForList("SELECT name FROM products WHERE product_id=? AND space_id=? AND (? IS NULL OR space_department=?) AND status='ACTIVE'", String.class, productId, Workspace.key(),Workspace.limit(),Workspace.limit());
        if (names.isEmpty()) throw invalid("请选择启用的商品。");
        return names.get(0);
    }

    /** The product's short, human-confirmed facts the analysis may rely on when the caller does not choose any. */
    public List<String> confirmedFactIds(String productId) {
        return jdbc.queryForList("""
                SELECT CAST(fact_id AS CHAR) FROM product_facts WHERE product_id=? AND is_confirmed=1
                  AND source_type='USER_CONFIRMED' AND CHAR_LENGTH(fact_name)+CHAR_LENGTH(fact_value)<=150
                ORDER BY fact_id LIMIT 6
                """, String.class, productId);
    }

    /** Resolves fact ids against the product's human-confirmed facts; an empty list is allowed. */
    public List<ConfirmedFact> facts(String productId, List<String> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        if (ids.size() > 6 || ids.stream().distinct().count() != ids.size())
            throw invalid("每张图片最多选择 6 条不同的已确认卖点。");
        List<ConfirmedFact> facts = new ArrayList<>();
        for (String id : ids) {
            if (id == null || id.isBlank()) throw invalid("卖点标识无效，请重新确认。");
            var match = jdbc.query("""
                    SELECT fact_name, fact_value FROM product_facts WHERE product_id=? AND CAST(fact_id AS CHAR)=?
                    AND is_confirmed=1 AND source_type='USER_CONFIRMED'
                    """, (row, n) -> new ConfirmedFact(id, row.getString(1), row.getString(2)), productId, id);
            if (match.isEmpty()) throw invalid("所选卖点已变更或不属于这个商品，请重新确认。");
            var fact = match.get(0);
            if (fact.name().length() + fact.value().length() > 150) throw invalid("单条卖点超过 150 字，请选择适合图片的简短事实。");
            facts.add(fact);
        }
        return List.copyOf(facts);
    }

    /** The framed part of a close-up module, checked to be a usable part of the photo; other modules never carry one. */
    public Focus focus(Role role, Focus focus, int position) {
        if (focus == null || !role.closeup) return null;
        var box = focus.box();
        boolean usable = box != null && box.size() == 4
                && box.stream().allMatch(v -> v != null && v >= 0 && v <= ProductImages.MAX_FOCUS)
                && box.get(2) - box.get(0) >= 60 && box.get(3) - box.get(1) >= 60
                && (long) (box.get(2) - box.get(0)) * (box.get(3) - box.get(1)) <= 600_000;
        String subject = focus.subject() == null ? "" : focus.subject().trim();
        if (!usable || subject.isEmpty() || subject.length() > 40)
            throw invalid("第 " + position + " 张图片的特写部位无效，请重新 AI 分析，或改用整图。");
        return new Focus(List.copyOf(box), subject);
    }

    public Input input(String taskId) {
        var rows = jdbc.query("SELECT brief, retry_count FROM generation_image_inputs WHERE task_id=?", (rs, n) -> {
            try { return new Input(json.readValue(rs.getString(1), Brief.class), rs.getInt(2)); }
            catch (JsonProcessingException e) { throw new IllegalStateException("出图确认稿无法读取", e); }
        }, taskId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到该图片任务。");
        return rows.get(0);
    }

    public record Input(Brief brief, int retryCount) {}
    private record Source(Path path, String mime) {}

    private Source source(String productId, String referenceId) {
        var files = jdbc.query("""
                SELECT file_path, mime_type FROM marketing_assets
                WHERE asset_id=? AND product_id=? AND space_id=? AND (status='ACTIVE' OR (status='WORKFLOW_INPUT' AND (creator_id=? OR (? AND (? IS NULL OR space_department=?))))) AND media_type='IMAGE'
                """, (rs, n) -> new Source(materials.resolve(rs.getString(1)).normalize(), rs.getString(2)), referenceId, productId, Workspace.key(), Workspace.user(), Workspace.manager(),Workspace.limit(),Workspace.limit());
        if (files.isEmpty()) throw invalid("原图必须是当前商品已关联、已启用的图片素材。");
        var src = files.get(0);
        if (!src.path().startsWith(materials) || !Files.isRegularFile(src.path())) throw invalid("原图文件已不可用，请重新上传。");
        return src;
    }

    public Reference reference(String productId, String referenceId) {
        var src = source(productId, referenceId);
        try {
            long size = Files.size(src.path());
            if (size <= 0 || size > 10 * 1024 * 1024) throw invalid("原图大小无效，请重新上传。");
            return new Reference(src.mime(), Files.readAllBytes(src.path()));
        } catch (IOException e) { throw invalid("原图文件读取失败。"); }
    }

    public List<Output> outputs(String taskId) {
        return jdbc.query("""
                SELECT image_role,asset_id,model,duration_ms,width_px,height_px FROM generation_image_outputs
                WHERE task_id=? ORDER BY CASE image_role WHEN 'MAIN' THEN 0 ELSE 1 END
                """, (rs, n) -> new Output(Role.valueOf(rs.getString(1)), rs.getString(2), fileUrl(rs.getString(2)),
                rs.getString(3), rs.getLong(4), rs.getInt(5), rs.getInt(6)), taskId);
    }

    @Transactional
    public void saveOutput(String id, Brief brief, Role role, Rendered output, long millis) {
        if (jdbc.queryForList("SELECT task_id FROM generation_tasks WHERE task_id=? AND status='PROCESSING' FOR UPDATE",
                String.class, id).isEmpty()) throw invalid("任务已取消或删除");
        String caption = brief.shotsOrEmpty().stream().filter(shot -> shot.role() == role).map(Shot::title)
                .findFirst().orElse(role.label);
        String asset = writeAsset(brief.productId(), caption + " · " + role.label, output.jpeg(), id.startsWith("wf_"));
        jdbc.update("""
                INSERT INTO generation_image_outputs(task_id,image_role,asset_id,model,duration_ms,width_px,height_px)
                VALUES(?,?,?,?,?,?,?)
                """, id, role.name(), asset, output.model(), millis, output.width(), output.height());
    }

    @Transactional
    public String saveReplica(Role role, Rendered output) {
        String id = "gen_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String title = role == Role.MAIN ? "参考样式主图" : "参考样式详情图";
        String asset = writeAsset(null, title, output);
        var candidate = new Candidate(id + "_image", title, "", List.of(), fileUrl(asset), null);
        var result = new GenerationResult(List.of(candidate), List.of());
        var now = OffsetDateTime.now();
        tasks.save(new TaskResponse(id, TaskStatus.SUCCEEDED, 100, "1 张图片已保存", result, null, now, now, null),
                null, null, "REMIX", "NONE", "AUTO", null);
        return id;
    }

    public record ToolOutput(String title, String base64, boolean png, String description) {}

    @Transactional
    public void completeTool(String id, List<ToolOutput> outputs) {
        int changed = jdbc.update("UPDATE generation_tasks SET status='SUCCEEDED',progress=100,stage=? WHERE task_id=? AND status='PROCESSING'",
                outputs.size() + " 张图片已保存", id);
        if (changed != 1) throw new IllegalStateException("任务状态已变更");
        String productId = jdbc.queryForObject("SELECT product_id FROM generation_tasks WHERE task_id=?", String.class, id);
        int index = 0;
        for (ToolOutput output : outputs) {
            byte[] bytes = java.util.Base64.getDecoder().decode(output.base64());
            if (bytes.length == 0) throw new IllegalArgumentException("生成图片为空");
            String asset = writeAsset(productId, output.title(), bytes, id.startsWith("wf_"));
            jdbc.update("""
                    INSERT INTO generation_candidates(candidate_id,task_id,sort_order,copy_title,copy_body,hashtags,image_url)
                    VALUES(?,?,?,?,?,JSON_ARRAY(),?)
                    """, id + "_" + ++index, id, index, output.title(), output.description(), fileUrl(asset));
        }
    }

    private String writeAsset(String productId, String title, Rendered output) {
        return writeAsset(productId, title, output.jpeg(), false);
    }

    private String writeAsset(String productId, String title, byte[] bytes, boolean preview) {
        var format = ImageFormat.detect(bytes);
        if (format == null) throw new IllegalArgumentException("无法识别生成图片格式");
        String asset = "ast_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        Path target = materials.resolve(asset + "." + format.extension());
        jdbc.update("""
                INSERT INTO marketing_assets(space_id,space_department,creator_id,asset_id,name,media_type,mime_type,file_path,file_size,tags,product_id,status)
                VALUES(?,?,?,?,?,'IMAGE',?,?,?,JSON_ARRAY('AI生成'),?,?)
                """, Workspace.key(), Workspace.department(), Workspace.user(), asset, title, format.mime(), target.getFileName().toString(), bytes.length, productId, preview ? "WORKFLOW_PREVIEW" : "ACTIVE");
        try {
            Files.createDirectories(materials);
            Files.createFile(target);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        try { Files.deleteIfExists(target); }
                        catch (IOException e) { throw new UncheckedIOException(e); }
                    }
                }
            });
            Files.write(target, bytes, StandardOpenOption.WRITE);
        } catch (IOException e) { throw new UncheckedIOException("生成图保存失败", e); }
        return asset;
    }

    @Transactional
    public CreateTaskResponse enqueueRetry(String id) {
        int updated = jdbc.update("""
                UPDATE generation_tasks t JOIN generation_image_inputs i ON i.task_id=t.task_id
                SET t.status='QUEUED',t.progress=0,t.stage='等待补图',t.error_code=NULL,t.error_message=NULL,
                    i.retry_count=i.retry_count+1
                WHERE t.task_id=? AND t.status='FAILED' AND i.retry_count=0
                """, id);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "仅可对失败的图片任务补图一次。");
        return new CreateTaskResponse(id, TaskStatus.QUEUED, OffsetDateTime.now());
    }

    public void finish(String id, int expected) {
        int changed = jdbc.update("""
                UPDATE generation_tasks SET status='SUCCEEDED', progress=100, stage=? WHERE task_id=? AND status='PROCESSING'
                AND (SELECT COUNT(*) FROM generation_image_outputs WHERE task_id=?)=?
                """, expected + " 张图片已保存", id, id, expected);
        if (changed != 1) throw new IllegalStateException("图片尚未齐全");
    }

    @Transactional
    public void rejectSubmission(String id, boolean retry) {
        tasks.failTask(id, "TASK_QUEUE_FULL", "生成队列已满，请稍后重试。");
        if (retry) jdbc.update("UPDATE generation_image_inputs SET retry_count=0 WHERE task_id=?", id);
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
    private static String fileUrl(String id) { return "/api/v1/materials/" + id + "/file"; }
    private static String limit(String value, int max, String message) {
        if (value != null && value.length() > max) throw invalid(message);
        return value == null ? "" : value.trim();
    }
}
