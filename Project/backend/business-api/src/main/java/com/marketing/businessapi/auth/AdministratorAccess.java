package com.marketing.businessapi.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AdministratorAccess {
    private final String userId;

    public AdministratorAccess(@Value("${APP_ADMIN_USER_ID:}") String userId) {
        this.userId = userId.strip();
    }

    public boolean includes(String authenticatedId) {
        return !userId.isEmpty() && userId.equals(authenticatedId);
    }
}
