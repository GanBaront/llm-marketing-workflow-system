package com.marketing.businessapi.workflow;

import java.util.UUID;

public final class WorkflowPreview {
    private WorkflowPreview() {}

    public static String taskId(UUID project) {
        String prefix = project == null ? "gen_" : prefix(project);
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    public static String prefix(UUID project) {
        return "wf_" + project.toString().replace("-", "") + "_";
    }
}
