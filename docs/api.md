# New-API Android 客户端接口

依据 `new-api` 检出 `6e40d9a63`。路径以 `/api` 开头，表内保留注册路由的尾斜杠。`int` 是 JSON 整数，涉及金额额度、计数与时间建议使用 Kotlin `Long`，`number` 可有小数，`?` 表示可省略或可为 `null`，具体以接口说明为准。未列请求体或查询参数时，该调用无需提供它们。

## 1. 通用约定

- 客户端对标准 POST、PUT、PATCH、DELETE 响应检查 HTTP 成功状态和布尔值 `success:true`。返回值为 Unit 时允许无 `data` 或 `data:null`，也允许 HTTP 204 无响应体。HTTP 200 空响应、空对象或仅有 `error` 不能确认写入。渠道测速、余额等定制 GET 仍按各自的顶层字段解码。

- JSON 写请求发送 `Content-Type: application/json`。通常成功为 HTTP 200 `{"success":true,"message":"","data":…}`，部分成功无 `data` 或 `data:null`。许多业务错误也返回 200，须同时看 HTTP 状态和 `success`。常规错误有 `success:false`, `message:string`，可能带 `code:string`, `message_key:string`, `message_params:object`。`message_key` 是前端翻译键，业务分支优先用稳定的 `code`。定制响应在下文标注。
- 标准分页查询 `p:int` 从 1 开始，`page_size:int` 默认 10、上限 100，兼容 `ps`、`size`。查询使用 `p`，输出使用 `page`。标准 `data={page:int,page_size:int,total:int,items:array}`，渠道列表另有形状。列表宜将 `null` 数组视为空。
- 本文查询时间与创建、到期、兑换、测试时间均为 Unix 秒，`response_time` 为毫秒，日志 `use_time` 为秒。`QuotaPerUnit` 默认 500000，`USD=quota/quota_per_unit`。以 `/api/status` 为准，`quota_display_type` 为 `USD`、`CNY`、`CUSTOM`、`TOKENS`。`CNY` 再乘 `usd_exchange_rate`，`CUSTOM` 再乘 `custom_currency_exchange_rate` 并用 `custom_currency_symbol`，`TOKENS` 直接显示原始额度。

## 2. Android 鉴权

### 密码登录与会话续期

1. `GET /api/user/login/encryption-key` 公开。`data={enabled:bool}`，启用时还有 `kid:string,public_key:string`（SPKI PEM）。`POST /api/user/login` 的 `username:string` 必填。关闭加密时发送 `password:string`，启用时发送 `password_encrypted:string,encryption_key_id:string`，其中 `encryption_key_id=kid`，明文 `password` 不能替代。服务端支持标准 Base64 的 RSA-OAEP（SHA-256，空 label），也支持 `v2.<wrappedKey>.<nonce>.<ciphertext>`，后三段严格标准 Base64，AES-256-GCM、12 字节 nonce、密文尾部带 16 字节 tag、AAD 为 UTF-8 `password-v2:<kid>`，32 字节 AES 密钥经 RSA-OAEP SHA-256（label 为 `password-v2`）封装。加密开关 `PASSWORD_LOGIN_ENCRYPTION_ENABLED` 默认 false。站点也可关闭密码登录。
2. 若状态 `turnstile_check=true`，登录 URL 追加 `?turnstile=<挑战响应>`，挑战使用 `turnstile_site_key`。`POST /api/user/checkin` 同样受此中间件约束。启用挑战的站点需要可完成 Turnstile 的交互页面，服务端验证挑战响应。
3. 若登录返回 `data.require_verification=true`，读取 `flow_token:string,expires_at:int,methods:[{method:string,available:bool,reason?:string}]`，流程有效期 5 分钟。支持 `2fa` 时，向 `POST /api/user/login/2fa`（或 `/api/user/login/verify`）提交 `{flow_token:string,method:"2fa",code:string}`，使用 TOTP 或备份码。`method` 省略时默认为 `2fa`。Passkey 登录验证走 `/api/user/login/passkey/begin` 和 `/finish`。等完成挑战再读取凭证。
4. 完成登录后 `data={access_token:string,token_type:"Bearer",access_expires_at:int,user:SelfUser,session:Session}`。`Session={sid:string,current:bool,login_method:string,ip:string,user_agent:string,created_at:int,last_active_at:int,expires_at:int}`。JWT 有效期 15 分钟，会话有效期为创建后 30 天。响应以 `Set-Cookie` 提供 `new_api_refresh`（HttpOnly、SameSite=Strict、Path=`/api/user/auth`）和浏览器提示 `new_api_has_session`。刷新凭证只在 Cookie 中。
5. 管理 API 一律用 `Authorization: Bearer <data.access_token>`；本版本 dashboard 鉴权无 `New-Api-User` 要求，普通业务接口靠 Bearer。刷新 `POST /api/user/auth/refresh` 无请求体，带 `Cookie: new_api_refresh=<value>`，推荐带 `X-Auth-Session: <session.sid>`，无需 Bearer。开启 `SESSION_COOKIE_SECURE=true`（须配置 `SESSION_COOKIE_TRUSTED_URL`）时再带匹配的 `Origin: https://<服务源>`（或配置的受信任 HTTPS Origin；同样支持 Referer）。刷新成功时原子保存新 JWT、会话元数据和轮换的 Cookie。会话绝对到期日不顺延。客户端将刷新串行化；`AUTH_REFRESH_RACE` 后先检查本地是否已有更新的凭证，已撤销或绝对过期则重新登录。
6. `POST /api/user/auth/logout` 可用相同 Cookie、会话头及 Origin，亦可加 `Authorization: Bearer <JWT>`；JWT 路径可返回 `{revoked_sid:string,cookie_cleared:bool}`。成功可以清除 Cookie 并撤销会话。建议交互式 Android App 采用会话 JWT + 持久化的安全 Cookie jar，按 `access_expires_at` 续期并保留会话身份。固定用途自动化才单独使用按需授权的 PAT。

