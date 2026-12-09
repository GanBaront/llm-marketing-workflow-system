package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.generation.GenerationModels.TaskStatus;
import com.marketing.businessapi.generation.image.ImageTaskStore;
import com.marketing.businessapi.generation.image.ImageTaskStore.ToolOutput;
import com.marketing.businessapi.generation.repository.GenerationTaskRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ToolTaskServiceTest {
    @Test void savesWorkflowProductOnEveryTask() {
        var tasks = mock(GenerationTaskRepository.class);
        var service = new ToolTaskService(tasks, mock(ImageTaskStore.class), mock(ThreadPoolExecutor.class),
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
        var job = new ToolTaskService.Job("REMIX", List::of);
        service.submit(List.of(job, job), java.util.UUID.randomUUID(), "p1");
        verify(tasks, times(2)).save(any(), eq("p1"), isNull(), eq("REMIX"), anyString(), anyString(), isNull());
    }

    @Test void registersEntireBatchBeforeRenderingAndContinuesAfterFailureOrCancellation() {
        var tasks = mock(GenerationTaskRepository.class);
        var store = mock(ImageTaskStore.class);
        var executor = mock(ThreadPoolExecutor.class);
        var service = new ToolTaskService(tasks, store, executor,
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
        var outputs = List.of(new ToolOutput("抠图透明", "AA==", true, "test"),
                new ToolOutput("抠图白底", "AA==", false, "test"));
        var batch = service.submit(List.of(
                new ToolTaskService.Job("REMIX", () -> { throw new IllegalStateException(); }),
                new ToolTaskService.Job("REMIX", () -> { throw new AssertionError("已取消的任务被执行"); }),
                new ToolTaskService.Job("CUTOUT", () -> outputs)), null, null);
        assertEquals(3, batch.size());
        assertTrue(batch.stream().allMatch(task -> task.status() == TaskStatus.QUEUED));
        verify(tasks, times(3)).save(any(), isNull(), isNull(), anyString(), anyString(), anyString(), isNull());
        verifyNoInteractions(store);
        String failed = batch.get(0).taskId();
        String cancelled = batch.get(1).taskId();
        String completed = batch.get(2).taskId();
        when(tasks.startTool(failed)).thenReturn(true);
        when(tasks.startTool(completed)).thenReturn(true);
        service.cancel(List.of(cancelled));
        verify(tasks).cancelQueuedReplica(cancelled);
        var worker = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).execute(worker.capture());
        worker.getValue().run();
        verify(tasks).failTask(eq(failed), eq("IMAGE_TASK_FAILED"), anyString());
        verify(store).completeTool(completed, outputs);
        verifyNoMoreInteractions(store);
    }
}
