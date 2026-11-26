package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.AiCopyResponse;
import com.marketing.businessapi.generation.GenerationModels.GenerationProductContext;
import com.marketing.businessapi.generation.GenerationModels.CreateTaskRequest;
import com.marketing.businessapi.generation.GenerationModels.CampaignPromptContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import com.marketing.businessapi.generation.GenerationModels.PublishedKnowledge;
import java.time.Duration;
import java.util.List;

@Component
public class AiOrchestratorClient {
    private static final int MAX_REQUEST_BYTES = 256 * 1024;
    private final ObjectMapper mapper;
    private final RestClient client;
    private final String internalToken;
    private final int timeoutSeconds;

    public AiOrchestratorClient(RestClient.Builder builder, ObjectMapper mapper,
            @Value("${ai-orchestrator.base-url:http://localhost:8000}") String baseUrl,
            @Value("${ai-orchestrator.internal-token:}") String internalToken,
            @Value("${ai-orchestrator.http-timeout-seconds:60}") int timeoutSeconds) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.mapper = mapper;
        this.internalToken = internalToken;
        this.timeoutSeconds = timeoutSeconds;
    }

    public AiCopyResponse generateCopy(String taskId, GenerationProductContext product,
            CampaignPromptContext campaign, CreateTaskRequest request, List<PublishedKnowledge> knowledge) {
        if (internalToken.isBlank()) {
            throw new AiOrchestratorException("AI_SERVICE_NOT_CONFIGURED", "AI 工作流服务尚未配置。");
        }
        AiGenerationRequest payload = new AiGenerationRequest(
                taskId, product, campaign, request.copyTone().name(), request.requirements(), knowledge);
        try {
            AiCopyResponse response = client.post()
                    .uri("/internal/v1/generation/copy")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Internal-Token", internalToken)
                    .header("X-Workflow-Timeout-Seconds", Integer.toString(timeoutSeconds))
                    .body(encodeRequest(mapper, payload))
                    .retrieve()
                    .body(AiCopyResponse.class);
            if (response == null) {
                throw new AiOrchestratorException("AI_SERVICE_INVALID_RESPONSE", "AI 工作流服务返回了空结果。");
            }
            if ((!"SUCCEEDED".equals(response.status()) && !"FAILED".equals(response.status()))
                    || response.qualityChecks() == null || response.executions() == null
                    || ("SUCCEEDED".equals(response.status()) && response.candidate() == null)
                    || ("FAILED".equals(response.status())
                        && (response.errorCode() == null || response.errorMessage() == null))) {
                throw new AiOrchestratorException("AI_SERVICE_INVALID_RESPONSE", "AI 工作流服务返回了无效结果。");
            }
            return response;
        } catch (AiOrchestratorException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw new AiOrchestratorException("AI_SERVICE_UNAVAILABLE", "AI 工作流服务暂时不可用，请稍后重试。", exception);
        }
    }

    static byte[] encodeRequest(ObjectMapper mapper, AiGenerationRequest request) {
        List<PublishedKnowledge> sources = request.publishedKnowledge();
        try {
            for (int count = sources.size(); count >= 0; count--) {
                byte[] bytes = mapper.writeValueAsBytes(count == sources.size() ? request : new AiGenerationRequest(
                        request.taskId(), request.product(), request.campaign(), request.copyTone(), request.requirements(),
                        sources.subList(0, count)));
                if (bytes.length <= MAX_REQUEST_BYTES) return bytes;
            }
        } catch (JsonProcessingException exception) {
            throw new AiOrchestratorException("AI_REQUEST_INVALID", "商品资料暂时无法发送给工作流。", exception);
        }
        throw new AiOrchestratorException("CONTEXT_TOO_LARGE", "商品与活动资料过长，请精简后重试。");
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AiGenerationRequest(String taskId, GenerationProductContext product, CampaignPromptContext campaign,
            String copyTone, String requirements, List<PublishedKnowledge> publishedKnowledge) {
    }

    public static class AiOrchestratorException extends RuntimeException {
        private final String errorCode;

        public AiOrchestratorException(String errorCode, String message) {
            super(message);
            this.errorCode = errorCode;
        }

        public AiOrchestratorException(String errorCode, String message, Throwable cause) {
            super(message, cause);
            this.errorCode = errorCode;
        }

        public String errorCode() { return errorCode; }
    }
}
