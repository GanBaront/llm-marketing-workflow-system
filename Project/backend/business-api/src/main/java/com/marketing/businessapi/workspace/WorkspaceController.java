package com.marketing.businessapi.workspace;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WorkspaceController {
    @GetMapping("/api/v1/workspace")
    public Workspace.Context current() {
        return Workspace.current();
    }
}
