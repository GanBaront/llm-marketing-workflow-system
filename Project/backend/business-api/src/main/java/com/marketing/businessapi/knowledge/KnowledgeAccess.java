package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.workspace.Workspace;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class KnowledgeAccess {
    public KnowledgeModels.Viewer viewer(String id) {
        if (id == null || id.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        Workspace.require(id.equals(Workspace.user()));
        return new KnowledgeModels.Viewer(id,Workspace.can("knowledge.review"),Workspace.can("knowledge.publish"));
    }
}
