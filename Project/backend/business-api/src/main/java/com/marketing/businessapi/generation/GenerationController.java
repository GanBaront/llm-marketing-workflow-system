/*
 * 文件职责：内容生成模块的 REST 控制器，提供可用商品查询、生成任务的创建/详情/列表、图片重试与商品图分析接口。
 * 主要内容：按任务模式分发——TEXT_ONLY 委托 GenerationService、IMAGE_ONLY 委托 ImageTaskService（图文协同暂未开放），并支持对失败图片任务重新生成。
 */
package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ImageTaskService;
import com.marketing.businessapi.generation.image.ProductImages;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class GenerationController {
    private final GenerationService service;
    private final ImageTaskService images;
    public GenerationController(GenerationService service, ImageTaskService images) {
        this.service = service;
        this.images = images;
    }

    @GetMapping("/products")
    public ProductPage products(@RequestParam(defaultValue = "active") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        if (!"active".equals(status)) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持查询可用商品");
        return service.listProducts(page, pageSize);
    }

    @PostMapping("/generation-tasks")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CreateTaskResponse create(@Valid @RequestBody CreateTaskRequest request, @RequestParam(required=false) java.util.UUID workflowProject) {
        if (request.mode() == GenerationMode.IMAGE_ONLY) return workflowProject == null ? images.create(request) : images.createPreview(request, workflowProject);
        if (request.mode() == GenerationMode.TEXT_AND_IMAGE)
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "FEATURE_NOT_AVAILABLE:图文协同生成尚未开放。");
        return service.createTask(request);
    }

    @GetMapping("/generation-tasks/{taskId}")
    public TaskResponse task(@PathVariable String taskId) {
        TaskResponse task = service.getTask(taskId);
        return task.mode() == GenerationMode.IMAGE_ONLY ? images.withImages(task) : task;
    }

    @PostMapping("/generation-tasks/{taskId}/retry-images")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CreateTaskResponse retry(@PathVariable String taskId) { return images.retry(taskId); }

    @PostMapping("/product-images/analysis")
    public ProductImages.Plan analyze(@RequestBody ProductImages.Draft draft) { return images.analyze(draft); }

    @GetMapping("/generation-tasks")
    public TaskPage tasks(@RequestParam(defaultValue = "ALL") String status,
            @RequestParam(required = false) String productId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.listTasks(status, productId, keyword, page, pageSize);
    }
}
