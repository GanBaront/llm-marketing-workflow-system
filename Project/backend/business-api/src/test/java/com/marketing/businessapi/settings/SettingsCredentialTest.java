package com.marketing.businessapi.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.auth.AdministratorAccess;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SettingsCredentialTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SettingsController settings =
            new SettingsController(jdbc, mock(AdministratorAccess.class), new ObjectMapper());

    private void reject(String current, String replacement) {
        var form = new SettingsController.Password(current, replacement);
        var error = assertThrows(ResponseStatusException.class, () -> settings.password("user", "session", form));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsUnsupportedCurrentPasswordBeforeReadingHash() {
        for (String current : new String[]{"密码", "a\tb", "Ａb!", "p".repeat(73)}) {
            reject(current, "ExampleAa1!");
        }
    }

    @Test
    void rejectsUnsupportedOrWeakNewPasswordBeforeReadingHash() {
        for (String input : new String[]{"ExampleAa1中!", "ExampleAa1！", "ExampleAa1 ", "Ab1!" + "z".repeat(69)}) {
            reject("legacy", input);
        }
    }

    @Test
    void allowsChangingAnOlderPasswordAndPreservesSpacesInNewPassword() {
        var encoder = new BCryptPasswordEncoder();
        when(jdbc.queryForObject(anyString(), eq(String.class), eq("user"))).thenReturn(encoder.encode("legacy"));
        String replacement = " ExampleAa1! ";
        settings.password("user", "session", new SettingsController.Password("legacy", replacement));
        var hash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(startsWith("UPDATE users SET password_hash="), hash.capture(), eq("user"));
        assertTrue(encoder.matches(replacement, hash.getValue()));
        verify(jdbc).update(startsWith("UPDATE auth_sessions SET revoked_at="), eq("user"), eq("session"));
    }
}
