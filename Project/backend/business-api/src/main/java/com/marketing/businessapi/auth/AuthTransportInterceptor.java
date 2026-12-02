/*
 * 文件职责：认证接口的 HTTPS 传输安全拦截器（HandlerInterceptor）。
 * 主要内容：在 require-https 开启时对非 HTTPS 请求返回 426 状态码及 JSON 错误响应（含 traceId）。
 */
package com.marketing.businessapi.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.UUID;

public class AuthTransportInterceptor implements HandlerInterceptor {
    private final boolean requireHttps;

    public AuthTransportInterceptor(boolean requireHttps) {
        this.requireHttps = requireHttps;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!requireHttps || request.isSecure()) return true;
        response.setStatus(426);
        response.setContentType("application/json;charset=UTF-8");
        Object traceId = request.getAttribute("traceId");
        String requestId = traceId == null ? UUID.randomUUID().toString() : traceId.toString();
        response.getWriter().write("{\"code\":\"HTTPS_REQUIRED\",\"message\":\"请通过 HTTPS 访问账户接口\",\"traceId\":\"" + requestId + "\"}");
        return false;
    }
}
