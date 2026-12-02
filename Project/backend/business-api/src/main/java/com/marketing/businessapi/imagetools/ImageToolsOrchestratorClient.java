/*
 * 文件职责：图像工具的 AI 编排服务 HTTP 客户端，转发去水印（watermark-erase）、产品精修（product-retouch）与一键抠图（cutout）请求。
 * 主要内容：用 RestClient 携带内部令牌提交图片处理请求（长超时 375 秒），并将服务的 422 错误映射为带错误码的 AiOrchestratorException。
 */
package com.marketing.businessapi.imagetools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.imagetools.ImageToolsModels.CutoutPhoto;
import com.marketing.businessapi.imagetools.ImageToolsModels.EditedPhoto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Forwards tool photos to the AI orchestrator's one-shot photo tools (watermark removal, product retouching,
 *  cutout): instruction-based edits by the image model, which need the same long timeout as rendered posters. */
@Component
public class ImageToolsOrchestratorClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String token;

    public ImageToolsOrchestratorClient(RestClient.Builder builder, ObjectMapper mapper,
            @Value("${ai-orchestrator.base-url:http://localhost:8000}") String base,
            @Value("${ai-orchestrator.internal-token:}") String token) {
        this.token = token;
        this.mapper = mapper;
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(Duration.ofSeconds(4));
        transport.setReadTimeout(Duration.ofSeconds(375));
        this.client = builder.baseUrl(base).requestFactory(transport).build();
    }

    public EditedPhoto eraseWatermarks(String imageBase64) {
        return postPhoto("watermark-erase", imageBase64, EditedPhoto.class);
    }

    public EditedPhoto retouchProduct(String imageBase64) {
        return postPhoto("product-retouch", imageBase64, EditedPhoto.class);
    }

    public CutoutPhoto cutout(String imageBase64) {
        return postPhoto("cutout", imageBase64, CutoutPhoto.class);
    }

    private <T> T postPhoto(String endpoint, String imageBase64, Class<T> type) {
        var body = new LinkedHashMap<String, Object>();
        body.put("reference", imageBase64);
        return post(endpoint, body, type);
    }

    private <T> T post(String endpoint, Object body, Class<T> type) {
        if (token.isBlank()) throw new AiOrchestratorException("AI_SERVICE_NOT_CONFIGURED", "AI 编排服务尚未配置。");
        try {
            T result = client.post().uri("/internal/v1/generation/" + endpoint).contentType(MediaType.APPLICATION_JSON)
                    .header("X-Internal-Token", token).body(body).retrieve().body(type);
            if (result == null) throw new AiOrchestratorException("IMAGE_INVALID", "图像服务没有返回结果。");
            return result;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 422) {
                try {
                    var error = mapper.readTree(e.getResponseBodyAsByteArray());
                    var code = error.path("code").asText("");
                    var message = error.path("message").asText("");
                    if (code.matches("[A-Z_]{2,60}") && !message.isBlank() && message.length() <= 200)
                        throw new AiOrchestratorException(code, message);
                } catch (java.io.IOException invalid) { /* Use the service-level error below. */ }
            }
            throw new AiOrchestratorException("IMAGE_SERVICE_UNAVAILABLE", "图像编排服务无法处理请求。");
        } catch (RestClientException e) {
            throw new AiOrchestratorException("IMAGE_SERVICE_UNAVAILABLE", "图像编排服务连接失败或响应超时。");
        }
    }
}
