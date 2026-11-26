package com.marketing.businessapi.auth;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.config.annotation.*;
@Configuration
public class AuthWebConfiguration implements WebMvcConfigurer {
 private final ObjectProvider<JdbcTemplate> jdbc;
 private final boolean sessionEnabled;
 public AuthWebConfiguration(ObjectProvider<JdbcTemplate> jdbc,@Value("${app.auth.session-enabled:true}") boolean sessionEnabled){this.jdbc=jdbc;this.sessionEnabled=sessionEnabled;}
 @Override public void addInterceptors(InterceptorRegistry registry){JdbcTemplate template=jdbc.getIfAvailable();if(sessionEnabled&&template!=null)registry.addInterceptor(new SessionInterceptor(template)).addPathPatterns("/api/v1/**").excludePathPatterns("/api/v1/auth/**");}
}
