/*
 * 测试目标：验证 GenerationController 生成任务接口的请求/响应契约。
 * 覆盖点：文本任务创建与状态查询；图片任务创建并返回素材化图片结果、失败重试与原图分析；一次规划全部十个模块及特写聚焦透传；未实现模式与非法载荷被拒绝。
 */
package com.marketing.businessapi.generation;

import com.marketing.businessapi.common.ApiExceptionHandler;
import com.marketing.businessapi.generation.GenerationModels.*;
import com.marketing.businessapi.generation.image.ImageTaskService;
import com.marketing.businessapi.generation.image.ProductImages.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GenerationController.class)
@Import(ApiExceptionHandler.class)
class GenerationControllerTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean GenerationService service;
    @MockitoBean ImageTaskService images;

    @Test
    void copyRequirementsAllowTwoThousandAndReportActualLength() throws Exception {
        String body = """
                {"productId":"p","mode":"TEXT_ONLY","copyTone":"PROFESSIONAL","imageRatio":"SQUARE_1_1","requirements":"%s"}
                """;
        mockMvc.perform(post("/api/v1/generation-tasks").contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted("文".repeat(2000)))).andExpect(status().isAccepted());
        mockMvc.perform(post("/api/v1/generation-tasks").contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted("文".repeat(2001)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("宣传文案要求共 2001 字，最多 2000 字，请精简品类指引或提示词"));
    }

    @Test
    void createsQueuedTextTaskAndReturnsQueryableStatus() throws Exception {
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-11-04T10:00:00+08:00");
        when(service.createTask(any())).thenReturn(new CreateTaskResponse("gen_123", TaskStatus.QUEUED, createdAt));
        when(service.getTask("gen_123")).thenReturn(new TaskResponse(
                "gen_123", TaskStatus.PROCESSING, 35, "正在执行文案生成工作流", null, null, createdAt, createdAt, null));

        mockMvc.perform(post("/api/v1/generation-tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"prd_tea_001","mode":"TEXT_ONLY",
                                 "copyTone":"FRESH_NATURAL","imageRatio":"PORTRAIT_3_4",
                                 "requirements":"夏日清爽"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"));

        mockMvc.perform(get("/api/v1/generation-tasks/{taskId}", "gen_123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.progress").value(35));
    }

    @Test
    void createsImageTaskAndReturnsBothPersistentMaterials() throws Exception {
        var now = OffsetDateTime.now();
        var queued = new CreateTaskResponse("gen_pair", TaskStatus.QUEUED, now);
        when(images.create(argThat(r -> r.mode() == GenerationMode.IMAGE_ONLY
                && "ref".equals(r.referenceAssetId()) && "红色鲜果".equals(r.imageDescription())
                && r.imageShots().size() == 2 && r.imageShots().get(1).role() == Role.SELLING_POINT))).thenReturn(queued);
        var header = new TaskResponse("gen_pair", TaskStatus.SUCCEEDED, 100, "2 张图片已保存", null, null,
                now, now, null, GenerationMode.IMAGE_ONLY, null, null);
        var brief = new Brief("p", "草莓", "ref", "/api/v1/materials/ref/file", "红色鲜果", List.of(
                new Shot(Role.MAIN, "草莓鲜果盒", "", List.of(), null, null),
                new Shot(Role.SELLING_POINT, "一盒 300 克", "300克/盒", List.of(new ConfirmedFact("42", "规格", "300克")), null, null)));
        var pair = List.of(new Output(Role.MAIN, "main", "/api/v1/materials/main/file", "fixture", 10, 1200, 1200),
                new Output(Role.SELLING_POINT, "selling", "/api/v1/materials/selling/file", "fixture", 12, 1200, 1600));
        var result = new GenerationResult(List.of(new Candidate("pair", "", "", List.of(), null, pair)), List.of());
        when(service.getTask("gen_pair")).thenReturn(header);
        when(images.withImages(header)).thenReturn(new TaskResponse("gen_pair", header.status(), 100, header.stage(),
                result, null, now, now, null, header.mode(), brief, 0));
        mockMvc.perform(post("/api/v1/generation-tasks").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"p","mode":"IMAGE_ONLY","copyTone":"PROFESSIONAL","imageRatio":"SQUARE_1_1",
                                 "referenceAssetId":"ref","imageDescription":"红色鲜果",
                                 "imageShots":[{"role":"MAIN","title":"草莓鲜果盒","text":"","confirmedFactIds":[]},
                                               {"role":"SELLING_POINT","title":"一盒 300 克","text":"300克/盒","confirmedFactIds":["42"]}]}
                                """))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").value("gen_pair"));
        mockMvc.perform(get("/api/v1/generation-tasks/gen_pair")).andExpect(status().isOk())
                .andExpect(jsonPath("$.imageInput.referenceAssetId").value("ref"))
                .andExpect(jsonPath("$.imageInput.shots[1].role").value("SELLING_POINT"))
                .andExpect(jsonPath("$.result.candidates[0].images[0].role").value("MAIN"))
                .andExpect(jsonPath("$.result.candidates[0].images[1].role").value("SELLING_POINT"))
                .andExpect(jsonPath("$.result.candidates[0].images[1].fileUrl").value("/api/v1/materials/selling/file"));
        when(images.retry("gen_failed")).thenReturn(new CreateTaskResponse("gen_failed", TaskStatus.QUEUED, now));
        mockMvc.perform(post("/api/v1/generation-tasks/gen_failed/retry-images"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").value("gen_failed"));
        when(images.analyze(any())).thenReturn(new Plan("红色鲜果", "自然光", List.of(
                new PlanShot(Role.MAIN, "草莓鲜果盒", "", List.of(), null, null),
                new PlanShot(Role.DETAIL, "果粒特写", "", List.of(), "侧光微距",
                        new Focus(List.of(250, 300, 550, 700), "左耳机柄部侧面的圆孔"))), "qwen3-vl-flash"));
        mockMvc.perform(post("/api/v1/product-images/analysis").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p\",\"referenceAssetId\":\"ref\",\"description\":\"红色鲜果\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shots[0].role").value("MAIN"))
                .andExpect(jsonPath("$.shots[1].focus.box[2]").value(550))
                .andExpect(jsonPath("$.shots[1].focus.subject").value("左耳机柄部侧面的圆孔"))
                .andExpect(jsonPath("$.model").value("qwen3-vl-flash"));
    }

    @Test
    void acceptsEveryModuleAtOnceAndPassesAFramedPartThrough() throws Exception {
        // All ten modules may be planned in one task; a close-up keeps the part of the photo it zooms into.
        when(images.create(argThat(r -> r.imageShots().size() == 10
                && new Focus(List.of(250, 300, 550, 700), "左耳机柄部侧面的圆孔").equals(r.imageShots().get(3).focus()))))
                .thenReturn(new CreateTaskResponse("gen_all", TaskStatus.QUEUED, OffsetDateTime.now()));
        StringBuilder shots = new StringBuilder();
        for (Role role : Role.values()) {
            if (!shots.isEmpty()) shots.append(',');
            shots.append("{\"role\":\"").append(role.name()).append("\",\"title\":\"标题\",\"confirmedFactIds\":[]");
            if (role == Role.DETAIL) shots.append(",\"focus\":{\"box\":[250,300,550,700],\"subject\":\"左耳机柄部侧面的圆孔\"}");
            shots.append('}');
        }
        mockMvc.perform(post("/api/v1/generation-tasks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"p\",\"mode\":\"IMAGE_ONLY\",\"copyTone\":\"PROFESSIONAL\",\"imageRatio\":\"SQUARE_1_1\","
                                + "\"referenceAssetId\":\"ref\",\"imageShots\":[" + shots + "]}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").value("gen_all"));
    }

    @Test
    void rejectsModesThatAreNotImplemented() throws Exception {
        mockMvc.perform(post("/api/v1/generation-tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"prd_tea_001","mode":"TEXT_AND_IMAGE",
                                 "copyTone":"FRESH_NATURAL","imageRatio":"PORTRAIT_3_4"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEATURE_NOT_AVAILABLE"));
    }

    @Test
    void rejectsInvalidPayload() throws Exception {
        mockMvc.perform(post("/api/v1/generation-tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
