/*
 * 文件职责：认证模块的 REST 控制器，提供验证码、注册、登录、登出、当前用户与密码找回接口（/api/v1/auth）。
 * 主要内容：基于 JdbcTemplate 直接操作 users、auth_captcha_challenges、auth_verification_codes、auth_sessions 等表，依赖 BCrypt 加密、JavaMailSender/RestClient 发送验证码，并用 AWT 生成图形验证码。
 */
package com.marketing.businessapi.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DuplicateKeyException;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

import static com.marketing.businessapi.auth.CredentialRules.isEmail;

@RestController @RequestMapping("/api/v1/auth")
public class AuthController {
 private final JdbcTemplate db; private final JavaMailSender mail; private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder();
 private final SecureRandom random=new SecureRandom(); private final String from,smsUrl,smsToken; private final boolean secureCookie,registrationEnabled; private final RestClient rest;
 public AuthController(JdbcTemplate db,JavaMailSender mail,RestClient.Builder rest,@Value("${app.auth.mail-from:}") String from,@Value("${app.auth.secure-cookie:true}") boolean secureCookie,@Value("${app.auth.registration-enabled:true}") boolean registrationEnabled,@Value("${app.auth.sms-url:}") String smsUrl,@Value("${app.auth.sms-token:}") String smsToken){this.db=db;this.mail=mail;this.from=from;this.secureCookie=secureCookie;this.registrationEnabled=registrationEnabled;this.smsUrl=smsUrl;this.smsToken=smsToken;this.rest=rest.build();}
 public record Challenge(String captchaId,String imageData){}
 public record CodeRequest(@NotBlank @Size(max=254) String account,@NotBlank @Size(max=36) String captchaId,@NotBlank @Pattern(regexp="[0-9]{4}") String captchaAnswer,@NotBlank @Pattern(regexp="RESET") String purpose){}
 public record Register(@NotBlank @Size(max=32) String account,@NotBlank @Size(max=256) String password,@NotBlank @Size(max=36) String captchaId,@NotBlank @Pattern(regexp="[0-9]{4}") String captchaAnswer,boolean acceptedTerms){}
 public record Login(@NotBlank @Size(max=254) String account,@NotBlank @Size(max=256) String password,@NotBlank @Size(max=36) String captchaId,@NotBlank @Pattern(regexp="[0-9]{4}") String captchaAnswer,boolean rememberMe){}
 public record Recover(@NotBlank @Size(max=254) String account,@NotBlank @Pattern(regexp="[0-9]{6}") String code,@NotBlank @Size(max=256) String newPassword){}
 public record User(String userId,String account){}
  @GetMapping("/captcha") public Challenge captcha(jakarta.servlet.http.HttpServletRequest request){String requester=sha(request.getRemoteAddr()==null?"unknown":request.getRemoteAddr());Integer count=db.queryForObject("SELECT COUNT(*) FROM auth_captcha_challenges WHERE requester_hash=? AND expires_at>DATE_ADD(NOW(3),INTERVAL 1 MINUTE)",Integer.class,requester);if(count!=null&&count>=20)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"验证码请求过于频繁，请稍后重试");String id=UUID.randomUUID().toString(),answer=String.format("%04d",random.nextInt(10000));db.update("INSERT INTO auth_captcha_challenges(captcha_id,requester_hash,answer_hash,expires_at) VALUES(?,?,?,?)",id,requester,sha(answer),LocalDateTime.now().plusMinutes(3));return new Challenge(id,captchaImage(answer));}
  @PostMapping("/code") @Transactional public void sendCode(@Valid @RequestBody CodeRequest r){validateContact(r.account());verifyCaptcha(r.captchaId(),r.captchaAnswer());List<String> users=db.query("SELECT user_id FROM users WHERE account=? AND account_type IN ('EMAIL','PHONE') FOR UPDATE",(rs,i)->rs.getString(1),r.account());if(users.isEmpty())return;List<Long> recent=db.query("SELECT code_id FROM auth_verification_codes WHERE account=? AND purpose='RESET' AND created_at>DATE_SUB(NOW(3),INTERVAL 60 SECOND) ORDER BY created_at DESC LIMIT 1 FOR UPDATE",(rs,i)->rs.getLong(1),r.account());if(!recent.isEmpty())return;String code=String.format("%06d",random.nextInt(1000000));try{if(isEmail(r.account())){if(from.isBlank())throw new IllegalStateException("邮件验证码服务未配置");SimpleMailMessage msg=new SimpleMailMessage();msg.setFrom(from);msg.setTo(r.account());msg.setSubject("灵感设计室验证码");msg.setText("验证码："+code+"，5 分钟内有效。若非本人操作请忽略。");mail.send(msg);}else{if(smsUrl.isBlank()||smsToken.isBlank())throw new IllegalStateException("短信验证码服务未配置");rest.post().uri(smsUrl).header(HttpHeaders.AUTHORIZATION,"Bearer "+smsToken).contentType(MediaType.APPLICATION_JSON).body(Map.of("to",r.account(),"message","灵感设计室验证码："+code+"，5 分钟内有效。若非本人操作请忽略。")).retrieve().toBodilessEntity();}}catch(RuntimeException e){return;}db.update("UPDATE auth_verification_codes SET consumed_at=NOW(3) WHERE account=? AND purpose='RESET' AND consumed_at IS NULL",r.account());db.update("INSERT INTO auth_verification_codes(account,purpose,code_hash,expires_at) VALUES(?,'RESET',?,?)",r.account(),passwords.encode(code),LocalDateTime.now().plusMinutes(5));}
  @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED) @Transactional(noRollbackFor=ResponseStatusException.class) public void register(@Valid @RequestBody Register r){requireRegistrationEnabled();if(!r.acceptedTerms())bad("请先同意用户协议和隐私政策");validateRegistrationAccount(r.account());strong(r.password());verifyCaptcha(r.captchaId(),r.captchaAnswer());Integer n=db.queryForObject("SELECT COUNT(*) FROM users WHERE account=?",Integer.class,r.account());if(n!=null&&n>0)bad("账号已存在，请换一个");try{db.update("INSERT INTO users(user_id,account,account_type,password_hash,terms_accepted_at,privacy_accepted_at) VALUES(?,?,'USERNAME',?,NOW(3),NOW(3))","usr_"+UUID.randomUUID().toString().replace("-",""),r.account(),passwords.encode(r.password()));}catch(DuplicateKeyException e){bad("账号已存在，请换一个");}}
  @PostMapping("/login") public ResponseEntity<User> login(@Valid @RequestBody Login r){
    validateAccount(r.account());
    if(!CredentialRules.isPrintablePassword(r.password()))throw invalidLogin();
    verifyCaptcha(r.captchaId(),r.captchaAnswer());
    if(r.password().length()>CredentialRules.MAX_PASSWORD_LENGTH)throw invalidLogin();
    var rows=db.query("SELECT user_id,password_hash,status,locked_until FROM users WHERE account=?",(rs,i)->new Object[]{rs.getString(1),rs.getString(2),rs.getString(3),rs.getTimestamp(4)},r.account());if(rows.isEmpty())throw invalidLogin();Object[] u=rows.get(0);if(!"ACTIVE".equals(u[2]))throw invalidLogin();if(u[3]!=null){LocalDateTime lockedUntil=((java.sql.Timestamp)u[3]).toLocalDateTime();if(lockedUntil.isAfter(LocalDateTime.now()))throw invalidLogin();db.update("UPDATE users SET failed_attempts=0,locked_until=NULL WHERE user_id=? AND locked_until<=NOW(3)",u[0]);}if(!passwords.matches(r.password(),(String)u[1])){db.update("UPDATE users SET locked_until=IF(failed_attempts+1>=5,DATE_ADD(NOW(3),INTERVAL 15 MINUTE),locked_until),failed_attempts=failed_attempts+1 WHERE user_id=?",u[0]);throw invalidLogin();}db.update("UPDATE users SET failed_attempts=0,locked_until=NULL WHERE user_id=?",u[0]);String token=UUID.randomUUID()+"."+UUID.randomUUID();int days=r.rememberMe()?30:1;db.update("INSERT INTO auth_sessions(session_id,user_id,token_hash,expires_at) VALUES(?,?,?,?)",UUID.randomUUID().toString(),u[0],sha(token),LocalDateTime.now().plusDays(days));ResponseCookie.ResponseCookieBuilder cookieBuilder=ResponseCookie.from("MCP_SESSION",token).httpOnly(true).secure(secureCookie).sameSite("Lax").path("/");if(r.rememberMe())cookieBuilder.maxAge(Duration.ofDays(days));return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,cookieBuilder.build().toString()).body(new User((String)u[0],r.account()));}
 @PostMapping("/logout") public ResponseEntity<Void> logout(@CookieValue(value="MCP_SESSION",required=false) String token){if(token!=null)db.update("UPDATE auth_sessions SET revoked_at=NOW(3) WHERE token_hash=?",sha(token));return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,ResponseCookie.from("MCP_SESSION","").httpOnly(true).secure(secureCookie).sameSite("Lax").path("/").maxAge(0).build().toString()).build();}
 @GetMapping("/me") public ResponseEntity<?> me(@CookieValue(value="MCP_SESSION",required=false) String token){if(token==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");var users=db.query("SELECT u.user_id,u.account FROM auth_sessions s JOIN users u ON u.user_id=s.user_id WHERE s.token_hash=? AND s.revoked_at IS NULL AND s.expires_at>NOW(3)",(rs,i)->new User(rs.getString(1),rs.getString(2)),sha(token));if(users.isEmpty())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");return ResponseEntity.ok(users.get(0));}
  @PostMapping("/recover") @Transactional(noRollbackFor=ResponseStatusException.class) public void recover(@Valid @RequestBody Recover r){validateContact(r.account());strong(r.newPassword());consumeCode(r.account(),"RESET",r.code());int n=db.update("UPDATE users SET password_hash=?,failed_attempts=0,locked_until=NULL WHERE account=? AND account_type IN ('EMAIL','PHONE')",passwords.encode(r.newPassword()),r.account());if(n==0)bad("账号或验证码无效");db.update("UPDATE auth_sessions s JOIN users u ON u.user_id=s.user_id SET s.revoked_at=NOW(3) WHERE u.account=? AND s.revoked_at IS NULL",r.account());}
 private void requireRegistrationEnabled(){if(!registrationEnabled)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"自助注册暂未开放");}
 private void verifyCaptcha(String id,String answer){List<String> h=db.query("SELECT answer_hash,attempts FROM auth_captcha_challenges WHERE captcha_id=? AND consumed_at IS NULL AND expires_at>NOW(3)",(rs,i)->rs.getString(1)+":"+rs.getInt(2),id);if(h.isEmpty())bad("验证码错误或已过期");String[] entry=h.get(0).split(":",2);if(!MessageDigest.isEqual(entry[0].getBytes(StandardCharsets.UTF_8),sha(answer.trim()).getBytes(StandardCharsets.UTF_8))){db.update("UPDATE auth_captcha_challenges SET consumed_at=IF(attempts+1>=5,NOW(3),consumed_at),attempts=attempts+1 WHERE captcha_id=? AND consumed_at IS NULL AND attempts<5",id);bad("验证码错误或已过期");}int consumed=db.update("UPDATE auth_captcha_challenges SET consumed_at=NOW(3) WHERE captcha_id=? AND consumed_at IS NULL AND attempts<5 AND expires_at>NOW(3)",id);if(consumed!=1)bad("验证码错误或已过期");}
 private void consumeCode(String account,String purpose,String code){List<String> rows=db.query("SELECT code_id,code_hash,attempts FROM auth_verification_codes WHERE account=? AND purpose=? AND consumed_at IS NULL AND expires_at>NOW(3) ORDER BY code_id DESC LIMIT 1",(rs,i)->rs.getLong(1)+":"+rs.getString(2)+":"+rs.getInt(3),account,purpose);if(rows.isEmpty())bad("账号或验证码无效");String[] row=rows.get(0).split(":",3);if(Integer.parseInt(row[2])>=5)bad("账号或验证码无效");long id=Long.parseLong(row[0]);if(!passwords.matches(code,row[1])){db.update("UPDATE auth_verification_codes SET consumed_at=IF(attempts+1>=5,NOW(3),consumed_at),attempts=attempts+1 WHERE code_id=? AND consumed_at IS NULL AND attempts<5",id);bad("账号或验证码无效");}int consumed=db.update("UPDATE auth_verification_codes SET consumed_at=NOW(3) WHERE code_id=? AND consumed_at IS NULL AND attempts<5 AND expires_at>NOW(3)",id);if(consumed!=1)bad("账号或验证码无效");}
 public static void strong(String password) {
   if (!CredentialRules.isStrongPassword(password)) bad(CredentialRules.PASSWORD_HINT);
 }
 private String captchaImage(String answer){BufferedImage image=new BufferedImage(120,42,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(new Color(240,238,255));g.fillRect(0,0,120,42);for(int i=0;i<9;i++){g.setColor(new Color(random.nextInt(150)+70,random.nextInt(150)+70,random.nextInt(150)+70));g.drawLine(random.nextInt(120),random.nextInt(42),random.nextInt(120),random.nextInt(42));}g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,24));for(int i=0;i<answer.length();i++){g.setColor(new Color(50+random.nextInt(100),40+random.nextInt(80),130+random.nextInt(100)));g.drawString(answer.substring(i,i+1),17+i*24,29+random.nextInt(7)-3);}g.dispose();try{ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(image,"png",out);return "data:image/png;base64,"+Base64.getEncoder().encodeToString(out.toByteArray());}catch(IOException e){throw new IllegalStateException("验证码图片生成失败",e);}}
 private void validateContact(String account) {
   if (!CredentialRules.isContact(account)) bad("请输入有效邮箱或手机号");
 }
 private void validateRegistrationAccount(String account) {
   if (!CredentialRules.isUsername(account)) {
     bad("账号需为 3–32 位，以英文字母或数字开头，可包含下划线和连字符，不能使用手机号或邮箱");
   }
 }
 private void validateAccount(String account) {
   if (!CredentialRules.isUsername(account) && !CredentialRules.isContact(account)) bad("请输入有效账号");
 }
 private String sha(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 private static void bad(String m){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,m);} private ResponseStatusException invalidLogin(){return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账号或密码错误");}
}
