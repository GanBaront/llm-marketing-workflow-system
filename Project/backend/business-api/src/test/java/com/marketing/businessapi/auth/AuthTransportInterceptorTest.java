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