| HTTP | dashboard / 会话错误 `code` |
| --- | --- |
| 401 | `AUTH_UNAUTHORIZED` 缺凭证或无效；`AUTH_TOKEN_EXPIRED` 会话访问 JWT 到期；`AUTH_SESSION_REVOKED` 会话不可用；`AUTH_USER_DISABLED`、`AUTH_USER_INVALID`；`ACCESS_TOKEN_EXPIRED`、`ACCESS_TOKEN_LEGACY_RETIRED` |
| 403 | `AUTH_INSUFFICIENT_PRIVILEGE`、`AUTH_SESSION_REQUIRED`、`AUTH_ORIGIN_FORBIDDEN`、`ACCESS_TOKEN_ROUTE_UNDECLARED`、`ACCESS_TOKEN_SCOPE_DENIED` |
| 409 | `AUTH_SESSION_LIMIT`、`AUTH_SESSION_MISMATCH`、`AUTH_REFRESH_RACE` |
| 429 / 500 | `AUTH_SESSION_ISSUANCE_LIMIT` / `AUTH_INTERNAL_ERROR` |

安全证明绑定当前会话（或适用的 PAT）、操作与 context，并且仅可消费一次。缺失、到期或已消费通常是 403，对应 `SECURITY_PROOF_REQUIRED`、`SECURITY_PROOF_EXPIRED`、`SECURITY_PROOF_CONSUMED`。

### PAT 与旧版 access token

- 本版本实际路径为 `/api/user/access_tokens`，所有管理动作都需要会话 JWT。`GET /catalog` 后缀返回 `groups,max_tokens:int,default_expiry_days:int`（20 个、默认建议 30 天），`GET /scopes` 返回 `resources:Resource[]`（标签字典）。`groups` 为 `{group:string,resources:Resource[]}[]`；`Resource={resource:string,label_key:string,actions:[{action:string,label_key:string,description_key:string}]}`，scope 由 `resource:action` 拼成。`GET` 集合返回 `{items:PAT[],legacy:object|null}`。PAT 元数据 `id:int,name:string,token_ref:string,token_hint:string,scopes:string[],expires_at:int,last_used_at:int,last_used_ip:string,created_at:int`。
- `POST /api/user/access_tokens` 请求 `{name:string,scopes:string[],expires_at:int}`，名称去空白后 1–64 字符，`expires_at=0` 永久，否则至少距当前一小时。先 `GET /api/verify/methods?scope=access_token.generate` 查询可用方法，按照返回的方法做二次验证。`POST /api/verify` 支持 `{method,scope,context,code?,password?,password_encrypted?,encryption_key_id?}`；此操作的 `context={scopes:string[],expires_at:int}`，与创建请求的授予内容一致。完成后从 `data={proof_token:string,expires_at:int,method:string,scope:string}` 取 `proof_token` 放入创建请求头 `X-Security-Proof`。`data={token:string,item:PAT}` 中 `nap_` 开头的明文只在创建时返回。`PATCH /:id` 接受 `{name:string,scopes?:string[]}`，返回 `data:PAT`；提交 scopes 须 `access_token.update` 证明，context 为 `{token_id:int,scopes:string[]}`。`DELETE /:id` 和 `DELETE /legacy` 均须 `access_token.revoke` 证明，context 分别为 `{token_id:int}` 和 `{legacy:true}`，成功 `data:null`。
- PAT 调用使用 `Authorization: Bearer <nap_…>`，不需要 Cookie 或 `New-Api-User`。账号角色、路由 scope 与独立权限仍适用。本文覆盖的管理 scope 包含 `user:read/write`, `redemption:read/write`, `log:read`, `group:read/write`，Root 系统选项还需 `option:read/write`。`x:read/write` 表示两个独立字符串。渠道 scope 由各路由的权限生成，见渠道表。个人接口 scope 见各节。PAT 无法管理登录会话和 PAT 本身。旧版不带 `nap_` 的 access token 过渡期限 `LegacyAccessTokenRetireAt` 由首次启动新版的数据库记录为当时 +30 天，可从旧凭证元数据 `legacy.retire_at` 读取，到期拒绝。

## 3. 业务端点

权限标为用户（role 1）、Admin（10）、Root（100），较高角色可通过较低的中间件门槛。账号状态 `1` 启用、`2` 禁用。下文普通会话只检查角色与操作权限，PAT 另检查括号内的 scope。

### 站点与个人资料

`GET /api/status` 公开。Android 常用 `data` 字段：

- `string`：`version,system_name,logo,footer_html,server_address,docs_link,theme,quota_display_type,custom_currency_symbol,turnstile_site_key,data_export_default_time`。
- `number`：`quota_per_unit,usd_exchange_rate,custom_currency_exchange_rate,price,stripe_unit_price`。`int`：`start_time,log_max_range_days,quota_remind_threshold`。
- `bool`：`setup,checkin_enabled,turnstile_check,register_enabled,password_login_enabled,password_register_enabled,password_login_encryption_enabled,email_verification,display_in_currency,enable_data_export,log_export_enabled,default_use_auto_group,passkey_login,demo_site_enabled,self_use_mode_enabled,quota_remind_enabled,user_agreement_enabled,privacy_policy_enabled,enable_batch_update,enable_drawing,enable_task`。另有 OAuth 及控制台模块配置，发现功能时只依赖所需字段。

