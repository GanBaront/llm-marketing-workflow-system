package com.marketing.businessapi.organization;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static com.marketing.businessapi.organization.OrganizationAccess.*;
import static com.marketing.businessapi.workspace.Workspace.id;
import static com.marketing.businessapi.workspace.Workspace.user;
import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/v1/organizations")
@Transactional
public class OrganizationController {
    private static final List<String> DEFAULT_DEPARTMENTS = List.of(
            "总经理办公室", "综合管理部", "商品管理部", "内容创作部", "内容审核部", "营销运营部", "综合事务部");
    private final JdbcTemplate db;
    private final OrganizationAccess access;

    public OrganizationController(JdbcTemplate db, OrganizationAccess access) {
        this.db = db;
        this.access = access;
    }

    public record Name(@NotBlank @Size(max=60) String name) {}
    public record Organization(String id, String name, String departmentId, Set<String> roles) {}
    public record Department(String id, String name) {}
    public record Member(String userId, String account, String nickname, Set<String> roles, String departmentId) {}
    public record Assignment(@NotEmpty @Size(max=4) Set<@NotBlank String> roles, @Size(max=64) String departmentId) {}
    public record Transfer(@NotBlank @Size(max=64) String userId) {}
    public record Log(String actor, String action, String detail, String createdAt) {}
    public record Invitation(String id, String departmentId, String expiresAt, int maxUses,
                             int usedCount, boolean revoked, boolean expired) {}
    public record Management(List<Member> members, List<Department> departments, List<Invitation> invites, List<Log> logs) {}

    @GetMapping
    public List<Organization> list(@RequestAttribute("authenticatedUserId") String viewer) {
        return db.query("""
                SELECT o.id,o.name,m.department_id,m.roles FROM org_members m JOIN organizations o ON o.id=m.organization_id
                WHERE m.user_id=? AND o.dissolved_at IS NULL ORDER BY m.joined_at,o.id
                """, (r,i) -> new Organization(r.getString(1),r.getString(2),r.getString(3),Set.of(r.getString(4).split(","))),
                viewer);
    }

    @PostMapping
    public Organization create(@RequestAttribute("authenticatedUserId") String creator, @Valid @RequestBody Name input) {
        String key = UUID.randomUUID().toString();
        String name = input.name().strip();
        db.update("INSERT INTO organizations(id,name) VALUES(?,?)",key,name);
        db.batchUpdate("INSERT INTO org_departments(id,organization_id,name) VALUES(?,?,?)",
                DEFAULT_DEPARTMENTS.stream().map(dept -> new Object[]{UUID.randomUUID().toString(),key,dept}).toList());
        db.update("INSERT INTO org_members(organization_id,user_id,roles) VALUES(?,?,'OWNER')",key,creator);
        access.log(key,creator,null,"创建组织",name);
        return new Organization(key,name,null,Set.of("OWNER"));
    }

    @GetMapping("/manage")
    public Management manage() {
        Membership actor = access.find(id(),user());
        require(actor != null && actor.manager());
        String scope = actor.departmentId();
        var members = db.query("""
                SELECT u.user_id,u.account,COALESCE(s.nickname,''),m.roles,m.department_id FROM org_members m
                JOIN users u ON u.user_id=m.user_id LEFT JOIN user_settings s ON s.user_id=u.user_id
                WHERE m.organization_id=? AND (? IS NULL OR m.department_id=?)
                ORDER BY m.roles='OWNER' DESC,m.roles='ADMIN' DESC,m.joined_at,m.user_id
                """,(r,i) -> new Member(r.getString(1),r.getString(2),r.getString(3),
                Set.of(r.getString(4).split(",")),r.getString(5)),id(),scope,scope);
        var departments = db.query("""
                SELECT id,name FROM org_departments WHERE organization_id=? AND (? IS NULL OR id=?) ORDER BY name
                """,(r,i) -> new Department(r.getString(1),r.getString(2)),id(),scope,scope);
        var invites = db.query("""
                SELECT id,department_id,DATE_FORMAT(expires_at,'%Y-%m-%d %H:%i:%s'),max_uses,used_count,
                    revoked_at IS NOT NULL,expires_at<=NOW(3) FROM org_invites
                WHERE organization_id=? AND (? IS NULL OR department_id=?) ORDER BY created_at DESC,id
                """,(r,i) -> new Invitation(r.getString(1),r.getString(2),r.getString(3),r.getInt(4),
                r.getInt(5),r.getBoolean(6),r.getBoolean(7)),id(),scope,scope);
        var logs = db.query("""
                SELECT COALESCE(NULLIF(s.nickname,''),u.account),l.action,l.detail,DATE_FORMAT(l.created_at,'%Y-%m-%d %H:%i:%s')
                FROM org_logs l JOIN users u ON u.user_id=l.actor_id LEFT JOIN user_settings s ON s.user_id=u.user_id
                WHERE l.organization_id=? AND (? IS NULL OR l.department_id=?) ORDER BY l.id DESC LIMIT 100
                """,(r,i) -> new Log(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),id(),scope,scope);
        return new Management(members,departments,invites,logs);
    }

    @PostMapping("/departments")
    public Department department(@Valid @RequestBody Name input) {
        access.lockActor(id(),user()).checkDepartment(null);
        String key = UUID.randomUUID().toString();
        String name = input.name().strip();
        try {
            db.update("INSERT INTO org_departments(id,organization_id,name) VALUES(?,?,?)", key,id(),name);
        } catch (DuplicateKeyException ex) { throw conflict("部门名称已存在"); }
        access.log(id(),user(),key,"新增部门",name);
        return new Department(key,name);
    }

