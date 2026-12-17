package com.marketing.businessapi.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AdministratorAccess {
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private org.springframework.jdbc.core.JdbcTemplate db;
    private final String userId;

    public AdministratorAccess(@Value("${APP_ADMIN_USER_ID:}") String userId) {
        this.userId = userId.strip();
    }

    public boolean includes(String authenticatedId) {
        return protectedAccount(authenticatedId) || (db!=null && Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM user_settings WHERE user_id=? AND administrator=1)",Boolean.class,authenticatedId)));
    }

    public boolean protectedAccount(String id) {
        return !userId.isEmpty() && userId.equals(id);
    }

}
