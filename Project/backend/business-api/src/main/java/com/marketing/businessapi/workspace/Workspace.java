package com.marketing.businessapi.workspace;

import java.util.HashSet;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Immutable per-request identity. The client can select a membership, never roles. */
public final class Workspace {
    private Workspace() {}
    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();

    public record Context(String id, String name, String userId, String departmentId,
                          Set<String> roles, Set<String> permissions, boolean platformAdmin) {
        public String key() { return "personal".equals(id) ? "p:" + userId : "o:" + id; }
    }

    public static Context personal(String user, boolean platform) {
        return team("personal", "我的个人空间", user, null, Set.of(), platform);
    }

    public static Context team(String id, String name, String user, String dept, Set<String> roles, boolean platform) {
        boolean personal = "personal".equals(id);
        boolean owner = roles.contains("OWNER");
        boolean manager = owner || roles.contains("ADMIN");
        boolean create = personal || manager || roles.contains("CREATOR");
        boolean catalog = personal || manager || roles.contains("CATALOG");
        boolean operate = personal || manager || roles.contains("OPERATOR");
        boolean review = !personal && (manager || roles.contains("REVIEWER"));
        var rights = new HashSet<>(Set.of("catalog.read","material.read","knowledge.read"));
        if (platform) rights.add("platform");
        if (owner) rights.add("owner");
        if (manager) rights.add("manage");
        if (catalog || create || operate || review) rights.addAll(Set.of("dashboard","campaign.read"));
        if (catalog || create || operate) rights.add("material.write");
        if (catalog) rights.addAll(Set.of("catalog.write","knowledge.write","knowledge.publish"));
        if (operate) rights.add("campaign.write");
        if (operate && !personal) rights.add("publish");
        if (review) rights.addAll(Set.of("review","knowledge.review"));
        if (create || operate || review) rights.addAll(Set.of("task.read","workflow.read"));
        if (create) rights.addAll(Set.of("create","task.write","workflow.write"));
        return new Context(id,name,user,dept,Set.copyOf(roles),Set.copyOf(rights),platform);
    }

    public static void bind(Context context) { CURRENT.set(context); }
    public static void clear() { CURRENT.remove(); }
    public static Context current() { return CURRENT.get(); }
    public static String id() { return current().id(); }
    public static boolean personal() { return current() != null && "personal".equals(id()); }
    public static String key() { return current() == null ? "" : current().key(); }
    public static String user() { return current() == null ? "" : current().userId(); }
    public static String department() { return current() == null ? null : current().departmentId(); }
    public static boolean has(String role) { return current() != null && current().roles().contains(role); }
    public static boolean manager() { return has("ADMIN") || has("OWNER"); }
    public static boolean can(String right) { return current() != null && current().permissions().contains(right); }
    public static String limit() { return has("ADMIN") ? department() : null; }
    public static boolean ownTasksOnly() { return has("CREATOR") && !can("publish") && !can("review"); }
    public static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"当前工作空间没有此操作权限");
    }

    /** Keep the original space even if a different tab changes workspace before execution. */
    public static Runnable capture(Runnable job) {
        Context saved = current();
        return () -> {
            Context previous = current();
            try { bind(saved); job.run(); }
            finally { if (previous == null) clear(); else bind(previous); }
        };
    }
}