| 方法 / 路径 | 权限 | 参数与响应 |
| --- | --- | --- |
| `GET /api/user/self` | 用户 `profile:read` | `data=SelfUser`，与登录和刷新中的 `user` 相同。 |
| `PUT /api/user/self` | 用户 `profile:write` | `{username:string,display_name:string}` 更新资料。单独发送 `{sidebar_modules:string}`（JSON 字符串）或 `{language:string}` 修改偏好。改密码用 `{password:string,original_password?:string}`，附对应 `account.password.change` / `account.password.set` 的 `X-Security-Proof`。已有密码时需旧密码。成功返回 `has_password:bool,notification_warning:bool`，会话方式另有新的 `access_token,token_type,access_expires_at,session`。普通资料更新可无 `data`。 |
| `GET /api/user/self/groups` | 用户 `profile:read` | `data` 是组名 → `{ratio:number\|"auto",desc:string}`。公开 `GET /api/user/groups` 返回匿名可用组。 |
| `GET /api/user/models` | 用户 `profile:read` | `group:string` 可选，空为所有可用组，`auto` 解析自动组；`data:string[]`。 |
| `GET /api/user/checkin` | 用户 `wallet:read` | `month=YYYY-MM`，默认服务端当前月；`data={enabled:bool,min_quota:int,max_quota:int,stats:{total_quota:int,total_checkins:int,checkin_count:int,checked_in_today:bool,records:[{checkin_date:string,quota_awarded:int}]}}`。总额度与总次数为历史累计，`records` 为当月。 |
| `POST /api/user/checkin` | 用户 `wallet:write` | 开启 Turnstile 时带查询 `turnstile`；`data={quota_awarded:int,checkin_date:string}`，日期是 `YYYY-MM-DD`。 |
| `POST /api/user/topup` | 用户 `wallet:write` | `{key:string}`；后台确认支付合规后才能兑换，`data:int` 为到账额度。 |
| `GET /api/user/aff` | 用户 `wallet:read` | `data:string` 邀请码，缺失时会生成。 |
| `GET /api/user/sessions` | 用户会话 | `data:Session[]`。 |
| `DELETE /api/user/sessions/:sid` | 用户会话 | `data={revoked_sid:string,current:bool}`；找不到为 404 `AUTH_SESSION_NOT_FOUND`。 |
| `POST /api/user/sessions/revoke-others` | 用户会话 | `data={revoked_count:int}`。 |
| `GET /api/user/2fa/status` | 用户 `account_security:read` | `data={enabled:bool,locked:bool,backup_codes_remaining?:int}`。 |

`SelfUser` 的 `int` 字段为 `id,role,status,quota,used_quota,request_count,aff_count,aff_quota,aff_history_quota,inviter_id`，`bool` 为 `has_password`。`string` 为 `username,display_name,email,github_id,discord_id,oidc_id,wechat_id,telegram_id,linux_do_id,group,aff_code,setting,stripe_customer,sidebar_modules`。`setting` 与 `sidebar_modules` 是内部 JSON 字符串。`permissions` 含 `sidebar_settings:bool,sidebar_modules:object,admin_permissions:object`。

### 趋势与日志

| 方法 / 路径 | 权限 | 查询与 `data` |
| --- | --- | --- |
| `GET /api/data/self` | 用户 `usage:read` | `start_timestamp,end_timestamp:int`。使用日志窗口上限，建议显式给出两端。返回 `QuotaData[]`。 |
| `GET /api/data/` | Admin `log:read` | `start_timestamp,end_timestamp:int` 与 `username?:string`，返回 `QuotaData[]`。全局按模型及小时聚合，指定用户时另返回用户身份。 |
| `GET /api/data/users` | Admin `log:read` | 同样传起止秒；`QuotaData[]` 按 `username,created_at` 聚合。 |
| `GET /api/log/` | Admin `log:read` | 标准分页和下列日志过滤，另支持 `channel:int,username:string`；`items:Log[]`。 |
| `GET /api/log/self` | 用户 `usage:read` | 标准分页和下列公共日志过滤，绑定当前用户；`items:Log[]`，`channel_name` 清空，`id` 用分页位置重编号。普通用户受 `log_max_range_days` 限制。 |
| `GET /api/log/stat` | Admin `log:read` | `type,start_timestamp,end_timestamp,model_name,token_name,channel,group,username`；`data={quota:int,rpm:int,tpm:int}`。 |
| `GET /api/log/self/stat` | 用户 `usage:read` | 同上并绑定当前用户名，仍接受 `channel`。普通用户受日志范围限制。 |
| `GET /api/audit` | Admin + `audit:read`（Root 恒有；普通 Admin 默认没有，403） | 标准分页（`page_size` 上限 100）和下列审计过滤，另支持 `username:string`（精确）；`items:AuditLog[]`。非 Root 查看时排除 Root 的记录（`actor_role IN (1,10)`）。 |
| `GET /api/audit/self` | 用户 | 同上，服务端强制绑定当前用户、忽略 `username`，并剥掉 `other.admin_info` / `other.audit_info`。 |

