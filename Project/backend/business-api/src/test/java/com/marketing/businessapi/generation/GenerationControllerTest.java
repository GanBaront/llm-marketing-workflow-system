package com.marketing.businessapi.generation;

import com.marketing.businessapi.common.ApiExceptionHandler;
import com.marketing.businessapi.generation.GenerationModels.CreateTaskResponse;
import com.marketing.businessapi.generation.GenerationModels.TaskResponse;
import com.marketing.businessapi.generation.GenerationModels.TaskStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GenerationController.class)
@Import(ApiExceptionHandler.class)
class GenerationControllerTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean GenerationService service;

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
    void rejectsModesThatAreNotImplemented() throws Exception {
        doThrow(new ResponseStatusException(BAD_REQUEST,
                "FEATURE_NOT_AVAILABLE:当前版本仅支持仅生成文案。"))
                .when(service).createTask(any());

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
