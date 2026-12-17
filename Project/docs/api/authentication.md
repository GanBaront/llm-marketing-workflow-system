# 账户认证

新注册账号使用自定义用户名，不收集手机号或邮箱。注册和登录使用图形验证码。密码重置仍面向已绑定邮箱或手机号的既有账号。

## 账号与密码规则

- 自定义用户名为 3–32 位，以英文字母或数字开头，其余字符可使用英文字母、数字、下划线和连字符。不能直接使用手机号或邮箱注册。首个预置账号遵守同一规则。
- 登录仍接受既有的 ASCII 邮箱和手机号，重置密码也支持这两种联系方式。
- 注册、重置和修改密码时，新密码为 10–72 位，必须包含大写英文字母、小写英文字母、数字和半角符号。允许普通空格，保留首尾空格，空格不计作符号。
- 所有密码只接受可打印 ASCII 字符（U+0020 至 U+007E）。登录密码和修改密码时的当前密码不得为空、全为空格或超过 72 位，不重新检查新密码的强度要求。

这些规则不会改写已有账号或密码。含中文、全角字符等不受支持字符的账号或密码将无法登录。用户昵称仍可使用中文。

## API

所有路径以 `/api/v1/auth` 为前缀。验证码、注册和密码重置成功时返回空响应；登录成功通过 `MCP_SESSION` HttpOnly Cookie 建立会话。

| 方法与路径 | 用途 | 请求要点 | 成功响应 |
| --- | --- | --- | --- |
| `GET /captcha` | 获取图形验证码 | 无 | `{ "captchaId": "...", "imageData": "data:image/png;base64,..." }` |
| `POST /code` | 发送密码重置验证码 | 已注册的邮箱或手机号、`captchaId`、`captchaAnswer`、`purpose: "RESET"` | `200`，空响应；降低账号枚举风险 |
| `POST /register` | 注册自定义账号 | `account`、`password`、`captchaId`、`captchaAnswer`、`acceptedTerms: true` | 默认开放时 `201`；账号重复时 `400` |
| `POST /login` | 登录 | `account`、`password`、`captchaId`、`captchaAnswer`、`rememberMe` | `200`，返回 `{ "userId": "...", "account": "..." }` 并设置会话 Cookie |
| `GET /me` | 获取当前会话账号 | 浏览器需携带 `MCP_SESSION` Cookie | `200`，返回账号信息；未登录时 `401` |
| `POST /logout` | 注销当前会话 | 浏览器携带 `MCP_SESSION` Cookie | `204`，撤销服务端会话并清除 Cookie |
| `POST /recover` | 重置密码 | `account`、`code`、`newPassword` | `200`，空响应；撤销该账号已有会话 |

登录请求示例：

```json
{
  "account": "gan@example.com",
  "password": "StrongPassword1!",
  "captchaId": "captcha-uuid",
  "captchaAnswer": "4821",
  "rememberMe": false
}
```

注册请求示例：

```json
{
  "account": "Gan_001",
  "password": "StrongPassword1!",
  "captchaId": "captcha-uuid",
  "captchaAnswer": "4821",
  "acceptedTerms": true
}
```

错误响应沿用平台 JSON 结构 `{ "code": "...", "message": "...", "traceId": "..." }`；未登录访问业务 API 返回 `401`。生产默认要求 HTTPS，HTTP 账户请求返回 `426 HTTPS_REQUIRED`。

重置验证码 5 分钟有效，错误 5 次失效。同一账号 60 秒内不可重复发送。图形验证码以 PNG 图片返回，3 分钟有效，错误 5 次失效，并限制来源地址每 2 分钟最多申请 20 次。密码采用 BCrypt，登录失败 5 次锁定 15 分钟。重置密码后该账号的已有会话全部失效。会话令牌只以 SHA-256 哈希保存，Cookie 为 HttpOnly、SameSite=Lax，生产默认启用 Secure。

重置密码接口对不存在的账号返回相同成功响应，但不会发送验证码，以降低账号枚举和验证码滥用风险。注册只要求自定义用户名、强密码、图形验证码和协议确认；用户名在数据库中唯一。通过 `AUTH_REGISTRATION_ENABLED=false` 可暂停注册，前端通过 `VITE_AUTH_REGISTRATION_ENABLED=false` 同步隐藏注册入口。

认证成功后，业务请求默认使用当前账号的个人空间。访问团队数据时通过 `X-Workspace-Id` 指定组织，服务端按当前成员身份、角色和部门范围校验访问权限。平台管理员也须具有相应的组织成员身份。详见[个人空间与组织协作](../architecture/workspaces.md)。

## 配置

注册默认开放。只有在暂停注册时，才将后端 `AUTH_REGISTRATION_ENABLED` 和前端构建变量 `VITE_AUTH_REGISTRATION_ENABLED` 都设为 `false`。密码重置服务按使用的联系方式配置 SMTP（`MAIL_HOST`、`MAIL_PORT`、`MAIL_USERNAME`、`MAIL_PASSWORD`、`AUTH_MAIL_FROM`）或短信供应商（`AUTH_SMS_URL`、`AUTH_SMS_TOKEN`）；没有配置时，登录和自定义账号注册仍可用。令牌/密码不得提交到 Git。

认证迁移只创建用户表，不会写入初始账号。若需管理员预置首个账号，可在 IntelliJ 业务 API 运行配置中临时设置 `AUTH_BOOTSTRAP_ACCOUNT`、`AUTH_BOOTSTRAP_PASSWORD` 和 `AUTH_BOOTSTRAP_TERMS_ACCEPTED=true`；当用户表为空时，使用同一用户名规则创建首个账号。密码只以 BCrypt 哈希保存；初始化成功后应移除这三项。必须先确认账号持有人已阅读并同意用户协议和隐私政策。用户表已有记录时，初始化配置不会新增或修改账号。

自定义用户名没有绑定的邮箱或手机号，因此无法使用现有密码重置验证码；忘记密码时需联系管理员处理。既有邮箱/手机号账号仍可按原流程重置密码。

本地 HTTP 开发时，在 IntelliJ 的业务 API 运行配置中设置 `AUTH_REQUIRE_HTTPS=false` 和 `AUTH_SECURE_COOKIE=false`。生产保持这两个值为 `true`，并在反向代理/负载均衡器配置 HTTPS 和 HTTP 到 HTTPS 跳转。账户 API 在非 HTTPS 请求时会返回 `426 HTTPS_REQUIRED`。应用通过 `server.forward-headers-strategy=framework` 识别反向代理的 HTTPS 信息；代理必须覆盖客户端传入的转发头，且业务 API 端口不能直接暴露到公网。应用本身不终止 TLS。

先执行 `database/migrations/2026-11-09-authentication.sql`。协议和隐私说明须在上线前由项目方审定替换为正式内容。