- `QuotaData` 的 `int` 字段 `id,user_id,created_at,token_id,channel_id,token_used,count,quota,cache_read_tokens,cache_creation_tokens`；`string` 字段 `username,model_name,use_group,node_name`。聚合 SQL 未选出的字段为零值。`created_at` 是整点小时桶，区间含两端。七日趋势在客户端按目标时区按天汇总 `quota,token_used,count`，分模型用 `model_name`；空桶补零。须启用数据导出，数据经后台批量落库。
- 日志列表过滤：`type:int,start_timestamp:int,end_timestamp:int,model_name:string,token_name:string,group:string,request_id:string,upstream_request_id:string`。`type` 值 `0` 全部（记录枚举 Unknown）、`1` 充值、`2` 消费、`3` 管理、`4` 系统、`5` 错误、`6` 退款、`7` 登录。统计虽读取 `type`，实际固定统计消费；`quota` 为时间窗内额度，`rpm/tpm` 为最近 60 秒的请求数及输入加输出 token 数。
- `Log` 的 `int` 字段 `id,user_id,created_at,type,quota,prompt_tokens,completion_tokens,use_time,channel,token_id`；`bool` 字段 `is_stream`；`string` 字段 `content,username,token_name,model_name,channel_name,group,ip,other,request_id?,upstream_request_id?`。`other` 是 JSON 字符串，因日志类型与权限而异。消费日志常见 `model_ratio,group_ratio,completion_ratio,model_price,cache_ratio,user_group_ratio,frt:number` 和 `cache_tokens:int`。`frt` 为首响应毫秒数。模型重定向时可有 `is_model_mapped:bool,upstream_model_name:string`。敏感信息按用户、Admin、Root 可见层级裁剪。
- 审计日志（`v1.0.0-rc.34` 起，提交 `d8cb17744`）与普通日志分表保存，不受日志清理影响。登录、`type=3` 管理操作都改写进这里（`model/log.go` 的 `RecordLogWithAdminInfo` / `RecordLoginLog` → `RecordAuditLog`），普通日志表不再出现 `type=3/7` 的新记录。过滤：`start_timestamp,end_timestamp:int`（含两端，`end<start` 报错），`category=login|security|operation|access_token`（其他值报 `Invalid audit filters`），`success=true|false`（其他值报错，省略为全部），`request_id:string`（精确），`token_ref,exclude_token_ref:string`（64 位小写 hex）。按 `created_at DESC, event_id DESC` 排序。登录只记录成功，不记录失败。
- `AuditLog` 的 `int` 字段 `id,user_id,actor_role,created_at,status`，`bool` 字段 `success`，`string` 字段 `event_id,username,category,action,token_ref,auth_method,ip,user_agent,method,route,request_id,content`。`actor_role` 是事件发生时操作者的角色（`1/10/100`，`0` 未知只对 Root 可见）。`auth_method` 为 `session` 或 `access_token`。`route` 是路由模板（如 `/api/user/:id`）。`content` 是英文兜底文本，可能直接等于 `action`（服务端没有模板时）。`other` 是 JSON 对象（不是字符串）：`op:{action:string,params?:object}` 为本地化依据；`admin_info?:{admin_id:int,admin_username:string,admin_role:int,auth_method:string}` 是管理员操作者；`audit_info?:{method,route,path:string,status:int,success:bool,params?:{[路由参数]:string}}` 是中间件兜底记录的请求信息；`root_info?:object` 仅 Root 可见；登录另有 `login_method,user_agent:string`。
- 分类：`login` 登录（`action=login`，`params.method=password|2fa|passkey|wechat|telegram|oauth|oauth:<provider>`，可有 `verification_method`）；`security` 用户自己的安全操作（模型调用令牌 `token.create/update/status_update/delete/delete_batch/key_view/key_view_batch`，面板访问令牌 `access_token.*`，`user.2fa_*`、`user.password_change`、`user.security_verify` 等，无 `admin_info`）；`operation` 管理员操作（`channel.*`、`user.*`、`redemption.*`、`option.*` 等，带 `admin_info`；未登记的写操作为 `action=generic`、`params={method,route}`）；`access_token` 用 PAT 发起的请求（`action` 通常为空，失败时 `params.failure_reason=expired|scope_denied|route_undeclared|session_required`）。常用参数：`id,name`（对象）、`status`（渠道 `1` 启用 `2` 禁用 `3` 自动禁用；令牌 `1` 启用 `2` 禁用 `3` 过期 `4` 耗尽）、`from,to`、`changed_fields:string[]`、`count,total`、`target_user_id,target_username`、`quota,requested_quota`（额度原始值）。App 中文文案规则见 `ui/logs/AuditFormat.kt`，对照网页端 `web/src/features/usage-logs/lib/format.ts` 的 `AUDIT_TEMPLATES`。
- 日志页「管理」按服务端版本走两套接口：
  - `v1.0.0-rc.34` 及以后：`GET /api/audit`（管理员；403 时退回 `/api/audit/self`），普通用户 `GET /api/audit/self`。
  - 更早的版本没有这两个路由：Gin NoRoute 走 `controller.RelayNotFound`，返回 HTTP 404 和 `{"error":{"message":"Invalid URL (GET /api/audit)","type":"invalid_request_error","param":"","code":""}}`（没有 `success/message`，未登录也一样）。App 只在「404 且 `error.message` 为 `Invalid URL (… /api/audit…)`」时判定接口不存在，本会话记住，之后「管理」直接走 `GET /api/log/?type=3`（普通用户 `/api/log/self?type=3`），分类选「登录」时 `type=7`。这与 `rc.33` 网页端日志页按类型筛「管理」「登录」的请求相同（`web/src/features/usage-logs/api.ts` → `/api/log`）。其他错误照常提示。
  - App 用 JWT 会话登录，最低要求 `v1.0.0-rc.22`（登录响应开始带 `access_token`、`/api/user/auth/refresh` 出现）。所以会走到旧接口的服务端实际是 `rc.22`–`rc.33`；稳定版 `v0.13.x`、`v1.0.0-alpha.1` 登录不返回 `access_token`，App 无法登录。
  - 旧接口可用的条件：`type`、`start_timestamp,end_timestamp`；管理员另有 `username`（精确匹配 `logs.username`）。不取 `/api/log/stat`（这类记录没有消耗，RPM / TPM 与它无关），没有结果筛选。
  - `rc.11`–`rc.33` 的写法：`RecordOperationAuditLog` 写 `type=3`（管理员操作带 `admin_info`，用户自己的令牌、两步验证等安全操作不带），`RecordLoginLog` 写 `type=7`；`other` 是 JSON 字符串，带与审计日志相同的 `op:{action,params}`、`admin_info`、`audit_info`，`content` 是英文兜底，`username` 是操作者。`/api/log/self` 剥掉 `admin_info`、`audit_info`（`model/log.go` 的 `formatUserLogs`）。App 按 `op` 交给 `AuditFormat` 解读，与 `rc.33` 网页端 `renderAuditContent` 一致。
  - 更早（`v0.13.x`、`alpha.1`）以及 `rc.33` 的订阅重置仍走 `RecordLogWithAdminInfo`：`content` 是中文句子（金额来自 `logger.LogQuota`，形如 `＄5.000000 额度`；解除绑定是英文 `admin cleared <type> binding for user <name>`），`username` 是**被操作的用户**，操作者在 `other.admin_info={admin_id:int,admin_username:string}`。这些版本没有 `type=7`。

