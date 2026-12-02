/*
 * 测试目标：验证在 MVC 切片环境下账号接口默认强制 HTTPS 的整体行为。
 * 覆盖点：HTTP 请求在进入控制器、访问数据库之前即被拦截返回 426 HTTPS_REQUIRED。
 */
package com.marketing.businessapi.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import(AuthTransportConfiguration.class)
class AuthHttpsProtectionTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mail;
    @MockitoBean RestClient.Builder rest;

    @Test
    void accountApiRejectsHttpByDefaultBeforeControllerAccessesDatabase() throws Exception {
        mvc.perform(get("/api/v1/auth/captcha"))
                .andExpect(status().is(426))
                .andExpect(jsonPath("$.code").value("HTTPS_REQUIRED"));

        verifyNoInteractions(jdbc);
    }
}
