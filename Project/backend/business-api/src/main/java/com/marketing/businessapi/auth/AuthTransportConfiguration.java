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
