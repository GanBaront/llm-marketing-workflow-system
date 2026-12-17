package com.marketing.businessapi.organization;

import com.marketing.businessapi.workspace.Workspace;
import com.marketing.businessapi.organization.OrganizationController.*;
import com.marketing.businessapi.organization.InviteController.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="ORGANIZATION_TEST_MYSQL", matches="true")
class OrganizationIT {
    private final DriverManagerDataSource ds = new DriverManagerDataSource(
            System.getenv("DB_URL"), System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"));
    private final TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
    private final JdbcTemplate db = new JdbcTemplate(ds);
    private final OrganizationAccess access = new OrganizationAccess(db);
    private final OrganizationController org = new OrganizationController(db,access);
    private final InviteController invites = new InviteController(db,access);
    private final String boss = uid(), lead = uid(), staff = uid(), outsider = uid();

    @AfterEach void clear() { Workspace.clear(); }

    @Test void newOrganizationsHaveIndependentEditableDepartmentsWithoutRestrictingManagers() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String team = start();
            Set<String> expected = Set.of("总经理办公室","综合管理部","商品管理部","内容创作部",
                    "内容审核部","营销运营部","综合事务部");
            var departments = org.manage().departments();
            assertEquals(expected, Set.copyOf(departments.stream().map(Department::name).toList()));
            assertEquals(7, departments.size());
            assertTrue(access.find(team,boss).owner());
            assertNull(access.find(team,boss).departmentId());

            var admin = departments.stream().filter(d -> d.name().equals("综合管理部")).findFirst().orElseThrow();
            assertEquals(Set.of("MEMBER"), invites.join(lead,invites.issue(new Issue(admin.id(),1,1))).roles());
            org.change(lead,new Assignment(Set.of("ADMIN"),null));
            as(team,lead);
            assertNull(access.find(team,lead).departmentId());
            assertEquals(7,org.manage().departments().size());
            org.rename(admin.id(),new Name("团队管理部"));
            assertTrue(org.manage().departments().contains(new Department(admin.id(),"团队管理部")));

            String other = org.create(lead,new Name("其他组织")).id();
            as(other,lead);
            var otherDepartments = org.manage().departments();
            assertEquals(expected, Set.copyOf(otherDepartments.stream().map(Department::name).toList()));
            assertTrue(Collections.disjoint(departments.stream().map(Department::id).toList(),
                    otherDepartments.stream().map(Department::id).toList()));
            assertEquals(404,denied(() -> org.rename(admin.id(),new Name("跨组织修改"))));
        });
    }

    @Test void invitationRoleAndDataBoundaries() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String team = start();
            String sales = org.department(new Name("销售部")).id();
            String design = org.department(new Name("设计部")).id();
            Code code = invites.issue(new Issue(design,3,3));
            assertEquals("设计部",invites.preview(code).departmentName());
            assertEquals(Set.of("MEMBER"),invites.join(lead,code).roles());
            assertEquals(409,denied(() -> invites.join(lead,code)));
            invites.join(staff,code);
            invites.join(outsider,invites.issue(new Issue(sales,3,1)));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM org_invites WHERE code_hash=?",Integer.class,code.code()));
            assertFalse(org.manage().logs().toString().contains(code.code()));
            assertNull(access.find(team.toUpperCase(Locale.ROOT),staff));
            org.change(lead,new Assignment(Set.of("ADMIN"),design));
            as(team,lead);
            assertEquals(2,org.manage().members().size());
            assertEquals(1,org.manage().departments().size());
            assertEquals(1,org.manage().invites().size());
            assertEquals(403,denied(() -> org.change(outsider,new Assignment(Set.of("CREATOR"),design))));
            assertEquals(403,denied(() -> org.change(staff,new Assignment(Set.of("ADMIN"),design))));
            assertEquals(403,denied(() -> org.remove(boss)));
            assertEquals(403,denied(() -> org.department(new Name("新部门"))));
            assertEquals(403,denied(() -> invites.issue(new Issue(null,2,2))));
            var scopedCode = invites.issue(new Issue(design,2,1));
            org.change(staff,new Assignment(Set.of("CREATOR","REVIEWER"),design));
            assertEquals(Set.of("CREATOR","REVIEWER"),access.find(team,staff).roles());
            as(team,boss);
            org.change(lead,new Assignment(Set.of("MEMBER"),design));
            assertEquals(404,denied(() -> invites.preview(scopedCode)));
            org.remove(staff);
            assertNull(access.find(team,staff));
            assertTrue(org.list(staff).isEmpty());
            as(team,lead);
            assertEquals(403,denied(org::manage));
            org.leave();
            assertNull(access.find(team,lead));
            as(team,boss);
            assertEquals(403,denied(org::leave));
            org.transfer(new Transfer(outsider));
            assertTrue(access.find(team,outsider).owner());
            assertEquals(Set.of("ADMIN"),access.find(team,boss).roles());
            assertEquals(403,denied(() -> org.dissolve(new Name("组织"))));
            as(team,outsider);
            org.dissolve(new Name("组织"));
            assertNull(access.find(team,boss));
            assertTrue(org.list(outsider).isEmpty());
            assertEquals(404,denied(() -> invites.preview(code)));
        });
    }

    @Test void crossOrganizationAndInvitationLifecycle() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String team = start();
            String department = org.department(new Name("设计部")).id();
            var scoped = invites.issue(new Issue(department,2,1));
            org.removeDepartment(department);
            assertEquals(404,denied(() -> invites.join(lead,scoped)));
            var expired = invites.issue(new Issue(null,1,1));
            db.update("UPDATE org_invites SET expires_at=NOW() WHERE organization_id=?",team);
            assertEquals(404,denied(() -> invites.preview(expired)));
            var revoked = invites.issue(new Issue(null,3,1));
            String inviteId = org.manage().invites().stream().filter(i -> !i.expired() && !i.revoked()).findFirst().orElseThrow().id();
            String other = org.create(lead,new Name("其他组织")).id();
            as(other,lead);
            String foreign = org.department(new Name("外部部门")).id();
            assertEquals(404,denied(() -> invites.revoke(inviteId)));
            as(team,boss);
            assertEquals(404,denied(() -> org.removeDepartment(foreign)));
            assertEquals(404,denied(() -> invites.issue(new Issue(foreign,1,1))));
            assertEquals(404,denied(() -> org.transfer(new Transfer(lead))));
            invites.revoke(inviteId);
            assertEquals(404,denied(() -> invites.join(lead,revoked)));
            assertNull(access.find(team,lead));
        });
    }

    @Test void singleUseCodeCanOnlyCreateOneMembershipUnderContention() throws Exception {
        String team = tx.execute(s -> start());
        try (var pool = Executors.newFixedThreadPool(2)) {
            Code code = tx.execute(s -> invites.issue(new Issue(null,1,1)));
            var gate = new CyclicBarrier(2);
            var results = new ArrayList<Future<Integer>>();
            for (String user : List.of(lead,staff)) results.add(pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                try {
                    tx.execute(s -> invites.join(user,code));
                    return 200;
                } catch (ResponseStatusException ex) {
                    return ex.getStatusCode().value();
                }
            }));
            assertEquals(Set.of(200,404),Set.of(results.get(0).get(),results.get(1).get()));
            assertEquals(2,org.manage().members().size());
        } finally {
            tx.executeWithoutResult(status -> {
                for (String table : List.of("org_logs","org_invites","org_members","org_departments"))
                    db.update("DELETE FROM "+table+" WHERE organization_id=?",team);
                db.update("DELETE FROM organizations WHERE id=?",team);
                db.update("DELETE FROM users WHERE user_id IN (?,?,?,?)",boss,lead,staff,outsider);
            });
        }
    }

    private String start() {
        for (String user : List.of(boss,lead,staff,outsider))
            db.update("""
                INSERT INTO users(user_id,account,account_type,password_hash,terms_accepted_at,privacy_accepted_at)
                VALUES(?,?,'USERNAME',?,NOW(),NOW())
                """,user,user,uid());
        String id = org.create(boss,new Name("组织")).id();
        as(id,boss);
        return id;
    }

    private void as(String team,String user) {
        var m = access.find(team,user);
        Workspace.bind(Workspace.team(team,m.name(),user,m.departmentId(),m.roles(),false));
    }

    private static String uid() { return "usr_" + UUID.randomUUID(); }
    private static int denied(Runnable action) {
        return assertThrows(ResponseStatusException.class,action::run).getStatusCode().value();
    }
}
