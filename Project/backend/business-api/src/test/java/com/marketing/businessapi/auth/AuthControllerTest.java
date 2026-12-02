/*
 * 测试目标：验证 AuthController 注册、登录、验证码、找回密码、登出等核心认证流程。
 * 覆盖点：注册参数与弱口令校验、BCrypt 哈希落库、验证码限流与光栅图输出、登录安全 Cookie 与令牌哈希持久化、失败锁定计数、重置码防枚举与全会话吊销、登出吊销会话并清除 Cookie。
 */
package com.marketing.businessapi.auth;

import com.marketing.businessapi.common.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.hamcrest.Matchers.startsWith;
import org.springframework.http.MediaType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@WebMvcTest(value = AuthController.class, properties = {"app.auth.require-https=false", "app.auth.mail-from=noreply@example.com", "app.auth.registration-enabled=true"})
@Import(ApiExceptionHandler.class)
class AuthControllerTest {
 @Autowired MockMvc mvc;
 @MockitoBean JdbcTemplate jdbc;
 @MockitoBean JavaMailSender mail;
 @MockitoBean RestClient.Builder rest;

 @Test void registrationRequiresAccountFormatAndTermsBeforeDatabaseAccess() throws Exception {
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
          .content("{\"account\":\"bad$account\",\"password\":\"StrongPass1!\",\"captchaId\":\"captcha-id\",\"captchaAnswer\":\"1234\",\"acceptedTerms\":true}"))
          .andExpect(status().isBadRequest());
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
          .content("{\"account\":\"Gan_001\",\"password\":\"StrongPass1!\",\"captchaId\":\"captcha-id\",\"captchaAnswer\":\"1234\",\"acceptedTerms\":false}"))
          .andExpect(status().isBadRequest());
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
          .content("{\"account\":\"13800138000\",\"password\":\"StrongPass1!\",\"captchaId\":\"captcha-id\",\"captchaAnswer\":\"1234\",\"acceptedTerms\":true}"))
          .andExpect(status().isBadRequest());
  verifyNoInteractions(jdbc);
 }

 @Test void registrationRejectsPasswordsThatExceedBcryptByteLimit() throws Exception {
  String password = "Aa1!" + "界".repeat(30);
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
          .content("{\"account\":\"Gan_001\",\"password\":\"" + password
                  + "\",\"captchaId\":\"captcha-id\",\"captchaAnswer\":\"1234\",\"acceptedTerms\":true}"))
          .andExpect(status().isBadRequest());
  verifyNoInteractions(jdbc);
 }

 @Test void registrationRejectsWeakPasswordsBeforeDatabaseAccess() throws Exception {
  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
          .content("{\"account\":\"Gan_001\",\"password\":\"weak\",\"captchaId\":\"captcha-id\",\"captchaAnswer\":\"1234\",\"acceptedTerms\":true}"))
          .andExpect(status().isBadRequest());
  verifyNoInteractions(jdbc);
 }

 @Test void captchaIssuanceIsRateLimitedPerRequester() throws Exception {
  when(jdbc.queryForObject(anyString(),eq(Integer.class),any())).thenReturn(20);
  mvc.perform(get("/api/v1/auth/captcha"))
          .andExpect(status().isTooManyRequests());

  ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
  verify(jdbc).queryForObject(query.capture(), eq(Integer.class), any());
  assertTrue(query.getValue().contains("expires_at>DATE_ADD(NOW(3),INTERVAL 1 MINUTE)"));
 }

 @Test void captchaIsReturnedAsRasterImageRatherThanReadableSvgText() throws Exception {
  when(jdbc.queryForObject(anyString(),eq(Integer.class),any())).thenReturn(0);
  mvc.perform(get("/api/v1/auth/captcha"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.imageData", startsWith("data:image/png;base64,")));
 }

 @Test void currentAccountEndpointReturnsStandardErrorWhenSessionIsMissing() throws Exception {
  mvc.perform(get("/api/v1/auth/me"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.message").value("请先登录"))
          .andExpect(jsonPath("$.traceId").isNotEmpty());
  verifyNoInteractions(jdbc);
 }

 @Test void registrationDoesNotAcceptEmailOrPhoneVerificationCodes() throws Exception {
  mvc.perform(post("/api/v1/auth/code").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"gan@example.com\",\"captchaId\":\"captcha-code\",\"captchaAnswer\":\"4092\",\"purpose\":\"REGISTER\"}"))
          .andExpect(status().isBadRequest());
  verifyNoInteractions(jdbc, mail);
 }

 @Test void passwordResetCodeCooldownDoesNotRevealWhetherAccountExists() throws Exception {
  String account = "person@example.com";
  String captchaId = "captcha-reset-cooldown";
  String captchaAnswer = "5317";
  mockCaptcha(captchaId, captchaAnswer);
  doReturn(List.of("usr_1")).when(jdbc).query(argThat(sql -> sql != null && sql.contains("FOR UPDATE")),
          any(RowMapper.class), eq(account));
  doReturn(List.of(17L)).when(jdbc).query(argThat(sql -> sql != null
                  && sql.startsWith("SELECT code_id FROM auth_verification_codes") && sql.contains("FOR UPDATE")),
          any(RowMapper.class), eq(account));

  mvc.perform(post("/api/v1/auth/code").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"captchaId\":\"" + captchaId
                          + "\",\"captchaAnswer\":\"" + captchaAnswer + "\",\"purpose\":\"RESET\"}"))
          .andExpect(status().isOk());

  verifyNoInteractions(mail);
  verify(jdbc).query(argThat(sql -> sql != null && sql.startsWith("SELECT user_id FROM users")
          && sql.contains("FOR UPDATE")), any(RowMapper.class), eq(account));
  verify(jdbc).query(argThat(sql -> sql != null && sql.startsWith("SELECT code_id FROM auth_verification_codes")
          && sql.contains("FOR UPDATE")), any(RowMapper.class), eq(account));
  assertTrue(AuthController.class.getMethod("sendCode", AuthController.CodeRequest.class)
          .isAnnotationPresent(Transactional.class));
 }

 @Test void unknownAccountResetRequestUsesSameSuccessfulResponse() throws Exception {
  String account = "missing@example.com";
  String captchaId = "captcha-reset-unknown";
  String captchaAnswer = "7482";
  mockCaptcha(captchaId, captchaAnswer);
  doReturn(Collections.emptyList()).when(jdbc).query(argThat(sql -> sql != null && sql.contains("FOR UPDATE")),
          any(RowMapper.class), eq(account));

  mvc.perform(post("/api/v1/auth/code").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"captchaId\":\"" + captchaId
                          + "\",\"captchaAnswer\":\"" + captchaAnswer + "\",\"purpose\":\"RESET\"}"))
          .andExpect(status().isOk());

  verifyNoInteractions(mail);
 }

 @Test void registeringAccountAlreadyInUseIsRejected() throws Exception {
  String account = "Gan_001";
  String captchaId = "captcha-duplicate-account";
  String captchaAnswer = "9164";
  mockCaptcha(captchaId, captchaAnswer);
  when(jdbc.queryForObject(argThat(sql -> sql != null && sql.startsWith("SELECT COUNT(*) FROM users")),
          eq(Integer.class), eq(account))).thenReturn(1);

  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"password\":\"StrongPass1!\",\"captchaId\":\"" + captchaId
                          + "\",\"captchaAnswer\":\"" + captchaAnswer + "\",\"acceptedTerms\":true}"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.message").value("账号已存在，请换一个"));

  verifyNoInteractions(mail);
 }

 @Test void logoutRevokesTheHashedSessionAndClearsTheCookie() throws Exception {
  String token = "opaque-session-token";

  var response = mvc.perform(post("/api/v1/auth/logout").cookie(new jakarta.servlet.http.Cookie("MCP_SESSION", token)))
          .andExpect(status().isNoContent())
          .andReturn();

  verify(jdbc).update(argThat(sql -> sql != null && sql.startsWith("UPDATE auth_sessions SET revoked_at=NOW(3)")),
          eq(sha(token)));
  String cookie = response.getResponse().getHeader("Set-Cookie");
  assertTrue(cookie.contains("Max-Age=0"));
  assertTrue(cookie.contains("HttpOnly"));
 }

 @Test void passwordRecoveryRevokesAllExistingSessions() throws Exception {
  String account = "person@example.com";
  String code = "123456";
  doReturn(List.of("7:" + new BCryptPasswordEncoder().encode(code) + ":0"))
          .when(jdbc).query(argThat(sql -> sql != null && sql.startsWith("SELECT code_id,code_hash,attempts")),
                  any(RowMapper.class), eq(account), eq("RESET"));
  when(jdbc.update(argThat(sql -> sql != null && sql.startsWith("UPDATE auth_verification_codes SET consumed_at=NOW(3)")),
          eq(7L))).thenReturn(1);
  when(jdbc.update(argThat(sql -> sql != null && sql.startsWith("UPDATE users SET password_hash=")),
          anyString(), eq(account))).thenReturn(1);

  mvc.perform(post("/api/v1/auth/recover").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"code\":\"" + code
                          + "\",\"newPassword\":\"NewStrongPass1!\"}"))
          .andExpect(status().isOk());

  verify(jdbc).update(argThat(sql -> sql != null && sql.startsWith(
          "UPDATE auth_sessions s JOIN users u ON u.user_id=s.user_id SET s.revoked_at=NOW(3)")), eq(account));
 }

 @Test void failedLoginAtomicallyIncrementsAccountLockoutCounter() throws Exception {
  String account = "person@example.com";
  String captchaId = "captcha-1";
  String captchaAnswer = "3141";
  doReturn(List.of(sha(captchaAnswer) + ":0"))
          .when(jdbc).query(argThat(sql -> sql.startsWith("SELECT answer_hash")), any(RowMapper.class), eq(captchaId));
  when(jdbc.update(argThat(sql -> sql.startsWith("UPDATE auth_captcha_challenges SET consumed_at=NOW")), eq(captchaId)))
          .thenReturn(1);
  String existingPasswordHash = new BCryptPasswordEncoder().encode("CorrectPass1!");
  doReturn(Collections.singletonList(new Object[]{"usr_1", existingPasswordHash, "ACTIVE", null}))
          .when(jdbc).query(argThat(sql -> sql.startsWith("SELECT user_id,password_hash,status,locked_until")),
                  any(RowMapper.class), eq(account));

  mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"password\":\"WrongPass1!\","
                          + "\"captchaId\":\"" + captchaId + "\",\"captchaAnswer\":\""
                          + captchaAnswer + "\",\"rememberMe\":false}"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.message").value("账号或密码错误"));

  verify(jdbc).update(argThat(sql -> sql.startsWith("UPDATE users SET locked_until=IF(failed_attempts+1>=5")), eq("usr_1"));
 }

 @Test void expiredLockoutStartsANewFailureWindow() throws Exception {
  String account = "Gan_001";
  String captchaId = "captcha-expired-lock";
  String captchaAnswer = "4826";
  mockCaptcha(captchaId, captchaAnswer);
  doReturn(Collections.singletonList(new Object[]{"usr_1", new BCryptPasswordEncoder().encode("CorrectPass1!"),
          "ACTIVE", java.sql.Timestamp.valueOf(java.time.LocalDateTime.now().minusMinutes(16))}))
          .when(jdbc).query(argThat(sql -> sql.startsWith("SELECT user_id,password_hash,status,locked_until")),
                  any(RowMapper.class), eq(account));

  mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"password\":\"WrongPass1!\","
                          + "\"captchaId\":\"" + captchaId + "\",\"captchaAnswer\":\""
                          + captchaAnswer + "\",\"rememberMe\":false}"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.message").value("账号或密码错误"));

  verify(jdbc).update(argThat(sql -> sql.startsWith(
          "UPDATE users SET failed_attempts=0,locked_until=NULL WHERE user_id=? AND locked_until<=NOW(3)")),
          eq("usr_1"));
  verify(jdbc).update(argThat(sql -> sql.startsWith("UPDATE users SET locked_until=IF(failed_attempts+1>=5")),
          eq("usr_1"));
 }

 @Test void unknownAccountUsesSameLoginErrorAsWrongPassword() throws Exception {
  String account = "Gan_Missing";
  String captchaId = "captcha-missing-account";
  String captchaAnswer = "8271";
  mockCaptcha(captchaId, captchaAnswer);
  doReturn(Collections.emptyList())
          .when(jdbc).query(argThat(sql -> sql != null && sql.startsWith("SELECT user_id,password_hash,status,locked_until")),
                  any(RowMapper.class), eq(account));

  String requestBody = """
          {"account":"%s","password":"WrongPass1!","captchaId":"%s","captchaAnswer":"%s","rememberMe":false}
          """.formatted(account, captchaId, captchaAnswer);
  mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(requestBody))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.message").value("账号或密码错误"));
 }

 @Test void oversizedPasswordStillConsumesCaptchaBeforeRejectingLogin() throws Exception {
  String captchaId = "captcha-long-password";
  mockCaptcha(captchaId, "2064");

  mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"Gan_001\",\"password\":\"" + "A".repeat(73)
                          + "\",\"captchaId\":\"" + captchaId
                          + "\",\"captchaAnswer\":\"2064\",\"rememberMe\":false}"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.message").value("账号或密码错误"));

  verify(jdbc).query(argThat(sql -> sql.startsWith("SELECT answer_hash,attempts")),
          any(RowMapper.class), eq(captchaId));
 }

 @Test void registrationStoresOnlyBcryptPasswordHash() throws Exception {
  String account = "Gan_002";
  String password = "StrongPass1!";
  String captchaId = "captcha-register";
  String captchaAnswer = "6831";
  mockCaptcha(captchaId, captchaAnswer);
  when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(account))).thenReturn(0);

  mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"password\":\"" + password
                          + "\",\"captchaId\":\"" + captchaId + "\",\"captchaAnswer\":\""
                          + captchaAnswer + "\",\"acceptedTerms\":true}"))
          .andExpect(status().isCreated());

  ArgumentCaptor<String> passwordHash = ArgumentCaptor.forClass(String.class);
  verify(jdbc).update(argThat(sql -> sql.startsWith("INSERT INTO users") && sql.contains("'USERNAME'")),
          anyString(), eq(account), passwordHash.capture());
  assertNotEquals(password, passwordHash.getValue());
  assertTrue(new BCryptPasswordEncoder().matches(password, passwordHash.getValue()));
 }

 @ParameterizedTest
 @ValueSource(booleans = {true, false})
 void loginCreatesSecureCookieAndPersistsOnlyHashedOpaqueToken(boolean rememberMe) throws Exception {
  String account = "person@example.com";
  String captchaId = "captcha-cookie";
  String captchaAnswer = "2718";
  String password = "CorrectPass1!";
  mockCaptcha(captchaId, captchaAnswer);
  doReturn(Collections.singletonList(new Object[]{"usr_1", new BCryptPasswordEncoder().encode(password), "ACTIVE", null}))
          .when(jdbc).query(argThat(sql -> sql.startsWith("SELECT user_id,password_hash,status,locked_until")),
                  any(RowMapper.class), eq(account));
  when(jdbc.update(argThat(sql -> sql.startsWith("UPDATE users SET failed_attempts=0")), eq("usr_1"))).thenReturn(1);
  when(jdbc.update(argThat(sql -> sql != null && sql.startsWith("INSERT INTO auth_sessions")), anyString(), eq("usr_1"),
          anyString(), any())).thenReturn(1);

  var response = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                  .content("{\"account\":\"" + account + "\",\"password\":\"" + password
                          + "\",\"captchaId\":\"" + captchaId + "\",\"captchaAnswer\":\""
                          + captchaAnswer + "\",\"rememberMe\":" + rememberMe + "}"))
          .andExpect(status().isOk())
          .andReturn();

  String cookie = response.getResponse().getHeader("Set-Cookie");
  assertTrue(cookie.contains("HttpOnly"));
  assertTrue(cookie.contains("Secure"));
  assertTrue(cookie.contains("SameSite=Lax"));
  assertEquals(rememberMe, cookie.contains("Max-Age=2592000"));
  if (!rememberMe) assertFalse(cookie.contains("Max-Age="));

  ArgumentCaptor<String> tokenHash = ArgumentCaptor.forClass(String.class);
  verify(jdbc).update(argThat(sql -> sql != null && sql.startsWith("INSERT INTO auth_sessions")), anyString(), eq("usr_1"),
          tokenHash.capture(), any());
  String rawToken = cookie.substring("MCP_SESSION=".length(), cookie.indexOf(';'));
  assertEquals(64, tokenHash.getValue().length());
  assertNotEquals(rawToken, tokenHash.getValue());
 }

 private void mockCaptcha(String id, String answer) throws Exception {
  doReturn(List.of(sha(answer) + ":0"))
          .when(jdbc).query(argThat(sql -> sql != null && sql.startsWith("SELECT answer_hash")), any(RowMapper.class), eq(id));
  when(jdbc.update(argThat(sql -> sql != null && sql.startsWith("UPDATE auth_captcha_challenges SET consumed_at=NOW")), eq(id)))
          .thenReturn(1);
 }

 private static String sha(String value) throws Exception {
  return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8)));
 }
}
