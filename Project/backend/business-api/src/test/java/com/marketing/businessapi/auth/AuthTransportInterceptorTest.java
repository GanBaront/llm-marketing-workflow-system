/*
 * 测试目标：验证 AuthTransportInterceptor 对账号接口传输安全（HTTPS）的强制控制。
 * 覆盖点：非 HTTPS 请求被拒绝并返回 426 与 HTTPS_REQUIRED；secure 请求正常放行。
 */
package com.marketing.businessapi.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthTransportInterceptorTest {
    private final AuthTransportInterceptor interceptor = new AuthTransportInterceptor(true);

    @Test
    void rejectsInsecureAccountRequests() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(426, response.getStatus());
        assertTrue(response.getContentAsString().contains("HTTPS_REQUIRED"));
    }

    @Test
    void allowsSecureAccountRequests() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSecure(true);

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
    }
}
