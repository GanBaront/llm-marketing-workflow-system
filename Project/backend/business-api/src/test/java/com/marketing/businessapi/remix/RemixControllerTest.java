/*
 * 测试目标：验证 RemixController 商品同款（链接解析 + 图生图）接口的请求处理契约。
 * 覆盖点：解析链接返回页面图片并拒绝非公开 HTTP 地址；生成返回图像模型结果并校验模式/用途/画布/要求及商品图合法性；AI 服务异常映射为 503。
 */
package com.marketing.businessapi.remix;

import com.marketing.businessapi.common.ApiExceptionHandler;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.remix.RemixModels.ParsedImage;
import com.marketing.businessapi.remix.RemixModels.ParsedImages;
import com.marketing.businessapi.remix.RemixModels.ReplicaPhoto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RemixController.class)
@Import(ApiExceptionHandler.class)
class RemixControllerTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean RemixOrchestratorClient ai;
    @MockitoBean com.marketing.businessapi.generation.image.ImageTaskStore store;
    private static final String PHOTO = "aGVsbG8=";

    @Test
    void parseLinkReturnsThePicturesThePageOffers() throws Exception {
        when(ai.parseLink(eq("https://detail.tmall.com/item.htm?id=1")))
                .thenReturn(new ParsedImages(List.of(new ParsedImage(PHOTO, 1536, 1024, "MAIN"))));
        mockMvc.perform(post("/api/v1/remix/parse-link")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://detail.tmall.com/item.htm?id=1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images[0].jpeg").value(PHOTO))
                .andExpect(jsonPath("$.images[0].width").value(1536));
    }

    @Test
    void rejectsLinksThatAreNotPublicHttpAddresses() throws Exception {
        for (String url : new String[]{"http://localhost:8080/x", "ftp://detail.example.com/x",
                "https://user:pass@example.com/x", "https://nohost/x", "not a link"}) {
            mockMvc.perform(post("/api/v1/remix/parse-link")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"url\":\"" + url + "\"}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void generateReturnsTheReplicaFromTheImageModel() throws Exception {
        when(ai.generate(any(RemixModels.RemixRequest.class)))
                .thenReturn(new ReplicaPhoto(PHOTO, "qwen-image-3.0-pro", 1328, 1328));
        mockMvc.perform(post("/api/v1/remix/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(generateBody("STYLE", "MAIN", "AUTO", "一".repeat(1000))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jpeg").value(PHOTO))
                .andExpect(jsonPath("$.model").value("qwen-image-3.0-pro"))
                .andExpect(jsonPath("$.width").value(1328));
        org.mockito.Mockito.verify(store).saveReplica(eq(com.marketing.businessapi.generation.image.ProductImages.Role.MAIN), any());
    }

    @Test
    void reportsStorageFailureInsteadOfReturningUnsavedPhoto() throws Exception {
        when(ai.generate(any())).thenReturn(new ReplicaPhoto(PHOTO, "test", 320, 400));
        when(store.saveReplica(any(), any())).thenThrow(new IllegalStateException());
        mockMvc.perform(post("/api/v1/remix/generate").contentType(MediaType.APPLICATION_JSON)
                        .content(generateBody("STYLE", "MAIN", "AUTO")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("生成图片保存失败，请检查存储和数据库。"));
    }

    @Test
    void rejectsInvalidModesKindsCanvasesAndRequirements() throws Exception {
        for (String body : new String[]{
                generateBody("FAST", "MAIN", "AUTO", ""), generateBody("STYLE", "SHOT", "AUTO", ""),
                generateBody("STYLE", "MAIN", "WIDE", ""),
                generateBody("STYLE", "MAIN", "AUTO", "一".repeat(1001))}) {
            mockMvc.perform(post("/api/v1/remix/generate")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void rejectsMissingOrOversizedProductPhotos() throws Exception {
        mockMvc.perform(post("/api/v1/remix/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reference\":\"" + PHOTO + "\",\"products\":[],\"mode\":\"STYLE\",\"kind\":\"MAIN\",\"canvas\":\"AUTO\"}"))
                .andExpect(status().isBadRequest());
        String big = "A".repeat((RemixController.MAX_IMAGE_BYTES / 3) * 4 + 8);
        mockMvc.perform(post("/api/v1/remix/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reference\":\"" + PHOTO + "\",\"products\":[\"" + big + "\"],\"mode\":\"STYLE\",\"kind\":\"MAIN\",\"canvas\":\"AUTO\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/remix/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reference\":\"" + PHOTO + "\",\"products\":[\"不是 base64\"],\"mode\":\"STYLE\",\"kind\":\"MAIN\",\"canvas\":\"AUTO\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/remix/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"products\":[\"" + PHOTO + "\"],\"mode\":\"STYLE\",\"kind\":\"MAIN\",\"canvas\":\"AUTO\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reportsAiServiceProblemsAsUnavailable() throws Exception {
        when(ai.generate(any(RemixModels.RemixRequest.class)))
                .thenThrow(new AiOrchestratorException("IMAGE_TIMEOUT", "百炼模型响应超时，请稍后重试。"));
        mockMvc.perform(post("/api/v1/remix/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(generateBody("FAITHFUL", "DETAIL", "PORTRAIT")))
                .andExpect(status().isServiceUnavailable());
    }

    private static String generateBody(String mode, String kind, String canvas) {
        return generateBody(mode, kind, canvas, "");
    }

    private static String generateBody(String mode, String kind, String canvas, String requirements) {
        return "{\"reference\":\"" + PHOTO + "\",\"products\":[\"" + PHOTO + "\"],\"mode\":\"" + mode
                + "\",\"kind\":\"" + kind + "\",\"canvas\":\"" + canvas + "\",\"requirements\":\"" + requirements + "\"}";
    }
}
