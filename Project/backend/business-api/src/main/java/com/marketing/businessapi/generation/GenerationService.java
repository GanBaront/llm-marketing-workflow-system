package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class GenerationService {
    private static final List<ProductSummary> PRODUCTS = List.of(
            new ProductSummary("prd_tea_001", "晨光森林·冷萃乌龙茶", "晨光森林", null, "DEMO"),
            new ProductSummary("prd_tea_002", "山野集·蜂蜜柚子茶", "山野集", null, "DEMO"));
    private final ConcurrentHashMap<String, TaskResponse> tasks = new ConcurrentHashMap<>();

    public ProductPage listProducts(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
        int start = Math.min((page - 1) * pageSize, PRODUCTS.size());
        int end = Math.min(start + pageSize, PRODUCTS.size());
        return new ProductPage(PRODUCTS.subList(start, end), page, pageSize, PRODUCTS.size());
    }

    public CreateTaskResponse createTask(CreateTaskRequest request) {
        if (PRODUCTS.stream().noneMatch(product -> product.id().equals(request.productId()))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商品不存在或不可用");
        }
        String id = "gen_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        OffsetDateTime now = OffsetDateTime.now();
        GenerationResult result = new GenerationResult(List.of(
                new Candidate("candidate_01", "把夏天，泡得清爽一点", "精选高山乌龙茶叶，经过低温慢萃，茶香清透，入口回甘。", List.of("夏日清爽计划", "认真喝好茶"), null)),
                List.of(new QualityCheck("商品事实检查", true, "演示数据，真实校验待 AI 服务接入")));
        tasks.put(id, new TaskResponse(id, TaskStatus.SUCCEEDED, 100, "COMPLETED", result, null, now, now));
        return new CreateTaskResponse(id, TaskStatus.SUCCEEDED, now);
    }

    public TaskResponse getTask(String id) {
        TaskResponse task = tasks.get(id);
        if (task == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "生成任务不存在");
        return task;
    }
}
