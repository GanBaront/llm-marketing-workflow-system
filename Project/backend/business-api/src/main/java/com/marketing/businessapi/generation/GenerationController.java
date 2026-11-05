package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class GenerationController {
    private final GenerationService service;
    public GenerationController(GenerationService service) { this.service = service; }

    @GetMapping("/products")
    public ProductPage products(@RequestParam(defaultValue = "active") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        if (!"active".equals(status)) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持查询可用商品");
        return service.listProducts(page, pageSize);
    }

    @PostMapping("/generation-tasks")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CreateTaskResponse create(@Valid @RequestBody CreateTaskRequest request) {
        return service.createTask(request);
    }

    @GetMapping("/generation-tasks/{taskId}")
    public TaskResponse task(@PathVariable String taskId) { return service.getTask(taskId); }

    @GetMapping("/generation-tasks")
    public TaskPage tasks(@RequestParam(defaultValue = "ALL") String status,
            @RequestParam(required = false) String productId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.listTasks(status, productId, keyword, page, pageSize);
    }
}
