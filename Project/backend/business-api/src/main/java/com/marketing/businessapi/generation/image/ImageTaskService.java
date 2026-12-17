/*
 * 文件职责：商品详情图（IMAGE_ONLY）生成任务的业务服务层，负责任务创建、重试与异步逐张出图。
 * 主要内容：复用生成线程池逐 shot 调用 ImageOrchestratorClient 渲染并保存成功图片、遇不可重试错误提前中止；analyze() 调用视觉模型分析原图生成出图方案，withImages() 将已保存图片装配进任务响应。
 */
package com.marketing.businessapi.generation.image;

import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ProductImages.*;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Service
public class ImageTaskService {
    private final ImageTaskStore store;
    private final ImageOrchestratorClient ai;
    private final GenerationTaskRepository tasks;
    private final ThreadPoolExecutor executor;

    public ImageTaskService(ImageTaskStore store, ImageOrchestratorClient ai,
            GenerationTaskRepository tasks, ThreadPoolExecutor executor) {
        this.store = store;
        this.ai = ai;
        this.tasks = tasks;
        this.executor = executor;
    }

    public CreateTaskResponse create(CreateTaskRequest request) { return submit(store.create(request), false); }
    public CreateTaskResponse createPreview(CreateTaskRequest request, java.util.UUID project) {
        return submit(store.create(request, project), false);
    }
    public CreateTaskResponse retry(String id) { return submit(store.enqueueRetry(id), true); }

    private CreateTaskResponse submit(CreateTaskResponse queued, boolean retry) {
        try { executor.execute(() -> renderMissing(queued.taskId())); }
        catch (RejectedExecutionException e) {
            store.rejectSubmission(queued.taskId(), retry);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "生成队列已满，请稍后重试。");
        }
        return queued;
    }

    void renderMissing(String id) {
        try {
            tasks.markProcessing(id, 10, "正在读取商品原图");
            Brief brief = store.input(id).brief();
            Reference reference = store.reference(brief.productId(), brief.referenceAssetId());
            var ready = store.outputs(id).stream().map(Output::role).toList();
            List<Shot> shots = brief.shotsOrEmpty();
            AiOrchestratorException failure = null;
            for (int index = 0; index < shots.size(); index++) {
                Shot shot = shots.get(index);
                if (ready.contains(shot.role())) continue;
                tasks.markProcessing(id, (int) (10 + Math.round(85.0 * index / shots.size())),
                        "正在生成第 " + (index + 1) + "/" + shots.size() + " 张 · " + shot.role().label);
                long start = System.nanoTime();
                try {
                    Rendered image = ai.render(brief, reference, shot);
                    store.saveOutput(id, brief, shot.role(), image, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
                } catch (AiOrchestratorException e) {
                    failure = e;
                    if (List.of("IMAGE_MODEL_NOT_CONFIGURED", "DASHSCOPE_INVALID_API_KEY", "DASHSCOPE_ACCESS_DENIED",
                            "DASHSCOPE_RATE_LIMIT", "DASHSCOPE_UNAVAILABLE",
                            "AI_SERVICE_NOT_CONFIGURED", "IMAGE_FONT_UNAVAILABLE", "IMAGE_SERVICE_UNAVAILABLE").contains(e.errorCode())) break;
                }
            }
            if (failure == null) store.finish(id, shots.size());
            else {
                String status = store.outputs(id).isEmpty() ? "" : "已保留成功的图片。";
                tasks.failTask(id, failure.errorCode(), status + failure.getMessage());
            }
        } catch (ResponseStatusException e) {
            tasks.failTask(id, "IMAGE_REFERENCE_UNAVAILABLE", "原图已停用、已解除商品关联或文件不可读。");
        } catch (RuntimeException e) {
            tasks.failTask(id, "IMAGE_TASK_FAILED", "图片生成或保存失败，已保存的图片可在本任务中查看。");
        }
    }

    public TaskResponse withImages(TaskResponse task) {
        var input = store.input(task.taskId());
        var order = input.brief().shotsOrEmpty().stream().map(Shot::role).toList();
        // Follow the confirmed plan; images of tasks planned before this order keep their stored order.
        var images = store.outputs(task.taskId()).stream()
                .sorted(Comparator.comparingInt(image -> order.contains(image.role()) ? order.indexOf(image.role()) : order.size()))
                .toList();
        var candidates = images.isEmpty() ? List.<Candidate>of() : List.of(new Candidate(
                task.taskId() + "_images", "", "", List.of(), null, images));
        var checks = images.stream().map(image -> new QualityCheck(image.role().label + "尺寸与文件",
                true, image.width() + " × " + image.height() + "，已保存到素材库。")).toList();
        var result = images.isEmpty() ? null : new GenerationResult(candidates, checks);
        return new TaskResponse(task.taskId(), task.status(), task.progress(), task.stage(), result,
                task.error(), task.createdAt(), task.updatedAt(), null, task.mode(), input.brief(), input.retryCount(), task.editable());
    }

    public Plan analyze(Draft draft) {
        if (draft.productId() == null || draft.referenceAssetId() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择商品和原图。");
        if (draft.description() != null && draft.description().length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "商品描述不能超过 500 字，AI 分析前请先精简。");
        var source = store.reference(draft.productId(), draft.referenceAssetId());
        var facts = store.facts(draft.productId(), draft.confirmedFactIds() == null ? store.confirmedFactIds(draft.productId()) : draft.confirmedFactIds());
        List<Role> roles = draft.roles() == null ? List.of() : draft.roles();
        if (roles.stream().anyMatch(Objects::isNull) || roles.stream().distinct().count() != roles.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每个模块只能选择一次，请重新选择要生成的模块。");
        try {
            var plan = ai.analyze(source, store.productName(draft.productId()), facts, draft.description(), roles);
            var planned = plan.shots() == null ? List.<Role>of() : plan.shots().stream().map(PlanShot::role).toList();
            if (planned.isEmpty() || planned.stream().anyMatch(Objects::isNull)
                    || planned.stream().distinct().count() != planned.size() || !planned.containsAll(roles))
                throw new AiOrchestratorException("VISION_INVALID_OUTPUT", "原图分析未返回所选模块的出图方案，请重试。");
            return plan;
        }
        catch (AiOrchestratorException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage()); }
    }
}
