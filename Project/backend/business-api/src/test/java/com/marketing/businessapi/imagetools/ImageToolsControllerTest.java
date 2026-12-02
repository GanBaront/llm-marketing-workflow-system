/*
 * 测试目标：验证 ImageToolsController 图片工具接口（去水印、商品精修、一键抠图）的请求处理契约。
 * 覆盖点：成功返回图像模型编辑结果与抠图双图（透明 PNG + 白底 JPEG）；拒绝不支持的 MIME、无法解码及超限图片；AI 服务异常统一映射为 503。
 */
package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.common.ApiExceptionHandler;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.imagetools.ImageToolsModels.CutoutPhoto;
import com.marketing.businessapi.imagetools.ImageToolsModels.EditedPhoto;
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
    void watermarkEraseReturnsTheEditedPhotoFromTheImageModel() throws Exception {
        when(ai.eraseWatermarks(eq("aGVsbG8="))).thenReturn(new EditedPhoto("aGVsbG8=", "qwen-image-3.0-pro", 1328, 1328));
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jpeg").value("aGVsbG8="))
                .andExpect(jsonPath("$.width").value(1328))
                .andExpect(jsonPath("$.model").value("qwen-image-3.0-pro"));
    }

    @Test
    void retouchReturnsTheEditedPhotoFromTheImageModel() throws Exception {
        when(ai.retouchProduct(eq("aGVsbG8="))).thenReturn(new EditedPhoto("aGVsbG8=", "qwen-image-3.0-pro", 1472, 1104));
        mockMvc.perform(post("/api/v1/image-tools/product-retouch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jpeg").value("aGVsbG8="))
                .andExpect(jsonPath("$.height").value(1104))
                .andExpect(jsonPath("$.model").value("qwen-image-3.0-pro"));
    }

    @Test
    void cutoutReturnsBothTheTransparentPngAndTheWhitePhoto() throws Exception {
        when(ai.cutout(eq("aGVsbG8="))).thenReturn(new CutoutPhoto("cG5n", "aGVsbG8=", "qwen-image-3.0-pro", 1328, 1328));
        mockMvc.perform(post("/api/v1/image-tools/cutout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.png").value("cG5n"))
                .andExpect(jsonPath("$.jpeg").value("aGVsbG8="))
                .andExpect(jsonPath("$.width").value(1328))
                .andExpect(jsonPath("$.model").value("qwen-image-3.0-pro"));
    }

    @Test
    void cutoutRejectsUnsupportedMimeTypesBeforeForwarding() throws Exception {
        mockMvc.perform(post("/api/v1/image-tools/cutout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/gif\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cutoutReportsAiServiceProblemsAsUnavailable() throws Exception {
        when(ai.cutout(eq("aGVsbG8=")))
                .thenThrow(new AiOrchestratorException("IMAGE_TIMEOUT", "百炼模型响应超时，请稍后重试。"));
        mockMvc.perform(post("/api/v1/image-tools/cutout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void rejectsUnsupportedMimeTypesAndUndecodablePayloads() throws Exception {
        when(ai.retouchProduct(anyString())).thenReturn(new EditedPhoto("aGVsbG8=", "m", 10, 10));
        mockMvc.perform(post("/api/v1/image-tools/product-retouch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/gif\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/image-tools/product-retouch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"不是 base64\",\"mimeType\":\"image/png\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsOversizedPhotosBeforeForwarding() throws Exception {
        String big = "A".repeat((ImageToolsController.MAX_IMAGE_BYTES / 3) * 4 + 8);
        mockMvc.perform(post("/api/v1/image-tools/product-retouch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"" + big + "\",\"mimeType\":\"image/png\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsAiServiceProblemsAsUnavailable() throws Exception {
        when(ai.eraseWatermarks(eq("aGVsbG8=")))
                .thenThrow(new AiOrchestratorException("IMAGE_TIMEOUT", "百炼模型响应超时，请稍后重试。"));
        mockMvc.perform(post("/api/v1/image-tools/watermark-erase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"image\":\"aGVsbG8=\",\"mimeType\":\"image/jpeg\"}"))
                .andExpect(status().isServiceUnavailable());
    }
}
