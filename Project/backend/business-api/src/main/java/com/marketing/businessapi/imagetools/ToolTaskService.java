package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ImageTaskStore;
import com.marketing.businessapi.generation.image.ImageTaskStore.ToolOutput;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;

@Service
class ToolTaskService {
    record Job(String mode, Supplier<List<ToolOutput>> render) {}

    private final GenerationTaskRepository tasks;
    private final ImageTaskStore store;
    private final ThreadPoolExecutor executor;
    private final TransactionTemplate transactions;

    ToolTaskService(GenerationTaskRepository tasks, ImageTaskStore store, ThreadPoolExecutor executor,
                    TransactionTemplate transactions) {
        this.tasks = tasks;
        this.store = store;
        this.executor = executor;
        this.transactions = transactions;
    }

    List<CreateTaskResponse> submit(List<Job> jobs, UUID project, String productId) {
        var queued = transactions.execute(tx -> jobs.stream().map(job -> create(job.mode(), project, productId)).toList());
        try {
            executor.execute(() -> {
                for (int i = 0; i < jobs.size(); i++) run(queued.get(i).taskId(), jobs.get(i));
            });
        } catch (RejectedExecutionException full) {
            queued.forEach(task -> tasks.failTask(task.taskId(), "TASK_QUEUE_FULL", "生成队列已满，请稍后重试。"));
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "生成队列已满，请稍后重试。");
        }
        return queued;
    }

    private CreateTaskResponse create(String mode, UUID project, String productId) {
        String id = com.marketing.businessapi.workflow.WorkflowPreview.taskId(project);
        var now = OffsetDateTime.now();
        tasks.save(new TaskResponse(id, TaskStatus.QUEUED, 0, "等待生成", null, null, now, now, null),
                productId, null, mode, "NONE", "AUTO", null);
        return new CreateTaskResponse(id, TaskStatus.QUEUED, now);
    }

    private void run(String id, Job job) {
        try {
            if (tasks.startTool(id)) store.completeTool(id, job.render().get());
        } catch (RuntimeException failure) {
            tasks.failTask(id, failure instanceof com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException ai ? ai.errorCode() : "IMAGE_TASK_FAILED", "图片生成或保存失败，请稍后重试。");
        }
    }

    @Transactional
    public void cancel(List<String> ids) {
        ids.forEach(tasks::cancelQueuedReplica);
    }
}
