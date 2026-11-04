package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import com.marketing.businessapi.generation.repository.ProductRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

@Service
public class GenerationService {
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    private final ProductRepository products;
    private final GenerationTaskRepository tasks;

    public GenerationService(ProductRepository products, GenerationTaskRepository tasks) {
        this.products = products;
        this.tasks = tasks;
    }

    public ProductPage listProducts(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
        return products.listActive(page, pageSize);
    }

    public CreateTaskResponse createTask(CreateTaskRequest request) {
        if (!products.existsActive(request.productId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商品不存在或不可用");
        }
        String id = "gen_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        OffsetDateTime now = OffsetDateTime.now(APP_ZONE);
        GenerationResult result = new GenerationResult(List.of(
                new Candidate("candidate_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                        "把夏天，泡得清爽一点", "精选高山乌龙茶叶，经过低温慢萃，茶香清透，入口回甘。",
                        List.of("夏日清爽计划", "认真喝好茶"), null)),
                List.of(new QualityCheck("商品事实检查", true, "演示数据，真实校验待 AI 服务接入")));
        TaskResponse task = new TaskResponse(id, TaskStatus.SUCCEEDED, 100, "COMPLETED", result, null, now, now);
        tasks.save(task, request.productId(), request.mode().name(), request.copyTone().name(),
                request.imageRatio().name(), request.requirements());
        return new CreateTaskResponse(id, TaskStatus.SUCCEEDED, now);
    }

    public TaskResponse getTask(String id) {
        return tasks.findById(id);
    }
}
