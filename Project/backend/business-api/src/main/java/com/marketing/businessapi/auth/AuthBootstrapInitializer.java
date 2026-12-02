/*
 * 文件职责：应用启动时初始化首个管理账号（ApplicationRunner）。
 * 主要内容：仅当 users 表为空且配置了 bootstrap 账号密码时，校验账号格式与密码强度后插入首个用户，依赖 JdbcTemplate 与 BCryptPasswordEncoder。
 */
package com.marketing.businessapi.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class AuthBootstrapInitializer implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final String account;
    private final String password;
    private final boolean termsAccepted;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    public AuthBootstrapInitializer(
            JdbcTemplate jdbc,
            @Value("${app.auth.bootstrap-account:}") String account,
            @Value("${app.auth.bootstrap-password:}") String password,
            @Value("${app.auth.bootstrap-terms-accepted:false}") boolean termsAccepted) {
        this.jdbc = jdbc;
        this.account = account;
        this.password = password;
        this.termsAccepted = termsAccepted;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (account.isBlank() && password.isBlank()) return;
        if (account.isBlank() || password.isBlank()) {
            throw new IllegalStateException("首个账号初始化配置不完整");
        }

        Integer users = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        if (users != null && users > 0) return;
        if (!termsAccepted) {
            throw new IllegalStateException("初始化首个账号前必须确认用户协议和隐私政策");
        }

        validateAccount(account);
        validatePassword(password);
        try {
            jdbc.update("""
                    INSERT INTO users(user_id,account,account_type,password_hash,terms_accepted_at,privacy_accepted_at)
                    VALUES(?,?,?,?,NOW(3),NOW(3))
                    """, "usr_" + UUID.randomUUID().toString().replace("-", ""), account,
                    "USERNAME", passwords.encode(password));
        } catch (DuplicateKeyException exception) {
            Integer currentUsers = jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
            if (currentUsers == null || currentUsers == 0) throw exception;
        }
    }

    private void validateAccount(String value) {
        if (!isUsername(value) || isPhone(value)) {
            throw new IllegalStateException("首个账号格式无效");
        }
    }

    private boolean isPhone(String value) {
        return value.matches("^\\+?[1-9]\\d{7,14}$");
    }

    private boolean isUsername(String value) {
        return value.matches("^[\\p{L}\\p{N}][\\p{L}\\p{N}_-]{2,31}$");
    }

    private void validatePassword(String value) {
        boolean valid = value.length() >= 10
                && value.getBytes(StandardCharsets.UTF_8).length <= 72
                && value.matches(".*[a-z].*")
                && value.matches(".*[A-Z].*")
                && value.matches(".*\\d.*")
                && value.matches(".*[^A-Za-z0-9].*");
        if (!valid) {
            throw new IllegalStateException("首个账号密码不符合要求：至少 10 位，包含大小写字母、数字和符号，且不超过 72 字节");
        }
    }
}