    @PutMapping("/departments/{department}")
    @ResponseStatus(NO_CONTENT)
    public void rename(@PathVariable String department, @Valid @RequestBody Name input) {
        access.lockActor(id(),user()).checkDepartment(null);
        access.validateDepartment(id(),department);
        String name = input.name().strip();
        try {
            db.update("UPDATE org_departments SET name=? WHERE organization_id=? AND id=?",name,id(),department);
        } catch (DuplicateKeyException ex) { throw conflict("部门名称已存在"); }
        access.log(id(),user(),department,"修改部门名称",name);
    }

    @DeleteMapping("/departments/{department}")
    @ResponseStatus(NO_CONTENT)
    public void removeDepartment(@PathVariable String department) {
        access.lockActor(id(),user()).checkDepartment(null);
        access.validateDepartment(id(),department);
        if (Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM org_members WHERE organization_id=? AND department_id=?)",
                Boolean.class,id(),department))) throw conflict("请先将该部门的成员移出");
        db.update("""
                UPDATE org_invites SET revoked_at=COALESCE(revoked_at,NOW(3)),department_id=NULL
                WHERE organization_id=? AND department_id=?
                """,id(),department);
        String name = db.queryForObject("SELECT name FROM org_departments WHERE organization_id=? AND id=?",
                String.class,id(),department);
        db.update("DELETE FROM org_departments WHERE organization_id=? AND id=?",id(),department);
        access.log(id(),user(),null,"移除部门",name);
    }

    @PutMapping("/members/{target}")
    @ResponseStatus(NO_CONTENT)
    public void change(@PathVariable String target, @Valid @RequestBody Assignment input) {
        Membership actor = access.lockActor(id(),user());
        require(actor.manager());
        Membership member = access.target(id(),target);
        actor.checkChange(user(),target,member,input.departmentId(),input.roles());
        access.validateDepartment(id(),input.departmentId());
        if (member.manager() && (!input.roles().contains("ADMIN") ||
                !Objects.equals(member.departmentId(),input.departmentId()))) revokeIssued(target);
        db.update("UPDATE org_members SET roles=?,department_id=? WHERE organization_id=? AND user_id=?",
                String.join(",",new TreeSet<>(input.roles())),input.departmentId(),id(),target);
        String roles = String.join("、",input.roles().stream().sorted().map(OrganizationController::roleName).toList());
        access.log(id(),user(),input.departmentId(),"调整成员权限",display(target)+" · "+roles);
    }

    @DeleteMapping("/members/{target}")
    @ResponseStatus(NO_CONTENT)
    public void remove(@PathVariable String target) {
        Membership actor = access.lockActor(id(),user());
        require(actor.manager());
        Membership member = access.target(id(),target);
        actor.checkChange(user(),target,member,member.departmentId(),Set.of("MEMBER"));
        detach(target,member.departmentId(),"移除成员");
    }

    @PostMapping("/leave")
    @ResponseStatus(NO_CONTENT)
    public void leave() {
        Membership actor = access.lockActor(id(),user());
        require(!actor.owner());
        detach(user(),actor.departmentId(),"退出组织");
    }

    @PostMapping("/transfer")
    @ResponseStatus(NO_CONTENT)
    public void transfer(@Valid @RequestBody Transfer input) {
        require(access.lockActor(id(),user()).owner() && !user().equals(input.userId()));
        if (access.find(id(),input.userId()) == null) throw missing();
        db.update("UPDATE org_members SET roles='ADMIN' WHERE organization_id=? AND user_id=?",id(),user());
        db.update("UPDATE org_members SET roles='OWNER',department_id=NULL WHERE organization_id=? AND user_id=?",
                id(),input.userId());
        access.log(id(),user(),null,"转让组织",display(input.userId()));
    }

    @PostMapping("/dissolve")
    @ResponseStatus(NO_CONTENT)
    public void dissolve(@Valid @RequestBody Name input) {
        Membership actor = access.lockActor(id(),user());
        require(actor.owner());
        if (!actor.name().equals(input.name().strip()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"组织名称不匹配");
        db.update("UPDATE organizations SET dissolved_at=NOW(3) WHERE id=?",id());
        db.update("UPDATE org_invites SET revoked_at=NOW(3) WHERE organization_id=? AND revoked_at IS NULL",id());
        access.log(id(),user(),null,"解散组织",actor.name());
    }

    private void detach(String target, String department, String action) {
        revokeIssued(target);
        db.update("DELETE FROM org_members WHERE organization_id=? AND user_id=?",id(),target);
        access.log(id(),user(),department,action,display(target));
    }

    private void revokeIssued(String target) {
        db.update("UPDATE org_invites SET revoked_at=NOW(3) WHERE organization_id=? AND creator_id=? AND revoked_at IS NULL",
                id(),target);
    }

    private String display(String target) {
        return db.queryForObject("SELECT COALESCE(NULLIF(nickname,''),?) FROM users LEFT JOIN user_settings USING(user_id) WHERE user_id=?",
                String.class,target,target);
    }

    private static String roleName(String role) {
        return switch (role) {
            case "ADMIN" -> "组织管理员";
            case "CATALOG" -> "商品资料管理员";
            case "CREATOR" -> "内容创作者";
            case "REVIEWER" -> "内容审核员";
            case "OPERATOR" -> "运营发布员";
            default -> "普通成员";
        };
    }
}
