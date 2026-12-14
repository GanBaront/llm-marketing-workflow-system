/*
 * 文件职责：全局会话鉴权拦截器（HandlerInterceptor），保护 /api/v1/** 业务接口。
 * 主要内容：校验 MCP_SESSION Cookie 与 auth_sessions 表中的会话哈希及有效期，通过后将 authenticatedUserId 写入请求属性，否则返回 401 JSON 响应。
 */
package com.marketing.businessapi.auth;

import jakarta.servlet.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

public class SessionInterceptor implements HandlerInterceptor {
 private final JdbcTemplate db;
 public SessionInterceptor(JdbcTemplate db){this.db=db;}
 @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler){
  String path=request.getRequestURI(); if(!path.startsWith("/api/v1/")||path.startsWith("/api/v1/auth/"))return true;
  Cookie[] cookies=request.getCookies(); if(cookies!=null)for(Cookie c:cookies)if("MCP_SESSION".equals(c.getName())){
   String hash=sha(c.getValue()); var ids=db.query("SELECT s.user_id FROM auth_sessions s JOIN users u ON u.user_id=s.user_id WHERE s.token_hash=? AND s.revoked_at IS NULL AND s.expires_at>NOW(3) AND u.status='ACTIVE'",(rs,n)->rs.getString(1),hash);
   if(!ids.isEmpty()){request.setAttribute("authenticatedUserId",ids.get(0));request.setAttribute("currentSessionHash",hash);return true;}
  }
  response.setStatus(401);response.setContentType("application/json;charset=UTF-8");Object trace=request.getAttribute("traceId");String traceId=trace==null?UUID.randomUUID().toString():trace.toString();try{response.getWriter().write("{\"code\":\"UNAUTHORIZED\",\"message\":\"请先登录\",\"traceId\":\""+traceId+"\"}");}catch(Exception ignored){}return false;
 }
 private String sha(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
