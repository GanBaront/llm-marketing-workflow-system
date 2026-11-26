package com.marketing.businessapi.knowledge;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class KnowledgeAccess {
    private final Set<String> reviewers;
    private final Set<String> publishers;

    public KnowledgeAccess(@Value("${app.knowledge.reviewer-ids:}") String reviewers,
                           @Value("${app.knowledge.publisher-ids:}") String publishers) {
        this.reviewers = ids(reviewers);
        this.publishers = ids(publishers);
    }

    public KnowledgeModels.Viewer viewer(String id) {
        if (id == null || id.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        return new KnowledgeModels.Viewer(id, reviewers.contains(id), publishers.contains(id));
    }

    private static Set<String> ids(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }
}
