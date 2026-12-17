package com.marketing.businessapi.settings;

import com.marketing.businessapi.workspace.Workspace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.auth.AdministratorAccess;
import com.marketing.businessapi.auth.CredentialRules;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {
    private final JdbcTemplate db;
    private final AdministratorAccess access;
    private final ObjectMapper mapper;
    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder();

    SettingsController(JdbcTemplate db,AdministratorAccess access,ObjectMapper mapper){
        this.db=db;
        this.access=access;
        this.mapper=mapper;
    }
    record Profile(@NotNull @Size(max=40) String nickname,@NotNull @Size(max=140000) String avatar) {}
    record Password(@NotBlank @Size(max=72) String current,@NotBlank @Size(max=72) String replacement) {}

    @GetMapping
    Map<String,Object> get(@RequestAttribute("authenticatedUserId") String user) throws Exception {
        var row=db.queryForMap("""
            SELECT u.account,u.created_at AS registered,COALESCE(s.nickname,'') nickname,
            COALESCE(s.avatar,'') avatar,CAST(s.preferences AS CHAR) prefs
            FROM users u LEFT JOIN user_settings s USING(user_id) WHERE u.user_id=?
            """,user);
        var prefs=row.remove("prefs");
        row.put("preferences",prefs==null?Map.of():mapper.readTree(prefs.toString()));
        row.put("administrator",access.includes(user));
        row.put("userId",user);
        return row;
    }

    @PutMapping("/profile")
    void profile(@RequestAttribute("authenticatedUserId") String user,@Valid @RequestBody Profile form) {
        String image=form.avatar();
        if(!image.isEmpty()){
            try {
                if (!image.startsWith("data:image/jpeg;base64,")) throw new IllegalArgumentException();
                byte[] bytes=Base64.getDecoder().decode(image.substring(23));
                if(bytes.length<4 || bytes[0]!=(byte)255 || bytes[1]!=(byte)216) throw new IllegalArgumentException();
            } catch (IllegalArgumentException invalid) { throw bad("请重新选择头像"); }
        }
        db.update("""
            INSERT INTO user_settings(user_id,nickname,avatar) VALUES(?,?,?)
            ON DUPLICATE KEY UPDATE nickname=?,avatar=?
            """,user,form.nickname().strip(),image,form.nickname().strip(),image);
    }

    @PutMapping("/preferences")
    void preferences(@RequestAttribute("authenticatedUserId") String user,@RequestBody JsonNode data) {
        String value=data.toString();
        if(!data.isObject() || value.length()>12000)throw bad("偏好设置格式无效或过长");
        db.update("INSERT INTO user_settings(user_id,preferences) VALUES(?,?) ON DUPLICATE KEY UPDATE preferences=?",user,value,value);
    }

    @GetMapping("/sessions")
    List<Map<String,Object>> sessions(@RequestAttribute("authenticatedUserId") String user,
                                      @RequestAttribute("currentSessionHash") String hash) {
        return db.queryForList("""
            SELECT created_at AS loginTime,expires_at AS expires,
              CASE WHEN revoked_at IS NOT NULL THEN '已退出' WHEN expires_at<=NOW() THEN '已过期'
              WHEN token_hash=? THEN '当前会话' ELSE '在线' END AS state
            FROM auth_sessions WHERE user_id=? ORDER BY created_at DESC LIMIT 30
            """,hash,user);
    }

    @DeleteMapping("/sessions/others")
    int revoke(@RequestAttribute("authenticatedUserId") String user,@RequestAttribute("currentSessionHash") String hash){
        return db.update("UPDATE auth_sessions SET revoked_at=NOW(3) WHERE user_id=? AND token_hash<>? AND revoked_at IS NULL AND expires_at>NOW()",user,hash);
    }

    @Transactional
    @PutMapping("/password")
    void password(@RequestAttribute("authenticatedUserId") String user,@RequestAttribute("currentSessionHash") String hash,
                  @Valid @RequestBody Password form) {
        if(!CredentialRules.isPrintablePassword(form.current()) || form.current().length()>CredentialRules.MAX_PASSWORD_LENGTH)
            throw bad("原密码不正确");
        if(!CredentialRules.isStrongPassword(form.replacement()))throw bad(CredentialRules.PASSWORD_HINT);
        String encoded=db.queryForObject("SELECT password_hash FROM users WHERE user_id=? FOR UPDATE",String.class,user);
        if(!encoder.matches(form.current(),encoded))throw bad("原密码不正确");
        if(form.current().equals(form.replacement()))throw bad("新密码不能与原密码相同");
        db.update("UPDATE users SET password_hash=? WHERE user_id=?",encoder.encode(form.replacement()),user);
        revoke(user,hash);
    }

    @GetMapping("/storage")
    List<Map<String,Object>> storage(){
        return db.queryForList("""
            SELECT CASE WHEN status IN ('WORKFLOW_INPUT','WORKFLOW_PREVIEW') THEN '工作流临时图片'
              WHEN JSON_CONTAINS(tags,JSON_QUOTE('AI生成')) THEN 'AI 生成图片'
              ELSE '上传素材' END AS category,COUNT(*) AS amount,SUM(file_size) AS bytes
            FROM marketing_assets WHERE space_id=? AND status<>'DELETED' GROUP BY category
            """,Workspace.key());
    }

    private ResponseStatusException bad(String reason){return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);}
}
