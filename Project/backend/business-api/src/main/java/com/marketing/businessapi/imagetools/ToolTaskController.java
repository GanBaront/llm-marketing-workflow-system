package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.generation.GenerationModels.CreateTaskResponse;
import com.marketing.businessapi.generation.image.ImageTaskStore.ToolOutput;
import com.marketing.businessapi.imagetools.ImageToolsModels.PhotoRequest;
import com.marketing.businessapi.remix.RemixController;
import com.marketing.businessapi.remix.RemixModels.RemixRequest;
import com.marketing.businessapi.remix.RemixOrchestratorClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/tool-tasks")
public class ToolTaskController {
    private final ToolTaskService tasks;
    private final ImageToolsOrchestratorClient tools;
    private final RemixOrchestratorClient remix;

    ToolTaskController(ToolTaskService tasks, ImageToolsOrchestratorClient tools, RemixOrchestratorClient remix) {
        this.tasks = tasks;
        this.tools = tools;
        this.remix = remix;
    }

    @PostMapping("/{tool:retouch|watermark|cutout}")
    CreateTaskResponse generate(@PathVariable String tool, @RequestBody PhotoRequest request, @RequestParam(required=false) java.util.UUID workflowProject) {
        String image = ImageToolsController.validImage(request.image(), request.mimeType());
        var job = new ToolTaskService.Job(tool.toUpperCase(java.util.Locale.ROOT), () -> {
            if (tool.equals("cutout")) {
                var result = tools.cutout(image);
                return List.of(new ToolOutput("一键抠图 · 透明背景", result.png(), true, result.model()),
                        new ToolOutput("一键抠图 · 纯白底", result.jpeg(), false, result.model()));
            }
            boolean retouch = tool.equals("retouch");
            var result = retouch ? tools.retouchProduct(image) : tools.eraseWatermarks(image);
            return List.of(new ToolOutput(retouch ? "产品精修" : "去除水印", result.jpeg(), false, result.model()));
        });
        return tasks.submit(List.of(job), workflowProject).get(0);
    }

    record Batch(List<String> references, List<String> products, String mode, String kind, String canvas, String requirements) {}

    @PostMapping("/remix")
    List<CreateTaskResponse> replicas(@RequestBody Batch batch, @RequestParam(required=false) java.util.UUID workflowProject) {
        int max = "MAIN".equals(batch.kind()) ? 5 : 12;
        if (batch.references() == null || batch.references().isEmpty() || batch.references().size() > max)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "参考图数量无效");
        var jobs = batch.references().stream().map(reference -> {
            var request = new RemixRequest(reference, batch.products(), batch.mode(), batch.kind(), batch.canvas(), batch.requirements());
            RemixController.validate(request);
            return new ToolTaskService.Job("REMIX", () -> {
                var result = remix.generate(request);
                String title = "MAIN".equals(request.kind()) ? "爆款复刻主图" : "爆款复刻详情图";
                String description = result.width() + " × " + result.height() + " · " + result.model();
                return List.of(new ToolOutput(title, result.jpeg(), false, description));
            });
        }).toList();
        return tasks.submit(jobs, workflowProject);
    }

    @PostMapping("/remix/cancel")
    void cancel(@RequestBody List<String> ids) {
        if (ids.size() > 12) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务数量无效");
        tasks.cancel(ids);
    }
}
