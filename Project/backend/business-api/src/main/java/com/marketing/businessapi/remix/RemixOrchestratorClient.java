/*
 * 文件职责：参考样式的 AI 编排服务 HTTP 客户端，转发商品链接解析（remix-parse）与按参考样式生成（remix）请求。
 * 主要内容：用 RestClient 携带内部令牌调用编排服务，读取超时设为 480 秒以兼容真实窗口扫码登录等慢场景，并将服务的 422 错误映射为带错误码的 AiOrchestratorException。
 */
package com.marketing.businessapi.remix;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.remix.RemixModels.ParsedImages;
import com.marketing.businessapi.remix.RemixModels.ReplicaPhoto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;

/** Forwards remix work to the AI orchestrator: product-link parsing and one-shot replica generation, which
 *  need the same long timeout as the other image-model calls. */
@Component
public class RemixOrchestratorClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String token;

    public RemixOrchestratorClient(RestClient.Builder builder, ObjectMapper mapper,
            @Value("${ai-orchestrator.base-url:http://localhost:8000}") String base,
            @Value("${ai-orchestrator.internal-token:}") String token) {
        this.token = token;
        this.mapper = mapper;
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(Duration.ofSeconds(4));
        // 真窗口兜底可能等待扫码登录（约 2 分钟）+ 两次渲染，比普通图像调用需要更长的读取时限。
        transport.setReadTimeout(Duration.ofSeconds(480));
        this.client = builder.baseUrl(base).requestFactory(transport).build();
    }

    public ParsedImages parseLink(String url) {
        return post("remix-parse", new RemixModels.ParseLinkRequest(url), ParsedImages.class);
    }

    public ReplicaPhoto generate(RemixModels.RemixRequest request) {
        return post("remix", request, ReplicaPhoto.class);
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
