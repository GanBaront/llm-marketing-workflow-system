# 个人空间和组织协作

每个账号都有独立的个人空间。左上角空间选择器可以创建组织、用邀请码加入组织或切换到已加入的组织。每个标签页单独选择空间。切换时刷新工作台，避免上一个空间的任务轮询和画布继续显示。

## 角色与范围

| 身份 | 工作范围 |
| --- | --- |
| 个人空间所有者 | 管理自己的商品、活动、知识、任务、画布和素材，可直接发布知识、登记文案和图片的发布状态。没有审核队列或审核提醒。 |
| 组织所有者 | 管理组织内业务、成员、部门、邀请码和日志。独有授予管理员、转让所有权和解散组织的权限。 |
| 组织管理员 | 管理业务和普通成员，可授予业务角色。指定部门时限于该部门，不能变更所有者、管理员或自己的权限。 |
| 商品资料管理员 | 维护品牌、商品、事实、素材和知识，发布审核通过的知识版本。 |
| 内容创作者 | 生成内容，管理自己的任务和工作流，上传素材。 |
| 内容审核员 | 阅读任务和画布，审核他人的文案、图片和知识资料。 |
| 运营发布员 | 维护营销活动，阅读任务和画布，为审核通过的营销内容登记发布。 |
| 普通成员 | 查看品牌、商品、知识和组织共享素材，预览和下载素材。 |
| 平台管理员 | 管理平台账号和 AI 服务。访问业务数据仍须拥有相应的个人空间或组织身份。 |

在「组织管理 → 成员与权限 → 调整权限」中可组合四个业务角色。普通成员、管理员和所有者分别是独立身份。已登录成员发出下一次请求时，后端重新查询当前成员记录。成员被移除或组织解散后，原会话失去该组织的访问权限。

## 角色与推荐部门

创建组织时自动建立以下七个部门。已有组织可由所有者或管理全组织的管理员在「组织管理 → 部门 → 补齐预设部门」中添加缺失的部门。系统按名称匹配，跳过同名部门，保留现有成员归属。预设部门改名后按自定义部门使用，再次补齐会新增原名称的部门。

| 团队角色 | 推荐部门 |
| --- | --- |
| 组织所有者 | 总经理办公室 |
| 组织管理员 | 综合管理部 |
| 商品资料管理员 | 商品管理部 |
| 内容创作者 | 内容创作部 |
| 内容审核员 | 内容审核部 |
| 运营发布员 | 营销运营部 |
| 普通成员 | 综合事务部 |

部门推荐只用于分工，不会自动授予权限。所有者始终管理全组织，管理员保留原有管理范围。为管理员指定某个部门后，其管理权限仅限该部门。

为未分配部门的成员选择单一业务角色时，系统会预选对应部门，保存后生效。已有部门或手动选择优先。兼任多个角色时，可从推荐部门中选一个作为所属部门。部门管理员只能在本部门内调整成员。

全组织管理者在页面生成邀请码时，默认选中综合事务部（如有），可改选其他部门或不指定。部门管理员只能邀请新成员加入本部门。

邀请码可指定部门、有效天数（1 至 30）和使用次数（1 至 500）。明文仅在生成后显示一次，数据库只保存摘要。使用者核对组织名称后以普通成员加入。邀请被撤销、次数用尽或已过期时不能继续使用。管理员失去管理范围时，其签发的邀请会失效。

## 审核与发布

- 团队成功生成的候选文案和启用的图片素材自动进入审核队列。画布临时图片在保存到素材库后进入队列。审核员不可审核自己的内容，兼任多职和所有者也遵循此限制。知识版本的原作者、参与编辑的成员和实际提交人均不能审核该版本。
- 已通过审核或已登记发布的内容会锁定，避免删除源任务连带清除成品。运营发布员仅能在审核与发布页面查看已通过的内容。
- 「登记发布」保存执行人和时间。对外发稿仍由运营人员在对应渠道完成，系统未调用第三方渠道的发布接口。
- 个人知识草稿可直接发布。组织知识审核与营销内容登记发布各自独立。AI 检索仅使用当前空间已发布的知识版本。

