package com.marketing.businessapi.notifications;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

@Component
class AiAvailability {
    private final RestClient client;
    private final Inbox inbox;
    private final String admin;
    private int failures;

    AiAvailability(Inbox inbox,@Value("${APP_ADMIN_USER_ID:}") String admin,
                   @Value("${ai-orchestrator.base-url:http://localhost:8000}") String base) {
        this.inbox=inbox;
        this.admin=admin.strip();
        var transport=new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(2000);
        transport.setReadTimeout(2000);
        client=RestClient.builder().baseUrl(base).requestFactory(transport).build();
    }

    record Health(String status) {}

    @Scheduled(initialDelay=30000,fixedDelay=30000)
    void check() {
        if(admin.isBlank())return;
        try {
            var health=client.get().uri("/health").retrieve().body(Health.class);
            if (health!=null && "ok".equals(health.status())) {
                failures=0;
                return;
            }
        } catch (RestClientException unavailable) {
            // A single missed probe during a restart does not warrant a notification.
        }
        if (++failures==2) inbox.send(new Inbox.Scope("p:"+admin,null),admin,"health:"+UUID.randomUUID(),"SERVICE","AI 服务异常",
                "连续两次健康检查失败，请检查 AI 编排服务。","/tasks",true);
    }
}
