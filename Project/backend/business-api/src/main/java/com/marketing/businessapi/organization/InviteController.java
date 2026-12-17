package com.marketing.businessapi.organization;

import com.marketing.businessapi.organization.OrganizationController.Organization;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static com.marketing.businessapi.organization.OrganizationAccess.*;
import static com.marketing.businessapi.workspace.Workspace.id;
import static com.marketing.businessapi.workspace.Workspace.user;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1/organizations")
public class InviteController {
    private final JdbcTemplate db;
    private final OrganizationAccess access;
    private final SecureRandom random = new SecureRandom();

    public InviteController(JdbcTemplate db, OrganizationAccess access) {
        this.db = db;
        this.access = access;
    }

    public record Issue(@Size(max=64) String departmentId, @Min(1) @Max(30) int days, @Min(1) @Max(500) int maxUses) {}
    public record Code(@NotBlank @Size(max=64) String code) {}
    public record Preview(String name, String departmentName, String expiresAt) {}
    private record Offer(String id, String organization, String department, Preview preview) {}

    @Transactional
    @PostMapping("/invites")
    public Code issue(@Valid @RequestBody Issue input) {
        access.lockActor(id(),user()).checkDepartment(input.departmentId());
        access.validateDepartment(id(),input.departmentId());
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.update("""
                INSERT INTO org_invites(id,organization_id,department_id,creator_id,code_hash,expires_at,max_uses)
                VALUES(?,?,?,?,?,DATE_ADD(NOW(3),INTERVAL ? DAY),?)
                """,UUID.randomUUID().toString(),id(),input.departmentId(),user(),hash(code),input.days(),input.maxUses());
        access.log(id(),user(),input.departmentId(),"生成邀请码",input.days()+" 天有效 · 最多 "+input.maxUses()+" 次");
        return new Code(code);
    }

    @Transactional
    @DeleteMapping("/invites/{inviteId}")
    @ResponseStatus(NO_CONTENT)
    public void revoke(@PathVariable String inviteId) {
        Membership actor = access.lockActor(id(),user());
        require(actor.manager());
        var rows = db.queryForList("SELECT department_id FROM org_invites WHERE organization_id=? AND id=?",
                String.class,id(),inviteId);
        if (rows.isEmpty()) throw missing();
        actor.checkDepartment(rows.getFirst());
        if (db.update("UPDATE org_invites SET revoked_at=NOW(3) WHERE organization_id=? AND id=? AND revoked_at IS NULL",
                id(),inviteId) > 0)
            access.log(id(),user(),rows.getFirst(),"撤销邀请码","邀请码已失效");
    }

    @PostMapping("/preview")
    public Preview preview(@Valid @RequestBody Code input) {
        return active(hash(input.code()),false).preview();
    }

    @Transactional
    @PostMapping("/join")
    public Organization join(@RequestAttribute("authenticatedUserId") String member, @Valid @RequestBody Code input) {
        String digest = hash(input.code());
        String organization = db.queryForList("SELECT organization_id FROM org_invites WHERE code_hash=?",String.class,digest)
                .stream().findFirst().orElseThrow(InviteController::invalid);
        // 与撤销、移除、授权保持相同加锁顺序；重新检查时使用当前读，不沿用事务快照。
        access.lock(organization);
        Offer offer = active(digest,true);
        try {
            db.update("INSERT INTO org_members(organization_id,user_id,department_id,roles) VALUES(?,?,?,'MEMBER')",
                    organization,member,offer.department());
        } catch (DuplicateKeyException ex) { throw conflict("你已加入该组织"); }
        db.update("UPDATE org_invites SET used_count=used_count+1 WHERE id=?",offer.id());
        access.log(organization,member,offer.department(),"加入组织","通过邀请码加入");
        return new Organization(organization,offer.preview().name(),offer.department(),Set.of("MEMBER"));
    }

    private Offer active(String digest, boolean lock) {
        return db.query("""
                SELECT i.id,i.organization_id,i.department_id,o.name,d.name,DATE_FORMAT(i.expires_at,'%Y-%m-%d %H:%i:%s')
                FROM org_invites i JOIN organizations o ON o.id=i.organization_id
                LEFT JOIN org_departments d ON d.id=i.department_id AND d.organization_id=i.organization_id
                WHERE i.code_hash=? AND i.revoked_at IS NULL AND o.dissolved_at IS NULL
                AND i.expires_at>NOW(3) AND i.used_count<i.max_uses
                """ + (lock ? " FOR UPDATE" : ""),
                (r,i) -> new Offer(r.getString(1),r.getString(2),r.getString(3),
                        new Preview(r.getString(4),r.getString(5),r.getString(6))),digest)
                .stream().findFirst().orElseThrow(InviteController::invalid);
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(NOT_FOUND,"邀请码无效、已过期或已用完");
    }

    private static String hash(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(code.strip().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