### 渠道

所有下表的相对路径以 `/api/channel` 为前缀。最低角色 Admin，表中列出 Casbin 权限及同名 PAT scope。缺省 Admin 有 `channel:read`, `channel:operate`, `channel:write`，敏感操作需要 `channel:sensitive_write` 授权或 Root。查看渠道密钥须 Root 和 `channel:secret_view`（PAT）。涉及插件绑定时另检查 `task_plugin.bind` 权限。

| 方法 / 路径 | `channel:` 后缀 | 请求 → 响应 |
| --- | --- | --- |
| `GET /` | `read` | 标准分页，过滤 `type:int,group:string,status:string,tag_mode:bool` 及排序下述；`data={items:Channel[],total:int,page:int,page_size:int,type_counts:object}`。`tag_mode=true` 时按非空标签分页，`total` 统计标签，`items` 为展开后的渠道。 |
| `GET /search` | `read` | 上述过滤及排序，另有 `keyword:string,model:string`，`p` 默认 1、`page_size` 默认 20；`data={items:Channel[],total:int,type_counts:object}`。关键词匹配 ID、名称、Base URL 或精确 key；`model` 匹配模型串。`tag_mode` 按命中标签展开渠道。两列表均无独立 `tag` 参数。`type_counts` 的键为渠道类型 ID 字符串，值为数量。 |
| `GET /:id` | `read` | `data:Channel`，`key` 为空。 |
| `POST /` | `sensitive_write` | `{mode:string,multi_key_mode?:string,batch_add_set_key_prefix_2_name?:bool,channel:Channel}`。常用 `channel={name,type,key,base_url,models,group}`；`mode=single` 单条，`batch` 按换行拆为多渠道，`multi_to_single` 合成单一多密钥渠道。Vertex 服务账号批量模式使用 JSON 数组字符串。`multi_key_mode` 为 `random` 或 `polling`。`data={ids:int[],results:[{input_index:int,channel_id:int}],id?:int}`，恰好一条时返回 `id`。 |
| `PUT /` | `write` | 顶层渠道字段（包含 `id`），另有 `multi_key_mode?:string,key_mode?:string`，多密钥 `key_mode=append` 时追加，否则覆盖提供的 key。提交修改用的配置，读取响应里的 `status` 不可回传；敏感字段变更还要 `channel:sensitive_write` 权限。`data` 为更新对象，清空 `key`，完整状态可重新 GET。 |
| `POST /:id/status` / `POST /status/batch` | `operate` | 分别 `{status:int}` → `data:bool` 是否有变化，`{ids:int[],status:int}` → `data:int` 变化条数；只接受 `1` 或 `2`。 |
| `DELETE /:id` / `DELETE /disabled` / `POST /batch` | `sensitive_write` | 单删无 `data`；删除手动及自动禁用渠道返回数量；批删请求 `{ids:int[]}`，返回删除数量。 |
| `POST /copy/:id` | `sensitive_write` | `suffix:string` 默认 `_copy`，`reset_balance:bool` 默认 true；`data={id:int}`。 |
| `GET /test/:id` | `operate` | `model?:string,endpoint_type?:string,stream?:bool`；顶层 `success,message,time:number`（秒），失败可能有 `error_code:string`。 |
| `GET /test` | `operate` | 入队测试，`data={task_id:string,status:string}`，已存在待执行或运行任务时 HTTP 409，`data` 另有 `type:string`。 |
| `GET /update_balance/:id` | `operate` | 成功顶层 `balance:number,balance_detail:BalanceDetail?` 或 `raw_response:string`。多密钥及提供方是否支持视渠道而定。 |
| `GET /update_balance` / `GET /update_balance/task/:task_id` | `operate` | 批量入队 `data={started:bool,task_id:string,status:string}`；进度 `data={task_id:string,status:string,state:JSON,error:string}`。 |
| `GET /fetch_models/:id` / `POST /fetch_models` | `operate` / `sensitive_write` | 读取保存渠道上游模型，或提交 `{channel_id?:int,base_url?:string,type:int,key:string,task_plugin_key?:string,advanced_custom?:string,header_override?:string,proxy?:string}` 获取表单配置对应上游模型；`data:string[]`。 |
| `GET /models` / `GET /models_enabled` / `GET /default_base_urls` | `read` | 内置模型对象数组 `{id:string,object:string,created:int,owned_by:string,supported_endpoint_types:string[]}`；网关已启用模型 `string[]`；内置默认地址映射（类型 ID 字符串 → URL 字符串）。 |
| `POST /:id/key` | Root `secret_view` | `X-Security-Proof` 对应 `channel.key.read`，context 为 `{channel_id:int}`；`data={key:string}`，插件凭证会脱敏。 |
| `POST /tag/disabled` / `POST /tag/enabled` | `operate` | `{tag:string}`，按标签批量切换，无 `data`。 |
| `PUT /tag` | `write` | `{tag:string,new_tag?:string,priority?:int,weight?:int,model_mapping?:string,models?:string,groups?:string,param_override?:string,header_override?:string}`；无 `data`。批量设置分组可通过共同标签的 `groups`。 |
| `POST /batch/tag` / `GET /tag/models` | `write` / `read` | `{ids:int[],tag?:string}` → `data:int` 请求 ID 数；`?tag=<名称>` → `data:string`（标签下最长的渠道模型串）。 |

