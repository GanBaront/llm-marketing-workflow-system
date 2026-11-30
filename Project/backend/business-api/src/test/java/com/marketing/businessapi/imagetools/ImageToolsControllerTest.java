package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.common.ApiExceptionHandler;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.imagetools.ImageToolsModels.Erased;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ImageToolsController.class)
@Import(ApiExceptionHandler.class)
class ImageToolsControllerTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean ImageToolsOrchestratorClient ai;

    @Test
    void eraseReturnsTheEditedPhotoFromTheImageModel() throws Exception {
        when(ai.eraseWatermarks(eq("aGVsbG8="))).thenReturn(new Erased("aGVsbG8=", "qwen-image-3.0-pro", 1328, 1328));
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jpeg").value("aGVsbG8="))
                .andExpect(jsonPath("$.width").value(1328))
                .andExpect(jsonPath("$.model").value("qwen-image-3.0-pro"));
    }

    @Test
    void eraseRejectsUnsupportedMimeTypesAndUndecodablePayloads() throws Exception {
        when(ai.eraseWatermarks(anyString())).thenReturn(new Erased("aGVsbG8=", "m", 10, 10));
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/gif\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"不是 base64\",\"mimeType\":\"image/png\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void eraseRejectsOversizedPhotosBeforeForwarding() throws Exception {
        String big = "A".repeat((ImageToolsController.MAX_IMAGE_BYTES / 3) * 4 + 8);
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"" + big + "\",\"mimeType\":\"image/png\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void eraseReportsAiServiceProblemsAsUnavailable() throws Exception {
        when(ai.eraseWatermarks(eq("aGVsbG8=")))
                .thenThrow(new AiOrchestratorException("IMAGE_TIMEOUT", "百炼模型响应超时，请稍后重试。"));
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isServiceUnavailable());
    }
}
