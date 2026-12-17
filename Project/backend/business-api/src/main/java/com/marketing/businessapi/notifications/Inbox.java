package com.marketing.businessapi.notifications;

import com.marketing.businessapi.workspace.Workspace;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
class Inbox {
    final JdbcTemplate db;
    private final NamedParameterJdbcTemplate requests;

    Inbox(JdbcTemplate db) {
        this.db = db;
        this.requests = new NamedParameterJdbcTemplate(db);
    }

    record Item(long id, String kind, String title, String body, String target, boolean urgent,
                long time, boolean unread) {}
    record Page(List<Item> items, long unread, long latest, List<String> muted) {}

    // 定时任务没有 HTTP 会话，使用业务记录保存的空间归属，不能回退到全局用户列表。
    record Scope(String space, String department) {
        static Scope current() { return new Scope(Workspace.key(), Workspace.department()); }
    }

    private static Set<String> kinds(Workspace.Context context) {
        var permissions = context.permissions();
        var allowed = new HashSet<>(Set.of("KNOW_PUBLISHED"));
        if (permissions.contains("create")) {
            allowed.addAll(List.of("COPY","IMAGE","REMIX","PHOTO","FAILED","PARTIAL",
                    "FLOW_DONE","FLOW_FAILED","FLOW_PARTIAL","FLOW_BATCH","RISK","SERVICE"));
            if (!"personal".equals(context.id())) allowed.addAll(List.of("APPROVED","REJECTED"));
        }
        if (permissions.contains("review")) allowed.add("PENDING");
        if (permissions.contains("knowledge.review")) allowed.add("KNOW_PENDING");
        if (permissions.contains("knowledge.write") && !"personal".equals(context.id())) allowed.add("KNOW_RESULT");
        if (permissions.contains("catalog.write")) allowed.add("FACT");
        if (permissions.contains("campaign.read")) allowed.addAll(List.of("START","END"));
        if (permissions.contains("platform")) allowed.add("SERVICE");
        return allowed;
    }

    void send(String owner, String key, String kind, String title, String body, String target, boolean urgent) {
        send(Scope.current(),owner,key,kind,title,body,target,urgent);
    }

    void send(Scope scope, String owner, String key, String kind, String title, String body, String target, boolean urgent) {
        if (owner == null || owner.isBlank()) return;
        deliver(scope,owner,Set.of(),key,kind,title,body,target,urgent);
    }

    void broadcast(Scope scope, Set<String> exclude, String key, String kind, String title, String body, String target) {
        deliver(scope,null,exclude,key,kind,title,body,target,false);
    }

    private void deliver(Scope scope, String owner, Set<String> exclude, String key, String kind, String title,
                         String body, String target, boolean urgent) {
        List<Workspace.Context> recipients;
        if (scope.space().startsWith("p:")) {
            String user = scope.space().substring(2);
            if (owner != null && !owner.equals(user)) return;
            recipients = List.of(Workspace.personal(user,false));
        } else if (scope.space().startsWith("o:")) {
            recipients = db.query("""
                    SELECT o.id,o.name,m.user_id,m.department_id,m.roles FROM org_members m
                    JOIN organizations o ON o.id=m.organization_id JOIN users u ON u.user_id=m.user_id
                    WHERE m.organization_id=? AND o.dissolved_at IS NULL AND u.status='ACTIVE'
                      AND (? IS NULL OR m.user_id=?) AND (m.roles<>'ADMIN' OR m.department_id IS NULL OR m.department_id=?)
                    """,(r,n)->Workspace.team(r.getString(1),r.getString(2),r.getString(3),r.getString(4),
                            Set.of(r.getString(5).split(",")),false),scope.space().substring(2),owner,owner,scope.department());
        } else return;
        for (var person : recipients) {
            String user = person.userId();
            if (exclude.contains(user) || !kinds(person).contains(kind)) continue;
            db.update("""
                INSERT INTO app_notifications(space_id,space_department,owner_id,event_key,kind,title,body,target,urgent)
                SELECT ?,?,?,?,?,?,LEFT(?,500),?,? FROM DUAL WHERE NOT EXISTS
                (SELECT 1 FROM notification_mutes WHERE owner_id=? AND kind=?)
                ON DUPLICATE KEY UPDATE id=id
                """,scope.space(),scope.department(),user,key,kind,title,body,target,urgent,user,kind);
        }
    }

    private static final String VISIBLE = """
            WHERE owner_id=:owner AND space_id=:space AND kind IN (:kinds)
              AND (:dept IS NULL OR space_department=:dept)
            """;

    private MapSqlParameterSource visibility(String user) {
        return new MapSqlParameterSource("owner",user).addValue("space",Workspace.key())
                .addValue("kinds",kinds(Workspace.current())).addValue("dept",Workspace.limit());
    }

    void read(String user, long id, boolean all) {
        requests.update("UPDATE app_notifications SET read_at=NOW(3) " + VISIBLE +
                " AND read_at IS NULL AND id" + (all?"<=:id":"=:id"),visibility(user).addValue("id",id));
    }

    Page page(String user, long before, String kind, boolean unread) {
        var params = visibility(user).addValue("before",before).addValue("kind",kind).addValue("unread",unread);
        var items = requests.query("""
            SELECT id,kind,title,body,target,urgent,UNIX_TIMESTAMP(created_at)*1000,read_at IS NULL
            FROM app_notifications
            """ + VISIBLE + """
            AND (:before=0 OR id<:before) AND (:kind='' OR kind=:kind)
            AND (:unread=0 OR read_at IS NULL) ORDER BY id DESC LIMIT 30
            """,params,(r,i)->new Item(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),
                    r.getString(5),r.getBoolean(6),r.getLong(7),r.getBoolean(8)));
        return new Page(items,
            requests.queryForObject("SELECT COUNT(*) FROM app_notifications "+VISIBLE+" AND read_at IS NULL",params,Long.class),
            requests.queryForObject("SELECT COALESCE(MAX(id),0) FROM app_notifications "+VISIBLE,params,Long.class),
            db.queryForList("SELECT kind FROM notification_mutes WHERE owner_id=?",String.class,user));
    }
}
