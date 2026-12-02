/*
 * 文件职责：全局 REST 异常处理器（RestControllerAdvice），统一接口错误响应格式。
 * 主要内容：将 ResponseStatusException 与参数校验异常转换为带错误码（RESOURCE_NOT_FOUND、VALIDATION_FAILED 等）和 traceId 的 ApiError JSON 响应。
 */
package com.marketing.businessapi.common;

import com.marketing.businessapi.generation.GenerationModels.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> handleStatus(ResponseStatusException exception, HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        String code = switch (status) {
            case NOT_FOUND -> "RESOURCE_NOT_FOUND";
            case BAD_REQUEST -> exception.getReason() != null
                    && exception.getReason().startsWith("FEATURE_NOT_AVAILABLE:")
                    ? "FEATURE_NOT_AVAILABLE" : "INVALID_REQUEST";
            case SERVICE_UNAVAILABLE -> "SERVICE_UNAVAILABLE";
            default -> "REQUEST_FAILED";
        };
        String message = exception.getReason() == null ? "请求失败" : exception.getReason().replaceFirst("^FEATURE_NOT_AVAILABLE:", "");
        return ResponseEntity.status(status).body(new ApiError(code, message, traceId(request)));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        return ResponseEntity.badRequest().body(new ApiError("VALIDATION_FAILED", "请求字段无效，请检查必填项和长度限制", traceId(request)));
    }

    private String traceId(HttpServletRequest request) {
        Object existing = request.getAttribute("traceId");
        return existing == null ? UUID.randomUUID().toString() : existing.toString();
    }
}
