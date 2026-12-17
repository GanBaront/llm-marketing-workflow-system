package com.marketing.businessapi.workspace;

import com.marketing.businessapi.auth.AdministratorAccess;
import com.marketing.businessapi.organization.OrganizationAccess;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import java.util.Map;
import java.util.Set;

/** Authorize the route chosen by Spring, including encoded paths and HEAD requests. */
public class WorkspaceInterceptor implements HandlerInterceptor {
    private final OrganizationAccess organizations;
    private final AdministratorAccess admins;
    private final JdbcTemplate db;

    public WorkspaceInterceptor(OrganizationAccess organizations, AdministratorAccess admins, JdbcTemplate db) {
        this.organizations = organizations;
        this.admins = admins;
        this.db = db;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Workspace.clear();
        String user = (String) request.getAttribute("authenticatedUserId");
        Workspace.require(user != null);
        String pattern = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        Workspace.require(pattern != null && pattern.startsWith("/api/v1/"));
        String path = pattern.substring("/api/v1/".length());
        if (Set.of("organizations","organizations/join","organizations/preview").contains(path)) return true;
        String id = request.getHeader("X-Workspace-Id");
        if (path.equals("materials/{id}/file") && id == null) id = request.getParameter("workspaceId");
        response.setHeader("Cache-Control","private, no-store");
        boolean platform = admins.includes(user);
        Workspace.Context context;
        if (id == null || id.equals("personal")) {
            context = Workspace.personal(user,platform);
        } else {
            var member = organizations.find(id,user);
            Workspace.require(member != null);
            context = Workspace.team(id,member.name(),user,member.departmentId(),member.roles(),platform);
        }
        Workspace.bind(context);
        try {
            boolean read = Set.of("GET","HEAD").contains(request.getMethod());
            String module = path.split("/",2)[0];
            boolean permitted = switch (module) {
                case "workspace" -> true;
                case "settings" -> !path.startsWith("settings/admin") || platform;
                case "organizations" -> !Workspace.personal();
                case "notifications" -> !path.equals("notifications/workflow") || Workspace.can("workflow.write");
                case "dashboard" -> Workspace.can("dashboard");
                case "brands","management","products","product-facts" -> allowed("catalog",read);
                case "campaigns" -> allowed("campaign",read);
                case "knowledge" -> path.endsWith("/actions") || allowed("knowledge",read);
                case "materials" -> allowed("material",read);
                case "generation-tasks" -> allowed("task",read);
                case "creative-projects" -> allowed("workflow",read);
                case "image-tools","product-images","tool-tasks","remix" -> Workspace.can("create");
                case "reviews" -> path.endsWith("/publish") ? Workspace.personal() || Workspace.can("publish")
                        : Workspace.can("review") || (read && Workspace.can("publish"));
                default -> false;
            };
            Workspace.require(permitted);
            if (request.getParameter("workflowProject") != null && (module.equals("generation-tasks") || module.equals("tool-tasks"))) {
                Workspace.require(Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM creative_projects WHERE id=? AND space_id=?
                        AND (owner_id=? OR ?) AND (? IS NULL OR space_department=?))
                    """,Boolean.class,request.getParameter("workflowProject"),Workspace.key(),user,Workspace.manager(),
                    Workspace.limit(),Workspace.limit())));
            }
            Map<String,String> vars = (Map<String,String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
            if (vars != null && !vars.isEmpty()) {
                String target = vars.getOrDefault("id",vars.get("taskId"));
                if (module.equals("generation-tasks") && target != null)
                    Resources.task(db,target,!read || path.endsWith("deletion-preview"));
                if (module.equals("materials") && !read && target != null)
                    Resources.editAsset(db,target);
            }
            return true;
        } catch (RuntimeException ex) {
            Workspace.clear();
            throw ex;
        }
    }

    private static boolean allowed(String module, boolean read) {
        return Workspace.can(module + (read ? ".read" : ".write"));
    }

    @Override public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                           Object handler, Exception ex) {
        Workspace.clear();
    }
}
