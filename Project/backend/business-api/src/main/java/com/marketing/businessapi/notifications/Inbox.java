package com.marketing.businessapi.notifications;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
class Inbox {
    final JdbcTemplate db;
    Inbox(JdbcTemplate db) { this.db = db; }

    record Item(long id, String kind, String title, String body, String target, boolean urgent,
                long time, boolean unread) {}
    record Page(List<Item> items, long unread, long latest, List<String> muted) {}

    void send(String owner, String key, String kind, String title, String body, String target, boolean urgent) {
        if (owner == null || owner.isBlank()) return;
        db.update("""
            INSERT INTO app_notifications(owner_id,event_key,kind,title,body,target,urgent)
            SELECT ?,?,?,?,LEFT(?,500),?,? FROM DUAL WHERE NOT EXISTS
            (SELECT 1 FROM notification_mutes WHERE owner_id=? AND kind=?)
            ON DUPLICATE KEY UPDATE id=id
            """,owner,key,kind,title,body,target,urgent,owner,kind);
    }

    Page page(String user, long before, String kind, boolean unread) {
        var items = db.query("""
            SELECT id,kind,title,body,target,urgent,UNIX_TIMESTAMP(created_at)*1000,read_at IS NULL
            FROM app_notifications WHERE owner_id=? AND (?=0 OR id<?) AND (?='' OR kind=?)
            AND (?=0 OR read_at IS NULL) ORDER BY id DESC LIMIT 30
            """,(r,i)->new Item(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),
                    r.getString(5),r.getBoolean(6),r.getLong(7),r.getBoolean(8)),user,before,before,kind,kind,unread);
        return new Page(items,
            db.queryForObject("SELECT COUNT(*) FROM app_notifications WHERE owner_id=? AND read_at IS NULL",Long.class,user),
            db.queryForObject("SELECT COALESCE(MAX(id),0) FROM app_notifications WHERE owner_id=?",Long.class,user),
            db.queryForList("SELECT kind FROM notification_mutes WHERE owner_id=?",String.class,user));
    }
}
