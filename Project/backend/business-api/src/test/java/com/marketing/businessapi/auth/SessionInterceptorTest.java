/*
 * 测试目标：验证 SessionInterceptor 基于会话 Cookie 的鉴权拦截逻辑。
 * 覆盖点：有效会话将用户 ID 写入请求属性；无效会话返回 401 且不回显令牌；会话查询 SQL 排除被禁用账号。
 */
package com.marketing.businessapi.auth;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

class SessionInterceptorTest {
    private static final String SESSION_QUERY = "SELECT s.user_id FROM auth_sessions s JOIN users u ON u.user_id=s.user_id WHERE s.token_hash=? AND s.revoked_at IS NULL AND s.expires_at>NOW(3) AND u.status='ACTIVE'";

    @Test
    void validSessionStoresAuthenticatedUserIdOnRequest() throws Exception {
        String token = "opaque-session-token";
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(List.of("usr_123")).when(jdbc).query(eq(SESSION_QUERY), any(RowMapper.class), eq(sha(token)));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products");
        request.setCookies(new Cookie("MCP_SESSION", token));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = new SessionInterceptor(jdbc).preHandle(request, response, new Object());

        assertTrue(allowed);
        assertEquals("usr_123", request.getAttribute("authenticatedUserId"));
    }

    @Test
    void invalidSessionIsRejectedWithoutExposingToken() throws Exception {
        String token = "invalid-token";
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(List.of()).when(jdbc).query(eq(SESSION_QUERY), any(RowMapper.class), eq(sha(token)));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products");
        request.setCookies(new Cookie("MCP_SESSION", token));
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean allowed = new SessionInterceptor(jdbc).preHandle(request, response, new Object());

        assertFalse(allowed);
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("UNAUTHORIZED"));
        assertTrue(response.getContentAsString().contains("\"traceId\":\""));
        assertFalse(response.getContentAsString().contains(token));
    }

    @Test
    void sessionQueryRejectsSessionsForDisabledAccounts() {
        assertTrue(SESSION_QUERY.contains("JOIN users u"));
        assertTrue(SESSION_QUERY.contains("u.status='ACTIVE'"));
    }

    private static String sha(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
