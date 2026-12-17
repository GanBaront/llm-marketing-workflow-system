package com.marketing.businessapi.organization;

import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class OrganizationAccess {
    private final JdbcTemplate db;

    public OrganizationAccess(JdbcTemplate db) {
        this.db = db;
    }

    public record Membership(String name, String departmentId, Set<String> roles) {
        private static final Set<String> BUSINESS = Set.of("CATALOG","CREATOR","REVIEWER","OPERATOR");

        boolean owner() { return roles.contains("OWNER"); }
        boolean manager() { return owner() || roles.contains("ADMIN"); }

        void checkDepartment(String department) {
            require(manager() && (departmentId == null || departmentId.equals(department)));
        }

        void checkChange(String actorId, String targetId, Membership target, String department, Set<String> requested) {
            checkDepartment(target.departmentId());
            checkDepartment(department);
            require(!actorId.equals(targetId) && !target.owner() && (owner() || !target.manager()));
            if (requested.equals(Set.of("ADMIN"))) {
                require(owner());
            } else if (!requested.equals(Set.of("MEMBER")) && (requested.isEmpty() || !BUSINESS.containsAll(requested))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择有效的业务角色");
            }
        }
    }

    public Membership find(String organizationId, String userId) {
        return lookup(organizationId,userId,true);
    }

    // 所有变更先锁同一组织，再读取最新权限，避免降权与授权、退出与转让并发时沿用旧会话权限。
    void lock(String id) {
        if (db.queryForList("SELECT id FROM organizations WHERE id=BINARY ? AND dissolved_at IS NULL FOR UPDATE",
                String.class,id).isEmpty()) throw missing();
    }

    Membership lockActor(String id, String user) {
        lock(id);
        Membership actor = find(id,user);
        require(actor != null);
        return actor;
    }

    Membership target(String id, String user) {
        Membership target = lookup(id,user,false);
        if (target == null) throw missing();
        return target;
    }

    private Membership lookup(String id, String user, boolean activeOnly) {
        return db.query("""
                SELECT o.name,m.department_id,m.roles FROM org_members m
                JOIN organizations o ON o.id=m.organization_id
                JOIN users u ON u.user_id=m.user_id
                WHERE m.organization_id=BINARY ? AND m.user_id=BINARY ? AND o.dissolved_at IS NULL
                """ + (activeOnly ? " AND u.status='ACTIVE'" : ""),
                (r,i) -> new Membership(r.getString(1),r.getString(2),Set.of(r.getString(3).split(","))),
                id,user).stream().findFirst().orElse(null);
    }

    void validateDepartment(String id, String department) {
        if (department != null && db.queryForList(
                "SELECT id FROM org_departments WHERE organization_id=? AND id=BINARY ?",
                String.class,id,department).isEmpty()) throw missing();
    }

    void log(String id, String user, String department, String action, String detail) {
        db.update("INSERT INTO org_logs(organization_id,actor_id,department_id,action,detail) VALUES(?,?,?,?,?)",
                id,user,department,action,detail);
    }

    static void require(boolean allowed) {
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"无权执行此组织操作");
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,"组织或记录不存在");
    }

    static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT,reason);
    }
}
