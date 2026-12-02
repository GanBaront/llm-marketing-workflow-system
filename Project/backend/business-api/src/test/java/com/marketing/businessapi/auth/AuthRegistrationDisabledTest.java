/*
 * 测试目标：验证关闭自助注册（registration-enabled=false）后注册入口的整体行为。
 * 覆盖点：注册验证码发放与注册请求分别被拒绝，且不触达数据库和邮件服务。
 */
package com.marketing.businessapi.auth;

import com.marketing.businessapi.common.ApiExceptionHandler;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.http.MediaType.APPLICATION_JSON;

@WebMvcTest(value = AuthController.class, properties = {
        "app.auth.require-https=false",
        "app.auth.registration-enabled=false"
})
@Import(ApiExceptionHandler.class)
class AuthRegistrationDisabledTest {
    @Autowired MockMvc mvc;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mail;
    @MockitoBean RestClient.Builder rest;

    @Test
    void registrationCanBePausedAndRegistrationCodesAreNotAccepted() throws Exception {
        mvc.perform(post("/api/v1/auth/code").contentType(APPLICATION_JSON)
                        .content("""
                                {"account":"gan@example.com","captchaId":"captcha-id","captchaAnswer":"1234","purpose":"REGISTER"}
                                """))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON)
                        .content("""
                                {"account":"Gan001","password":"StrongPass1!","captchaId":"captcha-id","captchaAnswer":"1234","acceptedTerms":true}
                                """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("自助注册暂未开放"));

        verifyNoInteractions(jdbc, mail);
    }
}
