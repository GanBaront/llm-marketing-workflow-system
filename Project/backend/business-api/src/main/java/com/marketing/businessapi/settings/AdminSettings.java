package com.marketing.businessapi.settings;

import com.marketing.businessapi.auth.AdministratorAccess;
import com.marketing.businessapi.knowledge.KnowledgeAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/v1/settings/admin")
public class AdminSettings {
    private final JdbcTemplate db;
    private final AdministratorAccess admins;
    private final KnowledgeAccess knowledge;
    private final RestClient ai;
    private final String token;

    AdminSettings(JdbcTemplate db,AdministratorAccess admins,KnowledgeAccess knowledge,
                  @Value("${ai-orchestrator.base-url:http://localhost:8000}") String base,
                  @Value("${ai-orchestrator.internal-token:}") String token) {
        this.db=db;
        this.admins=admins;
        this.knowledge=knowledge;
        this.token=token;
        var transport=new SimpleClientHttpRequestFactory();
        transport.setConnectTimeout(2000);
        transport.setReadTimeout(3000);
        ai=RestClient.builder().baseUrl(base).requestFactory(transport).build();
    }
    private void check(String user){
        if(!admins.includes(user))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"需要管理员权限");
    }
    record Rights(@NotNull Boolean enabled,@NotNull Boolean administrator,@NotNull Boolean review,@NotNull Boolean publish) {}

    @GetMapping("/users")
    List<Map<String,Object>> users(@RequestAttribute("authenticatedUserId") String user) {
        check(user);
        var rows=db.queryForList("""
            SELECT u.user_id AS id,u.account,u.status,COALESCE(s.nickname,'') nickname,
              u.locked_until>NOW() AS locked,MAX(a.created_at) AS lastLogin
            FROM users u LEFT JOIN user_settings s USING(user_id) LEFT JOIN auth_sessions a USING(user_id)
            GROUP BY u.user_id,u.account,u.status,s.nickname,u.locked_until ORDER BY u.account
            """);
        for(var row:rows){
            String id=row.get("id").toString();
            var viewer=knowledge.viewer(id);
            row.put("administrator",admins.includes(id));
            row.put("review",viewer.canReview());
            row.put("publish",viewer.canPublish());
            row.put("protectedUser",admins.protectedAccount(id)||user.equals(id));
        }
        return rows;
    }

    @PutMapping("/users/{id}")
    @Transactional
    void update(@RequestAttribute("authenticatedUserId") String user,@PathVariable String id,@Valid @RequestBody Rights rights){
        check(user);
        String target=db.queryForObject("SELECT MAX(user_id) FROM users WHERE user_id=?",String.class,id);
        if(target==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"用户不存在");
        if(user.equals(target)||admins.protectedAccount(target))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"不能更改本人或系统主管理员权限");
        db.update("UPDATE users SET status=? WHERE user_id=?",rights.enabled()?"ACTIVE":"DISABLED",target);
        if(!rights.enabled())db.update("UPDATE auth_sessions SET revoked_at=NOW(3) WHERE user_id=? AND revoked_at IS NULL",target);
        db.update("""
            INSERT INTO user_settings(user_id,administrator,can_review,can_publish) VALUES(?,?,?,?)
            ON DUPLICATE KEY UPDATE administrator=?,can_review=?,can_publish=?
            """,target,rights.administrator(),rights.review(),rights.publish(),rights.administrator(),rights.review(),rights.publish());
    }

    record Models(String copy,String image,String vision,Map<String,Long> calls) {}
    @GetMapping("/services")
    Map<String,Object> services(@RequestAttribute("authenticatedUserId") String user){
        check(user);
        var result=new HashMap<String,Object>();
        result.put("tasks",db.queryForList("""
            SELECT mode,COUNT(*) AS total,SUM(status='SUCCEEDED') AS success,SUM(status='FAILED') AS failed,
              ROUND(AVG(CASE WHEN status='SUCCEEDED' THEN TIMESTAMPDIFF(MICROSECOND,created_at,updated_at)/1000000 END),1) AS seconds
            FROM generation_tasks WHERE created_at>=DATE_SUB(NOW(),INTERVAL 30 DAY) GROUP BY mode
            """));
        result.put("healthy",false);
        try {
            var health=ai.get().uri("/health").retrieve().body(Map.class);
            boolean healthy=health!=null && "ok".equals(health.get("status"));
            result.put("healthy",healthy);
            if(healthy&&!token.isBlank())result.put("models",ai.get().uri("/internal/v1/models")
                    .header("X-Internal-Token",token).retrieve().body(Models.class));
        } catch(RestClientException ignored) { /* Health and model discovery can fail independently. */ }
        return result;
    }
}
