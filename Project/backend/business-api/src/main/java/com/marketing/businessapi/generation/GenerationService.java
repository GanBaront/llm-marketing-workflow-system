/*
 * 文件职责：文案生成任务的业务服务层，负责任务创建、查询列表与异步执行文案生成工作流。
 * 主要内容：用信号量与线程池（24 并发）控制任务数量，组装商品/活动/已发布知识上下文后调用 AiOrchestratorClient 生成文案并落库，应用启动时将遗留 PROCESSING 任务标记失败。
 */
package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import com.marketing.businessapi.generation.repository.ProductRepository;
import com.marketing.businessapi.campaign.repository.CampaignRepository;
import com.marketing.businessapi.knowledge.KnowledgeRetrieval;
import java.util.List;
import java.util.Arrays;
import java.util.regex.Pattern;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;

@Service
public class GenerationService {
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern WORKBENCH_BRIEF = Pattern.compile("^按平台分别写一段文案并标出平台名（([^（）\\n]+)）。");
    private static final String FEATURE_UNAVAILABLE = "FEATURE_NOT_AVAILABLE:当前版本仅支持仅生成文案。";
    private final ProductRepository products;
    private final GenerationTaskRepository tasks;
    private final AiOrchestratorClient orchestrator;
    private final CampaignRepository campaigns;
    private final ThreadPoolExecutor executor;
    private final KnowledgeRetrieval knowledge;
    private final Semaphore taskSlots = new Semaphore(24);

    public GenerationService(ProductRepository products, GenerationTaskRepository tasks,
            AiOrchestratorClient orchestrator, CampaignRepository campaigns, KnowledgeRetrieval knowledge,
            ThreadPoolExecutor generationTaskExecutor) {
        this.products = products;
        this.tasks = tasks;
        this.orchestrator = orchestrator;
        this.campaigns = campaigns;
        this.knowledge = knowledge;
        this.executor = generationTaskExecutor;
    }

    public ProductPage listProducts(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
        return products.listActive(page, pageSize);
    }

    public CreateTaskResponse createTask(CreateTaskRequest request) {
        if (request.mode() != GenerationMode.TEXT_ONLY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FEATURE_UNAVAILABLE);
        }
        if (!products.existsActive(request.productId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "商品不存在或不可用");
        }
        if (request.campaignId() != null && !request.campaignId().isBlank()
                && !campaigns.isUsableForGeneration(request.campaignId(), request.productId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "活动不存在、已归档/完成，或与所选商品不匹配。");
        }
        if (!taskSlots.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "生成任务较多，请稍后重试。");
        }

        String id = "gen_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        OffsetDateTime now = OffsetDateTime.now(APP_ZONE);
        TaskResponse queued = new TaskResponse(id, TaskStatus.QUEUED, 0, "QUEUED", null, null, now, now, null);
        boolean submitted = false;
        try {
            tasks.save(queued, request.productId(), clean(request.campaignId()), request.mode().name(), request.copyTone().name(),
                    request.imageRatio().name(), request.requirements());
            executor.execute(() -> runTask(id, request));
            submitted = true;
            return new CreateTaskResponse(id, TaskStatus.QUEUED, now);
        } catch (RejectedExecutionException exception) {
            tasks.failTask(id, "TASK_QUEUE_FULL", "生成任务较多，请稍后重试。");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "生成任务较多，请稍后重试。");
        } finally {
            if (!submitted) taskSlots.release();
        }
    }

    public TaskResponse getTask(String id) {
        return tasks.findById(id);
    }

    public TaskPage listTasks(String status, String productId, String keyword, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
        TaskStatus taskStatus = null;
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            try {
                taskStatus = TaskStatus.valueOf(status.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务状态参数无效");
            }
        }
        return tasks.listTasks(taskStatus, clean(productId), clean(keyword), page, pageSize);
    }

    private void runTask(String taskId, CreateTaskRequest request) {
        try {
            tasks.markProcessing(taskId, 10, "正在准备已确认的商品资料");
            GenerationProductContext product = products.findGenerationContext(request.productId());
            if (product == null) {
                tasks.failTask(taskId, "PRODUCT_UNAVAILABLE", "商品不存在或已停用，请重新选择商品。");
                return;
            }
            if (product.confirmedFacts().stream().anyMatch(fact -> fact.value().length() > 2000)) {
                tasks.failTask(taskId, "PRODUCT_FACT_TOO_LONG", "已确认商品资料过长，请整理后重试。");
                return;
            }
            CampaignPromptContext campaign = null;
            if (request.campaignId() != null && !request.campaignId().isBlank()) {
                if (!campaigns.isUsableForGeneration(request.campaignId(), request.productId())) {
                    tasks.failTask(taskId, "CAMPAIGN_UNAVAILABLE", "活动资料不可用，请重新选择活动。");
                    return;
                }
                campaign = campaigns.findPromptContext(request.campaignId());
                if (campaign == null) {
                    tasks.failTask(taskId, "CAMPAIGN_UNAVAILABLE", "活动资料不可用，请重新选择活动。");
                    return;
                }
            }
            tasks.markProcessing(taskId, 35, "正在执行文案生成工作流");
            var channels = campaign == null ? workbenchChannels(request.requirements()) : campaign.channels();
            var documents = knowledge.select(product.id(), product.category(), channels);
            AiCopyResponse result = orchestrator.generateCopy(taskId, product, campaign, request, documents);
            tasks.completeTask(taskId, result);
        } catch (AiOrchestratorException exception) {
            tasks.failTask(taskId, exception.errorCode(), exception.getMessage());
        } catch (Exception exception) {
            tasks.failTask(taskId, "GENERATION_FAILED", "生成流程暂时失败，请稍后重试。");
        } finally {
            taskSlots.release();
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void markTasksInterruptedByRestart() {
        tasks.failTasksLeftProcessingAfterRestart();
    }

    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private static List<String> workbenchChannels(String requirements) {
        var brief = WORKBENCH_BRIEF.matcher(requirements == null ? "" : requirements);
        return brief.find() ? Arrays.stream(brief.group(1).split("、")).distinct().toList() : List.of();
    }
}