排序 `sort_by=id|name|priority|balance|response_time|test_time`、`sort_order=asc|desc`（默认 desc）；无合法 `sort_by` 时 `id_sort=true` 按 ID 倒序，否则优先级降序再按 ID 降序。过滤 `status=enabled|1` 只看启用，`disabled|0` 看所有非启用，其他为全部。实际对象枚举是 `0` 未知、`1` 启用、`2` 手动禁用、`3` 自动禁用。

`Channel` 的序列化字段：

- `int`：`id,type,status,created_time,test_time,response_time,balance_updated_time,used_quota`；可空 `int`：`weight,priority,auto_ban`（`auto_ban` 是整数开关）。`balance:number` 是 USD。
- `string`：`key,name,other,models,group,other_info,settings`；可空 `string`：`openai_organization,test_model,base_url,model_mapping,status_code_mapping,tag,setting,param_override,header_override,remark`。`models`、`group` 用逗号分隔，`model_mapping` 是模型名到模型名的 JSON 对象字符串。`setting`,`settings`,`param_override`,`header_override`,`status_code_mapping`,`other_info` 各自是字符串编码的配置。`other` 为渠道类型相关参数。禁用说明来自 `other_info` 解码后的 `status_reason:string,status_time:int`。
- `channel_info={is_multi_key:bool,multi_key_size:int,multi_key_status_list:object,multi_key_disabled_reason?:object,multi_key_disabled_time?:object,multi_key_polling_index:int,multi_key_mode:string}`，三份映射按 key 下标（JSON 字符串键），值分别是状态整数、理由字符串、Unix 秒，普通列表/详情会清理后两项。
- `balance_detail?` 含 `amount:number|null,currency:string,unlimited:bool,windows:array,error?:string,keys?:object`。`windows` 元素 `name:object,used:number,limit:number,unit?:string,resetAt?:int`，`keys` 的值同为 `BalanceDetail`。

多密钥管理 `POST /api/channel/multi_key/manage` 需 Admin 和 `channel:operate`。请求 `{channel_id:int,action:string,key_index?:int,page?:int,page_size?:int,status?:int}`。`get_key_status` 支持分页和状态过滤，返回 `{keys:[{index:int,status:int,disabled_time?:int,reason?:string,key_preview:string}],total:int,page:int,page_size:int,total_pages:int,enabled_count:int,manual_disabled_count:int,auto_disabled_count:int}`。`disable_key,enable_key,delete_key` 需要 `key_index`，另支持 `enable_all_keys,disable_all_keys,delete_disabled_keys`，后者仅删除自动禁用的密钥。写操作使用成功消息及可空 `data`。

渠道类型 ID（`constant/channel.go` 的显示名，未出现的 ID 无映射）：

```text
0 Unknown · 1 OpenAI · 2 Midjourney · 3 Azure · 4 Ollama · 5 MidjourneyPlus · 6 OpenAIMax · 7 OhMyGPT · 8 Custom · 9 AILS · 10 AIProxy · 11 PaLM · 12 API2GPT · 13 AIGC2D · 14 Anthropic · 15 Baidu
16 Zhipu · 17 Ali · 18 Xunfei · 19 360 · 20 OpenRouter · 21 AIProxyLibrary · 22 FastGPT · 23 Tencent · 24 Gemini · 25 Moonshot · 26 ZhipuV4 · 27 Perplexity · 31 LingYiWanWu
33 AWS · 34 Cohere · 35 MiniMax · 36 SunoAPI · 37 Dify · 38 Jina · 39 Cloudflare · 40 SiliconFlow · 41 VertexAI · 42 Mistral · 43 DeepSeek · 44 MokaAI · 45 VolcEngine · 46 BaiduV2 · 47 Xinference · 48 xAI
49 Coze · 50 Kling · 51 Jimeng · 52 Vidu · 53 Submodel · 54 Doubao · 55 Sora · 56 Replicate · 57 ChatGPT Subscription (Codex) · 58 Advanced Custom · 59 Sub2API · 60 New API · 61 Task Plugin · 62 vLLM · 63 SGLang
```

### 模型调用令牌

前缀 `/api/token`，用户权限，数据以当前用户为界。此处令牌用于模型调用。

| 方法 / 路径 | PAT scope | 请求 → 响应 |
| --- | --- | --- |
| `GET /` / `GET /search` | `api_key:read` | 标准分页。搜索另收 `keyword:string,token:string`；`items:Token[]`。 |
| `GET /:id` | `api_key:read` | `data:Token`。列表、搜索、详情和更新结果的 `key` 已掩码。 |
| `GET /auto-groups` | `api_key:read` | `data={groups:string[],max_count:int}`。 |
| `POST /` | `api_key:write` | 发送下列配置字段。服务端生成 key，成功无 `data`。 |
| `PUT /` | `api_key:write` | 发送 `id` 和当前完整配置；`?status_only=true` 时只传 `{id:int,status:int}` 切换状态，任意非空查询值进入此分支。返回掩码 `Token`。到期或额度耗尽时须先修正配置才能启用。 |
| `DELETE /:id` / `POST /batch` | `api_key:write` | 单删无 `data`；批删 `{ids:int[]}` 返回删除数。 |
| `POST /:id/key` / `POST /batch/keys` | `api_key:reveal` | 单条 `data={key:string}`；批量 `{ids:int[]}`（最多 100）返回 `data={keys:object}`，键为 ID 字符串，值为完整存储 key。 |

