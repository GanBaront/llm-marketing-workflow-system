/*
 * 文件职责：图像编排服务的 HTTP 客户端，调用商品图渲染（product-image）与原图分析（image-analysis）端点。
 * 主要内容：用 RestClient 携带内部令牌提交渲染/分析请求，严格校验返回图片的尺寸与像素规格，并将服务的 422 错误映射为带错误码的 AiOrchestratorException。
 */
package com.marketing.businessapi.generation.image;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.generation.GenerationModels;
import com.marketing.businessapi.generation.image.ProductImages.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

@Component
public class ImageOrchestratorClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String token;

    public ImageOrchestratorClient(RestClient.Builder builder, ObjectMapper mapper,
            @Value("${ai-orchestrator.base-url:http://localhost:8000}") String base,
            @Value("${ai-orchestrator.internal-token:}") String token) {
        this.token = token;
        this.mapper = mapper;
        var transport = new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(Duration.ofSeconds(4));
        transport.setReadTimeout(Duration.ofSeconds(375));
        this.client = builder.baseUrl(base).requestFactory(transport).build();
    }

    public Rendered render(Brief brief, Reference reference, Shot shot) {
        Rendered result = post("product-image", renderBody(brief, reference, shot), Rendered.class);
        if (result.model() == null || result.model().isBlank() || result.model().length() > 160
                || result.width() != 1200 || result.height() != (shot.role() == Role.MAIN ? 1200 : 1600)
                || result.jpeg() == null || result.jpeg().length < 4 || result.jpeg().length > 10 * 1024 * 1024
                || !hasExpectedPixels(result))
            throw new AiOrchestratorException("IMAGE_INVALID", "工作流没有返回预期规格的图片。");
        return result;
    }

    /** What the workflow renders one shot from. Only a close-up module carries the part of the photo it zooms into;
     *  the workflow cuts that part from the photo itself. */
    static Map<String, Object> renderBody(Brief brief, Reference reference, Shot shot) {
        var body = new LinkedHashMap<String, Object>();
        body.put("reference", reference.bytes());
        body.put("role", shot.role().name());
        body.put("product_name", brief.productName());
        body.put("description", brief.description());
        body.put("title", shot.title());
        body.put("text", shot.text());
        body.put("facts", shot.facts());
        body.put("composition", shot.composition());
        if (shot.focus() != null && shot.role().closeup) body.put("focus", shot.focus());
        return body;
    }

    static boolean hasExpectedPixels(Rendered rendered) {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(rendered.jpeg()))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                reader.setInput(stream);
                return "JPEG".equalsIgnoreCase(reader.getFormatName()) && reader.getWidth(0) == rendered.width()
                        && reader.getHeight(0) == rendered.height() && reader.read(0) != null;
            } finally { reader.dispose(); }
        } catch (IOException | IllegalArgumentException e) { return false; }
    }

    public Plan analyze(Reference reference, String productName, List<GenerationModels.ConfirmedFact> facts, String description,
            List<ProductImages.Role> roles) {
        var body = new LinkedHashMap<String, Object>();
        body.put("reference", reference.bytes());
        body.put("product_name", productName);
        body.put("facts", facts);
        body.put("description", description == null ? "" : description.trim());
        if (roles != null && !roles.isEmpty()) body.put("roles", roles);
        return post("image-analysis", body, Plan.class);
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
