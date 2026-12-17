package com.marketing.businessapi.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthCredentialTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final AuthController auth = new AuthController(jdbc, mail, mock(RestClient.Builder.class),
            "", true, true, "", "");

    private void reject(Executable action, HttpStatus status) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode());
        verifyNoInteractions(jdbc, mail);
    }

    @ParameterizedTest
    @ValueSource(strings = {"用户甲", "Gan中", "Ａbc", "abc１", "école", "_ab", "a1", "13800138000"})
    void registrationAndBootstrapRejectInvalidUsernames(String account) {
        reject(() -> auth.register(new AuthController.Register(account, "ExampleAa1!", "id", "1234", true)),
                HttpStatus.BAD_REQUEST);
        assertThrows(IllegalStateException.class, () -> new AuthBootstrapInitializer(
                jdbc, account, "ExampleAa1!", true).run(new DefaultApplicationArguments()));
        verify(jdbc).queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        verifyNoMoreInteractions(jdbc);
    }

    @ParameterizedTest
    @ValueSource(strings = {"用户甲", "Gan中", "abc１", "名@example.com", "user@例子.com"})
    void loginRejectsNonAsciiAccountsBeforeCaptcha(String account) {
        reject(() -> auth.login(new AuthController.Login(account, "ExampleAa1!", "id", "1234", false)),
                HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = {"登录", "Ａb1!", "abc！", "a\tb", "a\u007fb", "Pass🔒"})
    void loginRejectsUnsupportedPasswordCharactersBeforeCaptcha(String input) {
        reject(() -> auth.login(new AuthController.Login("Gan_001", input, "id", "1234", false)),
                HttpStatus.UNAUTHORIZED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"名@example.com", "user@例子.com", "１２３４５６７８"})
    void recoveryRejectsInvalidContactBeforeUsingEitherCode(String account) {
        reject(() -> auth.sendCode(new AuthController.CodeRequest(account, "id", "1234", "RESET")),
                HttpStatus.BAD_REQUEST);
        reject(() -> auth.recover(new AuthController.Recover(account, "123456", "ExampleAa1!")),
                HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ExampleAa1中!", "ExampleAa1！", "ExampleAa1 ", "ExampleAa1\t!", "Ab1!abcde"})
    void registrationRecoveryAndBootstrapRejectInvalidNewPasswords(String input) {
        reject(() -> auth.register(new AuthController.Register("Gan_001", input, "id", "1234", true)),
                HttpStatus.BAD_REQUEST);
        reject(() -> auth.recover(new AuthController.Recover("person@example.com", "123456", input)),
                HttpStatus.BAD_REQUEST);
        assertThrows(IllegalStateException.class, () -> new AuthBootstrapInitializer(
                jdbc, "Gan_001", input, true).run(new DefaultApplicationArguments()));
        verify(jdbc).queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        verifyNoMoreInteractions(jdbc);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a_1", "Gan-001", "person+tag@example.com", "+8613800138000"})
    void loginAcceptsExistingAccountFormatsWithoutApplyingNewPasswordStrength(String account) {
        assertThrows(ResponseStatusException.class,
                () -> auth.login(new AuthController.Login(account, "legacy", "id", "1234", false)));
        verify(jdbc).query(contains("auth_captcha_challenges"), any(RowMapper.class), eq("id"));
    }

    @Test
    void registrationAcceptsPrintableAsciiAtLengthLimits() {
        String account = "a".repeat(32);
        for (String input : new String[]{"Ab1~ abcde", "Ab1!" + "z".repeat(68)}) {
            assertThrows(ResponseStatusException.class,
                    () -> auth.register(new AuthController.Register(account, input, "id", "1234", true)));
        }
        verify(jdbc, times(2)).query(contains("auth_captcha_challenges"), any(RowMapper.class), eq("id"));
    }
}