配置字段：`name:string,expired_time:int,remain_quota:int,unlimited_quota:bool,model_limits_enabled:bool,model_limits:string,allow_ips:string|null,group:string,cross_group_retry:bool,auto_groups?:string[],allow_user_quota_query?:bool`。永不到期 `expired_time=-1`，模型串以逗号分隔，IP 限制用换行。自动组选项只在 `group="auto"` 时生效，修改时省略 `auto_groups` 可保留原设置，传空数组可清除。新建时省略 `allow_user_quota_query` 默认 true，更新省略时保留原值。返回对象另有 `id,user_id,status,created_time,accessed_time,used_quota:int`、`key:string`、`DeletedAt:string|null`，`auto_groups` 可为 null。状态 `1` 启用、`2` 禁用、`3` 过期、`4` 耗尽。

### 管理用户

前缀 `/api/user`，Admin。写操作目标受角色限制。按下表需二次验证时，用 §2 的验证流程取得绑定对应 scope/context 的 `X-Security-Proof`。

| 方法 / 路径 | PAT scope | 请求 → 响应 |
| --- | --- | --- |
| `GET /` / `GET /search` | `user:read` | 标准分页，`sort_by=id\|username\|quota\|group\|created_at\|last_login_at`，`sort_order=asc\|desc`，默认 ID 倒序。搜索另收 `keyword:string,group:string,role:int,status:int`；`items:AdminUser[]`。 |
| `GET /:id` | `user:read` | `data:AdminUser`，补充实际的 `admin_permissions`。 |
| `POST /` | `user:write` | `{username:string,password:string,display_name?:string,role:int,admin_permissions?:object}`。用户名和密码必填，空显示名用用户名。只能创建较低角色。创建 Admin 需 `admin.user.create`，context `{role:int}`；成功无 `data`。 |
| `PUT /` | `user:write` | `{id:int,username:string,display_name:string,group:string,remark:string,password?:string,admin_permissions?:object}`。改密码或权限矩阵需 `admin.user.update`，context `{user_id:int}`；成功无 `data`。 |
| `POST /manage` | `user:write` | `{id:int,action:string}`，`disable,enable,promote,demote` 需 `admin.user.manage`，context `{user_id:int,action:string}`；返回 `AdminUser` 形状，仅 `role,status` 有实际值。提升管理员须 Root。软删 `delete` 需 `admin.user.delete` 和 `{user_id:int}`，无 `data`。调额度用 `{id,action:"add_quota",mode:"add"\|"subtract"\|"override",value:int}`，无 `data`。 |
| `DELETE /:id` | `user:write` | 硬删，须严格高于目标角色，并带 `admin.user.delete` 证明，context `{user_id:int}`，无 `data`。 |

`AdminUser` 的 `int` 字段为 `id,role,status,quota,used_quota,request_count,aff_count,aff_quota,aff_history_quota,inviter_id,created_at,last_login_at`。字符串字段为 `username,password,original_password,display_name,email,github_id,discord_id,oidc_id,wechat_id,telegram_id,group,aff_code,linux_do_id,setting,stripe_customer,remark?`，读取接口的密码字段无可用密码。另有 `DeletedAt:string|null` 与 `admin_permissions?:object`（资源 → 操作 → bool）。角色 `0` Guest、`1` 普通、`10` Admin、`100` Root。

### 兑换码管理

前缀 `/api/redemption`，Admin。PAT 读用 `redemption:read`，写用 `redemption:write`。

| 方法 / 路径 | 查询、请求与 `data` |
| --- | --- |
| `GET /` / `GET /search` | 标准分页。搜索另收 `keyword:string`（ID 或名称前缀）、`status=1\|2\|3\|expired`；`items:Redemption[]`。 |
| `GET /:id` | `data:Redemption`。 |
| `POST /` | `{name:string,count:int,quota:int,expired_time:int}`，名称 1–20 字符，数量 1–100，额度须正数。确认支付合规后才可生成。返回 `data:string[]` 兑换码；若中途失败，错误的 `data` 可能包含已生成的码。 |
| `PUT /` | `{id:int,name:string,quota:int,expired_time:int}`；`?status_only=true` 时提交 `{id:int,status:int}`，任意非空查询值进入此分支。返回 `Redemption`。 |
| `DELETE /:id` / `DELETE /invalid` / `POST /batch` | 单删无 `data`；清理已用、已禁用、已到期的启用码，返回删除数；批删 `{ids:int[]}`（1–1000）返回删除数。 |

`Redemption` 的 `int` 字段为 `id,user_id,status,quota,created_time,redeemed_time,count,used_user_id,expired_time`，`string` 字段为 `key,name`，另有 `DeletedAt:string|null`。其中 `count` 只用于创建输入，`expired_time=0` 永久。状态 `1` 启用、`2` 禁用、`3` 已用；过期由时间推导。

### 系统选项、分组与定价

