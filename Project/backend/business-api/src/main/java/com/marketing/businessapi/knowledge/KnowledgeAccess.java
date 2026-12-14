/*
 * 文件职责：知识库的访问权限组件，根据配置的审核人/发布人 ID 列表判定用户角色。
 * 主要内容：从 app.knowledge.reviewer-ids/publisher-ids 配置解析 ID 集合，viewer() 方法校验登录态并返回带 canReview/canPublish 权限的 Viewer。
 */
package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.auth.AdministratorAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class KnowledgeAccess {
    private final AdministratorAccess administrators;
    private final Set<String> reviewers;
    private final Set<String> publishers;

    public KnowledgeAccess(@Value("${app.knowledge.reviewer-ids:}") String reviewers,
                           @Value("${app.knowledge.publisher-ids:}") String publishers, AdministratorAccess administrators) {
        this.administrators = administrators;
        this.reviewers = ids(reviewers);
        this.publishers = ids(publishers);
    }

    public KnowledgeModels.Viewer viewer(String id) {
        if (id == null || id.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        boolean admin = isAdministrator(id);
        return new KnowledgeModels.Viewer(id, admin || administrators.permission(id,true,reviewers.contains(id)),
                admin || administrators.permission(id,false,publishers.contains(id)));
    }

    boolean isAdministrator(String id) { return administrators.includes(id); }

    private static Set<String> ids(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }
}
