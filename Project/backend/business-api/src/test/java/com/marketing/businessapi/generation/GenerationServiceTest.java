/*
 * 测试目标：验证 GenerationService 文案任务创建与异步执行的核心逻辑。
 * 覆盖点：纯文本任务入队后调用编排服务并把工作流结果持久化、推进进度；未实现的图片模式在创建任务之前即被拒绝。
 */
package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import com.marketing.businessapi.generation.repository.ProductRepository;
import com.marketing.businessapi.campaign.repository.CampaignRepository;
import com.marketing.businessapi.knowledge.KnowledgeRetrieval;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GenerationServiceTest {
    @Mock ProductRepository products;
    @Mock GenerationTaskRepository tasks;
    @Mock AiOrchestratorClient orchestrator;
    @Mock CampaignRepository campaigns;
    @Mock KnowledgeRetrieval knowledge;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1));

    @AfterEach
    void stopExecutor() {
        executor.shutdownNow();
    }

    @Test
    void queuesTextTaskAndPersistsWorkflowResult() throws Exception {
        GenerationService service = new GenerationService(products, tasks, orchestrator, campaigns, knowledge, executor);
        when(products.existsActive("p1")).thenReturn(true);
        GenerationProductContext product = new GenerationProductContext(
                "p1", "茶", "饮品", "品牌", null, null,
                List.of(new ConfirmedFact("f1", "工艺", "低温萃取")));
        when(products.findGenerationContext("p1")).thenReturn(product);
        AiCopyResponse result = new AiCopyResponse("SUCCEEDED",
                new AiCopyCandidate("清爽茶", "低温萃取，口感清新。", List.of("清爽"), List.of("f1")),
                List.of(new AiQualityCheck("事实引用检查", true, "通过")), List.of(), null, null, "copy-v1", null);
        var guides = List.of(new PublishedKnowledge("k1", "general", 1, "写作指引", null, "先写确认信息"));
        when(knowledge.select("p1", "饮品", List.of("小红书", "拼多多电商"))).thenReturn(guides);
        when(orchestrator.generateCopy(any(), eq(product), any(), any(), eq(guides))).thenReturn(result);

        CreateTaskResponse created = service.createTask(new CreateTaskRequest(
                "p1", null, GenerationMode.TEXT_ONLY, CopyTone.FRESH_NATURAL,
                ImageRatio.SQUARE_1_1, "按平台分别写一段文案并标出平台名（小红书、拼多多电商）。强调茶香"));

        assertEquals(TaskStatus.QUEUED, created.status());
        verify(tasks, org.mockito.Mockito.timeout(2000)).completeTask(eq(created.taskId()), eq(result));
        verify(tasks).markProcessing(created.taskId(), 10, "正在准备已确认的商品资料");
    }

    @Test
    void refusesImageModeBeforeCreatingTask() {
        GenerationService service = new GenerationService(products, tasks, orchestrator, campaigns, knowledge, executor);

        assertThrows(ResponseStatusException.class, () -> service.createTask(new CreateTaskRequest(
                "p1", null, GenerationMode.IMAGE_ONLY, CopyTone.FRESH_NATURAL,
                ImageRatio.SQUARE_1_1, null)));

        verify(products, never()).existsActive(any());
        verify(tasks, never()).save(any(), any(), any(), any(), any(), any(), any());
    }
}