## 接口约定

所有路径均以 `/api/v1` 为前缀。业务请求携带会话 Cookie 和 `X-Workspace-Id`。省略空间或使用 `personal` 时访问当前用户个人空间。普通图片标签无法传请求头，仅素材文件接口接受 `?workspaceId=`，同时存在时请求头优先。数据库里的素材地址不包含空间参数。

| 路径 | 操作 |
| --- | --- |
| `GET /workspace` | 获取当前空间、用户、部门、角色和有效权限 |
| `GET /organizations`、`POST /organizations` | 列出本人组织，创建组织 |
| `POST /organizations/preview`、`POST /organizations/join` | 核对邀请码、加入组织 |
| `GET /organizations/manage` | 查看授权范围内的成员、部门、邀请和最近 100 条组织日志 |
| `/organizations/departments`、`/organizations/invites` | 新建、重命名或移除部门，签发或撤销邀请 |
| `PUT /organizations/members/{userId}`、`DELETE /organizations/members/{userId}` | 调整成员角色与部门，移除成员 |
| `POST /organizations/leave`、`/transfer`、`/dissolve` | 退出、转让所有权、解散组织 |
| `/reviews`、`/reviews/images` | GET 查询，PUT 追加资源 ID 提交审核结果，POST 追加 `/{id}/publish` 登记发布 |

## MySQL 8 升级

1. 备份数据库和素材目录，暂停旧版服务写入。先补齐截至 2026-12-15 的迁移。新库先执行 [schema.sql](../../database/schema.sql)，再按文件名顺序执行迁移。
2. 运行 02 前，若旧库只有一个用户，脚本自动选中该账号。若只有一名在 `user_settings` 标记的管理员，迁移脚本也可自动识别。其余存在业务数据的多账号库，须在同一连接先执行 `SET @legacy_owner_id='已核对的用户ID'`。账号归属不明确时脚本在变更业务表前停止。
3. 在已选中目标数据库的连接里执行 [01 组织结构](../../database/migrations/2026-12-16-01-organizations.sql) 和 [02 空间归属](../../database/migrations/2026-12-16-02-workspaces.sql)。第二个脚本只能执行一次，使用遇错即停的客户端。MySQL 的 DDL 会隐式提交，恢复时使用备份。
4. 历史项目和通知按原所有者归入个人空间，原共享业务数据归入选定账号的个人空间。创建组织后不会自动公开个人数据。核对下方查询无缺失后启动新版业务 API 和前端。
5. 可选演示数据需在建好账号后导入。导入后在同一连接执行 [演示数据归属](../../database/seeds/assign_demo_workspace.sql)。多账号库先为 `@demo_owner_id` 指定演示账号的用户 ID。

```sql
SELECT 'products' AS resource, COUNT(*) AS unassigned FROM products WHERE space_id=''
UNION ALL SELECT 'tasks', COUNT(*) FROM generation_tasks WHERE space_id='' OR creator_id=''
UNION ALL SELECT 'materials', COUNT(*) FROM marketing_assets WHERE space_id='' OR creator_id=''
UNION ALL SELECT 'knowledge', COUNT(*) FROM knowledge_articles WHERE space_id=''
UNION ALL SELECT 'workflows', COUNT(*) FROM creative_projects WHERE space_id='';
```

## 验证

在已迁移的**独立测试库**配置 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`。在 `Project/backend/business-api` 运行下列 PowerShell 命令。整套测试覆盖登录、跨组织访问、同级成员、部门限制、并发使用邀请、原会话降权、个人免审、发布锁定及通知隔离。排除的测试会调用真实图片模型。

```powershell
$env:WORKSPACE_TEST_MYSQL='true'
$env:ORGANIZATION_TEST_MYSQL='true'
$env:KNOWLEDGE_TEST_MYSQL='true'
$env:PRODUCT_IMAGE_TEST_MYSQL='true'
$env:NOTIFICATION_TEST_MYSQL='true'
$env:SETTINGS_TEST_MYSQL='true'
mvn "-Dtest=*Test,*IT,!ProductImageDemoIT" test
```
