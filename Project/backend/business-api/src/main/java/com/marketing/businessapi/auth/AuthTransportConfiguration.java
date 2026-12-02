/*
 * 文件职责：Spring MVC 配置类，为认证相关接口注册传输安全拦截器。
 * 主要内容：按 app.auth.require-https 配置构建 AuthTransportInterceptor，并挂载到 /api/v1/auth/** 路径。
 */
package com.marketing.businessapi.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class AuthTransportConfiguration implements WebMvcConfigurer {
    private final AuthTransportInterceptor interceptor;

    public AuthTransportConfiguration(@Value("${app.auth.require-https:true}") boolean requireHttps) {
        this.interceptor = new AuthTransportInterceptor(requireHttps);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/v1/auth/**");
    }
}
