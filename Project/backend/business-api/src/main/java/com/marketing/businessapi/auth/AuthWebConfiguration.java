/*
 * 文件职责：Spring MVC 配置类，为业务接口注册会话鉴权拦截器。
 * 主要内容：在 session-enabled 开启且数据库可用时，将 SessionInterceptor 挂载到 /api/v1/** 并排除 /api/v1/auth/**。
 */
package com.marketing.businessapi.auth;
import com.marketing.businessapi.workspace.WorkspaceInterceptor;
import com.marketing.businessapi.organization.OrganizationAccess;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.config.annotation.*;
@Configuration
public class AuthWebConfiguration implements WebMvcConfigurer {
 private final ObjectProvider<JdbcTemplate> jdbc;
 private final boolean sessionEnabled;
 private final ObjectProvider<OrganizationAccess> access;
 private final ObjectProvider<AdministratorAccess> admins;
 public AuthWebConfiguration(ObjectProvider<JdbcTemplate> jdbc,@Value("${app.auth.session-enabled:true}") boolean sessionEnabled,
     ObjectProvider<OrganizationAccess> access,ObjectProvider<AdministratorAccess> admins) {
   this.access=access;
   this.admins=admins;
   this.jdbc=jdbc;this.sessionEnabled=sessionEnabled;}
 @Override public void addInterceptors(InterceptorRegistry registry){JdbcTemplate template=jdbc.getIfAvailable();if(sessionEnabled && template!=null) {
    registry.addInterceptor(new SessionInterceptor(template)).addPathPatterns("/api/v1/**").excludePathPatterns("/api/v1/auth/**");
    registry.addInterceptor(new WorkspaceInterceptor(access.getIfAvailable(),admins.getIfAvailable(),template))
        .addPathPatterns("/api/v1/**").excludePathPatterns("/api/v1/auth/**");
  }
 }
}
