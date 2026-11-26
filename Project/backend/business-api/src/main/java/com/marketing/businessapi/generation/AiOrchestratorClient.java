package com.marketing.businessapi.generation;

import com.marketing.businessapi.generation.GenerationModels.AiCopyResponse;
import com.marketing.businessapi.generation.GenerationModels.GenerationProductContext;
import com.marketing.businessapi.generation.GenerationModels.CreateTaskRequest;
import com.marketing.businessapi.generation.GenerationModels.CampaignPromptContext;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import java.time.Duration;

@Component
public class AiOrchestratorClient {
    private final RestClient client;
    private final String internalToken;
    private final int timeoutSeconds;

    public AiOrchestratorClient(RestClient.Builder builder,
            @Value("${ai-orchestrator.base-url:http://localhost:8000}") String baseUrl,
            @Value("${ai-orchestrator.internal-token:}") String internalToken,
            @Value("${ai-orchestrator.http-timeout-seconds:60}") int timeoutSeconds) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.internalToken = internalToken;
        this.timeoutSeconds = timeoutSeconds;
    }

    public AiCopyResponse generateCopy(String taskId, GenerationProductContext product,
            CampaignPromptContext campaign, CreateTaskRequest request) {
        if (internalToken.isBlank()) {
            throw new AiOrchestratorException("AI_SERVICE_NOT_CONFIGURED", "AI 工作流服务尚未配置。");
        }
        AiGenerationRequest payload = new AiGenerationRequest(
                taskId, product, campaign, request.copyTone().name(), request.requirements());
        try {
            AiCopyResponse response = client.post()
                    .uri("/internal/v1/generation/copy")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Internal-Token", internalToken)
                    .header("X-Workflow-Timeout-Seconds", Integer.toString(timeoutSeconds))
                    .body(payload)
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

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AiGenerationRequest(String taskId, GenerationProductContext product, CampaignPromptContext campaign,
            String copyTone, String requirements) {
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
