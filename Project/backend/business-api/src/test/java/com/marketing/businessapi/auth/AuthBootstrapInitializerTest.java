/*
 * 测试目标：验证 AuthBootstrapInitializer 启动初始化账号的安全兜底逻辑。
 * 覆盖点：未配置凭据时不做任何操作；仅用户表为空时写入 BCrypt 加密的初始账号；未显式接受条款则拒绝创建；已有账号时保持不动。
 */
package com.marketing.businessapi.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.anyString;

class AuthBootstrapInitializerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    @Test
    void doesNothingWhenBootstrapCredentialsAreNotConfigured() {
        new AuthBootstrapInitializer(jdbc, "", "", false).run(new DefaultApplicationArguments());

        verifyNoInteractions(jdbc);
    }

    @Test
    void createsHashedInitialAccountOnlyForAnEmptyUserTable() {
        when(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).thenReturn(0);
        String password = "StrongPass1!";

        new AuthBootstrapInitializer(jdbc, "Gan_001", password, true)
                .run(new DefaultApplicationArguments());

        ArgumentCaptor<String> passwordHash = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(anyString(), any(String.class), eq("Gan_001"), eq("USERNAME"),
                passwordHash.capture());
        assertTrue(new BCryptPasswordEncoder().matches(password, passwordHash.getValue()));
    }

    @Test
    void refusesToCreateAnAccountWithoutExplicitTermsAcceptance() {
        when(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> new AuthBootstrapInitializer(
                jdbc, "Gan_001", "StrongPass1!", false).run(new DefaultApplicationArguments()));

        verify(jdbc).queryForObject("SELECT COUNT(*) FROM users", Integer.class);
    }

    @Test
    void leavesExistingAccountsUntouched() {
        when(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).thenReturn(1);

        new AuthBootstrapInitializer(jdbc, "Gan_001", "StrongPass1!", true)
                .run(new DefaultApplicationArguments());

        verify(jdbc).queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        verifyNoInteractionsExceptCount();
    }

    private void verifyNoInteractionsExceptCount() {
        org.mockito.Mockito.verifyNoMoreInteractions(jdbc);
    }
}