- Root `GET /api/option/`（`option:read`）返回 `data:[{key:string,value:string}]`，服务端过滤通常用于密钥的配置键。Root `PUT /api/option/`（`option:write`）提交 `{key:string,value:<标量>}`，普通更新成功无 `data`。对象或数组先编码成 JSON **字符串**，每次更新一项。合规确认使用独立的会话接口 `POST /api/option/payment_compliance`。
- Admin `GET /api/group/`（`group:read`）返回 `data:string[]`，即 `GroupRatio` 键。修改计费分组及用户可用组用 Root 选项。面向用户的可用组见 `GET /api/user/self/groups`。
- Admin `GET /api/prefill_group/`（`group:read`）可用 `?type=<类别>`，返回预填组数组。Admin `POST /api/prefill_group/`、`PUT /api/prefill_group/`（`group:write`）提交 `{name:string,type:string,items:JSON,description?:string}`，更新另需 `id:int`。返回预填组，另有 `id,created_time,updated_time:int`。`items` 通常为字符串数组，可存原生 JSON，`type` 常见 `model,tag,endpoint`。Admin `DELETE /api/prefill_group/:id`（`group:write`）返回 `data:null`。

| 选项键 | `value` 内容类型 |
| --- | --- |
| `GroupRatio,ModelRatio,CompletionRatio,ModelPrice,CacheRatio,CreateCacheRatio,ImageRatio,AudioRatio,AudioCompletionRatio` | JSON 字符串，组名或模型名 → number。 |
| `GroupGroupRatio` / `UserUsableGroups` / `AutoGroups` | JSON 字符串，用户组 → 目标组 → number / 组名 → 说明字符串 / 组名字符串数组。 |
| `RegisterEnabled,PasswordLoginEnabled,PasswordRegisterEnabled,EmailVerificationEnabled,TurnstileCheckEnabled,DataExportEnabled,LogConsumeEnabled,AutomaticDisableChannelEnabled,AutomaticEnableChannelEnabled,DefaultUseAutoGroup,DemoSiteEnabled,SelfUseModeEnabled` | bool，读取时为 `"true"` / `"false"`。 |
| `checkin_setting.enabled` / `checkin_setting.min_quota,checkin_setting.max_quota` | bool / int。 |
| `QuotaPerUnit,USDExchangeRate,general_setting.custom_currency_exchange_rate` | number。 |
| `general_setting.quota_display_type,general_setting.custom_currency_symbol,SystemName` | string。显示类型见 §1。 |
| `log_setting.user_export_enabled` / `log_setting.max_range_days,MaxTokenAutoGroups` | bool / int。 |

`GET /api/pricing` 可公开或要求登录，取决于 `HeaderNavModules` 的 `pricing` 设置，关闭模块时仅 Root 携带 Bearer 可访问。需认证时发送 Bearer，有效 PAT 可用任意 scope。响应顶层 `success:bool,data:Pricing[],vendors:Vendor[],group_ratio:object,usable_group:object,supported_endpoint:object,auto_groups:string[],model_order:object,pricing_version:string`。成功形状无 `message`。映射依次为组名 → number、组名 → string、端点类型 → `{path:string,method:string}`，模型排序为 `{recommended:string[],requests:string[],tokens:string[]}`。供应商 `{id:int,name:string,description?:string,icon?:string}`。

`Pricing` 字段：

- `string`：`model_name,owner_by`；可省 `description,icon,tags,billing_mode,billing_expr,pricing_version`。
- `int`：`quota_type`（0 比率，1 按次定价）、`vendor_id?`。 `number`：`model_ratio,model_price,completion_ratio`；可省 `cache_ratio,create_cache_ratio,image_ratio,audio_ratio,audio_completion_ratio`。
- `enable_groups,supported_endpoint_types:string[]`，`ordinary_pricing?:bool`；可选 `billing_usage_schema`（用量名 → 字段描述）和 `billing_usage_examples`（`{label:string,facts:object}[]`）。字段描述有可选 `type,unit:string`，`enum:string[]`，`unitLabel,description:object`（语言 → 字符串），`enumLabels:object`（枚举值 → 本地化映射）。
- `billing_plugin_variants?` 为数组，元素有 `plugin_key,plugin_name,billing_expr,billing_mode:string`、`icon?:string`、`billing_usage_schema:object`、`billing_usage_examples?:array`，同上结构。

## 4. macOS 本地 E2E

使用 Go 1.26.10 工具链（见 `go.mod`）。缺省 `SQL_DSN` 使用工作目录下 `one-api.db`（SQLite），无 Redis 也能启动。`SQLITE_PATH` 可指定独立文件。服务会读取工作目录的 `.env`，`PORT` 优先于 `--port`，默认 3000。`SESSION_SECRET` 可省，此时每次进程启动生成新值。为跨重启复用凭证，显式提供固定随机值，`CRYPTO_SECRET` 默认沿用它。HTTP 本地开发使用默认关闭的 `SESSION_COOKIE_SECURE`。

```bash
cd /Users/dahetao/Desktop/newapi/new-api
(cd web && bun install --frozen-lockfile && bun run build)
SQLITE_PATH=/tmp/new-api-e2e.db SESSION_SECRET='<固定随机值>' go run . --port 3000
```

`main.go` 编译时嵌入 `web/dist` 与 `web/dist/index.html`。仅测 HTTP API 时，在临时源码副本中建立 `web/dist/index.html`（例如写入 `<!doctype html><title>New-API E2E</title>`），从该副本执行 `go run . --port 3000`；这会提供 API 与占位页面。需要控制台 UI 时构建真实前端。

首次空库先 `GET /api/setup`，`data={status:bool,root_init:bool,database_type:string}`。若 `status=false`，`POST /api/setup` 提交 `{username:string,password:string,confirmPassword:string,SelfUseModeEnabled:bool,DemoSiteEnabled:bool}`。例如用自定的 `root` 用户名和 8–128 字符密码，两个模式设 false。初始化创建启用的 Root；`model/main.go` 的旧 `root/123456` 辅助函数在此版本启动路径中没有调用。有历史 Root 的数据库可由启动检查补写初始化记录。随后请求 `GET /api/status` 验证，Android 模拟器使用 `http://10.0.2.2:3000` 访问宿主。
