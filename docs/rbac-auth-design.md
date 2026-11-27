# 鉴权与基于角色的权限控制（RBAC）设计方案

> 状态：设计方案（待确认实施）
>
> 对应路线图：[`docs/roadmap.md`](roadmap.md) 阶段 1「鉴权与权限」
>
> 认证基线：账号密码登录 + 单 Token（Opaque Session Token）+ Redis
>
> 权限模型：RBAC0 + 业务服务枚举自治 + 启动自动上报

---

## 1. 背景、目标与仓库现状约束

当前 Waves 网关与全线业务接口均处于无鉴权开放状态（`waves-gateway` 无安全拦截，前端无登录页与路由守卫）。为满足阶段 1 生产化基线，本方案设计并落地一套覆盖**账号密码登录、网关统一认证、服务间内部调用鉴权、业务接口细粒度 RBAC 权限控制及前端守卫**的完整方案。

结合当前代码库核实，鉴权设计必须满足以下 6 项现实约束：

1. **入口与运行时异构**：[`waves-gateway`](../waves-gateway/pom.xml)（`:8080`）基于 **Spring Cloud Gateway（WebFlux）**，通过 [`application.yml`](../waves-gateway/src/main/resources/application.yml) 与 [`application-docker.yml`](../waves-gateway/src/main/resources/application-docker.yml) 维护 33 条路由；其余 9 个可运行后端服务均为 **Spring MVC（Servlet）**。网关与业务服务的拦截器不能混用同一套 Servlet API。
2. **服务间 OpenFeign 直连与无用户后台调用**：`clients/*-client` 下的 4 个 `@FeignClient`（`goods` / `inventory` / `logistics` / `settlement`）直接指向下游服务端口，不经过网关；同时存在 `waves-order-sync` 定时拉单与 16 个 `@KafkaListener` 消费回调等**无前端用户的后台链路**。
3. **`waves-task` 异步回呼网关且无 Kafka 依赖**：[`RestSaveInvoker.kt`](../waves-task/src/main/kotlin/cc/miaooo/waves/task/sheet/RestSaveInvoker.kt) 与 [`GenericRestExporter.kt`](../waves-task/src/main/kotlin/cc/miaooo/waves/task/sheet/GenericRestExporter.kt) 在异步线程池中经 `http://waves-gateway:8080` 调用各域 save / list / validate-batch 接口（大文件导入可能耗时较长）。此外，`waves-goods` 与 `waves-task` 均不依赖 `waves-eventing`（Kafka），公共上报通道不能强依赖 Kafka。
4. **前端直连与原生下载现状**：[`waves-frontend/`](../waves-frontend/package.json) 已使用 TanStack Router 的 `_authed/` 路由组（[`_authed.tsx`](../waves-frontend/src/routes/_authed.tsx)），但 [`task.ts`](../waves-frontend/src/lib/api/task.ts) 中存在 12 处绕过 [`client.ts`](../waves-frontend/src/lib/api/client.ts) 的直接 `fetch()`，且任务中心（[`tasks/index.tsx`](../waves-frontend/src/routes/_authed/tasks/index.tsx)）与导入弹窗（[`import-dialog.tsx`](../waves-frontend/src/features/tasks/import-dialog.tsx)）共有 5 处 `<a href="/api/task/...">` 浏览器原生直链下载（原生 `<a>` 无法附带 `Authorization` Header）。
5. **双 Profile 与编码规范约束**：持久化遵循 `Repository<T, ID>` 端口，支持 `in-memory` 与 `db`（PostgreSQL 16 + JPA + Flyway，`ddl-auto=validate`）切换；全局异常与 `ResponseDto<T>` 封装由 `waves-common` 统一提供；[`BusinessException.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt) 中 `8xxx` 错误码段尚未使用，适合分配给认证与权限域。
6. **基础设施与 CI 校验约束**：新增 Maven 模块必须在 [`.github/scripts/affected-modules.py`](../.github/scripts/affected-modules.py) 的 `MODULES` / `ORDER` 与 [`waves-bom/pom.xml`](../waves-bom/pom.xml) 同步注册（否则 CI 启动自检直接失败）；新增持久化服务数据库必须同步 [`db/init/01-create-databases.sql`](../db/init/01-create-databases.sql)、[`db/init/02-create-users.sql`](../db/init/02-create-users.sql) 与 [`SmokeConfig.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/SmokeConfig.kt) 的 `EXPECTED_DATABASES`。

---

## 2. 核心架构选型：单 Token + Redis vs 双 Token

### 2.1 方案对比

| 维度 | 双 Token（短效 JWT Access + 长效 Refresh） | 单 Token（Opaque Session Token）+ Redis（本方案） |
|---|---|---|
| **核心设计动机** | 为高并发 C 端或跨组织 OIDC 免查中心存储而设计；因 JWT 签发后不可撤销，只能将 Access Token 压短至 15–30 分钟并用 Refresh Token 续签 | 面向内部后台系统，利用内网 Redis 换取完全可控的有状态会话管理 |
| **踢人下线 / 禁用即时性** | 存在 15–30 分钟空窗期（除非下游也引入 Redis 黑名单，退化回有状态） | **毫秒级生效**：删除 Redis 会话键，下一请求立即返回 401 |
| **角色/权限变更生效速度** | 需等 Access Token 过期或强制重新登录 | **实时生效且不掉线**：主动失效 `user-authz` 缓存，下次请求即按新权限校验 |
| **前端复杂度** | 需维护内存态 Token、401 并发拦截锁、single-flight 刷新重放队列 | **极简**：网关侧节流滑动续期，前端只需处理登录、登出与 401 跳转 |
| **原生下载直链兼容** | 浏览器 `<a>` / `window.open` 无法携带 `Authorization: Bearer`，必须改造成 Blob 下载 | **天然兼容**：浏览器端主通道采用 `HttpOnly` Cookie，现有 5 处文件下载直链无需重写为 Blob 即带鉴权；同时兼容 `Bearer` 供 CLI / `waves-test` 使用 |
| **Token 体积与敏感信息** | JWT 随角色权限增多膨胀，且 Payload Base64 明文可见 | 256-bit 高熵随机串（43 字符），Redis 仅存 `SHA-256(token)`，零业务信息泄露与膨胀 |
| **中间件成本** | 仅需 DB 存 Refresh Token | 仅 **网关与 `waves-auth`** 连接 Redis（约 0.2–0.5ms 内网读取），**下游 9 个业务服务无需连 Redis** |
| **适用场景** | 无中心会话存储的超大规模公开平台 / 第三方 OAuth2 | **企业内部 ERP / 运营后台（Waves 当前形态最优解）** |

### 2.2 为什么选择「单 Token + Redis」及服务归属

1. **解决无状态 JWT 的结构性短板**：业界采用双 Token 本质上是“为了不查库”而做的妥协。Waves 作为内部运营 ERP，在允许引入 Redis 的前提下，由网关执行单次 `MGET` 校验即可同时获得**毫秒级踢人、改密全端下线、改权实时生效、登录设备管控**能力，而无需在客户端编写复杂的并发刷新重试队列。
2. **双通道凭证与防 CSRF**：
   - **浏览器通道**：登录成功后由 `waves-auth` 种下 `WAVES_SESSION=<opaqueToken>`（`HttpOnly; SameSite=Lax; Path=/api`；HTTPS 部署时开启 `Secure`），前端无需将敏感凭据写入 `localStorage`（规避 XSS 窃取），并无缝保留任务导入/导出文件直链下载体验。
   - **API / 测试通道**：`POST /api/auth/login` 响应体同时返回 `{ token, expiresIn, user }`，网关优先识别 `Authorization: Bearer <token>`，其次读取 `WAVES_SESSION` Cookie，方便 `waves-test`、Postman 及外部集成脚本调用。
   - **CSRF 防护**：当请求经 Cookie 鉴权且为写方法（`POST` / `PUT` / `PATCH` / `DELETE`，`/api/auth/login` 与 `/api/auth/logout` 除外）时，网关校验请求头 `X-Requested-With: WavesUI`（浏览器跨域简单表单无法伪造自定义头），配合 `SameSite=Lax` 彻底消除 CSRF 风险。
3. **独立服务 `waves-auth`（端口 `8092`）**：
   - 不混入 `waves-gateway`：保持网关纯响应式 WebFlux 架构，避免阻塞 JDBC/JPA 与业务表污染路由入口。
   - 不占用 `waves-base`（`:8084`）：[`docs/roadmap.md`](roadmap.md) 阶段 3 已明确将 `waves-base` 预留给基础数据字典服务。独立设立 `waves-auth`（`:8092`）与独立数据库 `waves_auth`，职责边界清晰，未来也可平滑演进为统一 OIDC / SSO 认证中心。

---

## 3. 总体拓扑与四类流量鉴权链路

```mermaid
flowchart LR
    FE["前端 SPA / 外部测试客户端"] -->|"1. 外部请求 (Cookie 或 Bearer)"| GW["waves-gateway :8080 (WebFlux 认证 Filter)"]
    GW -->|"登录 / 注销 / 个人 / IAM"| AUTH["waves-auth :8092 (认证与 RBAC 中心)"]
    GW <-->|"MGET 会话与权限缓存"| REDIS["waves-redis :6379"]
    GW -->|"剥离伪造头 + 注入签名头 X-Waves-Auth-Context"| SVC["下游业务服务 :8081-8091 (waves-common 鉴权)"]
    SVC -->|"2. Feign 同步直连 (透传签名或内部凭证)"| SVC2["目标业务服务"]
    TK["waves-task 异步线程"] -->|"3. 经网关回呼 (X-Waves-Internal-Token + actAs)"| GW
    BG["Kafka 消费 / order-sync 定时"] -->|"4. 无用户后台调用 (X-Waves-Internal-Token)"| SVC2
```

### 3.1 四类流量的分层鉴权职责

| 流量类型 | 发起方与路径 | 网关 / 发起方动作 | 下游业务服务动作（`waves-common`） |
|---|---|---|---|
| **1. 外部用户经网关** | 浏览器 / `TestClient` → `waves-gateway` → 业务服务 | 1) 剥离客户端传入的 `X-Waves-Auth-Context` / `X-Waves-Internal-Token` / `X-User-*`；<br/>2) 白名单直接放行；<br/>3) 校验 Token 查 Redis 会话与权限快照（节流滑动续期）；<br/>4) 签发短效（60s TTL）`X-Waves-Auth-Context` 头透传下游 | `AuthContextFilter` 校验 `X-Waves-Auth-Context` HMAC-SHA256 签名与过期时间 → 填充 `AuthContextHolder` → `PermissionInterceptor` 校验控制器权限注解 → 请求结束清理 ThreadLocal |
| **2. OpenFeign 同步直连** | 业务服务（`order`/`purchase`/`transfer`/`inventory`）→ `clients/*` → 下游 | `waves-common` 注册 `FeignRequestInterceptor`：若当前线程存在 `AuthPrincipal`，原样透传网关签发的 `X-Waves-Auth-Context`（整条同步调用链共享可配置的 60s TTL `waves.auth.context-ttl-seconds`） | 下游验签通过后恢复同一 `AuthPrincipal`（含其角色/权限，下游接口的 `@RequirePermission` 同样生效，如需要透传业务操作人审计） |
| **3. `waves-task` 异步回呼** | `RestSaveInvoker` / `GenericRestExporter` → `waves-gateway` → 业务服务 | 1) **入口先验权**：`TaskController`/`TemplateController` 创建导入/导出或查数据源时，先校验发起用户是否拥有目标模板声明的权限；<br/>2) **异步执行**：工作线程附带 `X-Waves-Internal-Token`（`type=INTERNAL_SERVICE`, `service=waves-task`, `actAs=userCode`, 60s TTL）过网关（彻底避免长任务超时 401） | 网关验签 `X-Waves-Internal-Token` 合法后放行并透传内部服务上下文；下游识别 `INTERNAL_SERVICE` 放行并可通过 `actAs` 保留发起人审计标识 |
| **4. 无用户后台调用** | `waves-order-sync` 定时拉单、Kafka `@KafkaListener` 回调 Feign | `FeignRequestInterceptor` 检测到当前线程无 `AuthPrincipal`，自动签发 `X-Waves-Internal-Token`（`type=INTERNAL_SERVICE`, `service=${spring.application.name}`） | 下游验签通过后以 `INTERNAL_SERVICE` 身份放行 |

### 3.2 安全红线与白名单

1. **强制剥离伪造头**：`waves-gateway` 在全局过滤器最前优先级（`Ordered.HIGHEST_PRECEDENCE` 附近）无条件清除外部请求带来的 `X-Waves-Auth-Context`、`X-Waves-Internal-Token`、`X-User-Code` 等所有内部头，防止客户端伪造请求头绕过网关。
2. **共享密钥签名与防重放**：`X-Waves-Auth-Context` 与 `X-Waves-Internal-Token` 均采用 `Base64Url(JSON Payload) + "." + Base64Url(HMAC-SHA256)` 格式，使用 `WAVES_AUTH_INTERNAL_SECRET` 签名、常量时间比对（`MessageDigest.isEqual`），并强制校验 `exp`（默认 60 秒窗口）防重放。
3. **纵深防御**：下游各服务即使被绕过网关直接访问（如直接请求 `:8081`），若未携带有效网关/内部签名上下文，同样在 `AuthContextFilter` 拦截返回 **HTTP 401**（不因网关已验签而裸奔）。
4. **白名单路径**：
   - 认证公开端点：`POST /api/auth/login`、`POST /api/auth/logout`；
   - 运维监控探针：`/actuator/health`、`/actuator/health/**`、`/actuator/info`、`/actuator/prometheus`（确保 `docker-compose` 健康检查与 `prometheus` 抓取不被鉴权阻断）。
   - 内部同步/回源端点：`/api/auth/internal/**` 与 `/api/iam/internal/**` **网关禁止外部直接访问**（外部请求经网关命中时直接拒绝 403/404，仅允许服务间带有效 `X-Waves-Internal-Token` 直连 `waves-auth:8092`）。

---

## 4. RBAC0 数据模型与持久化设计（`waves-auth`）

遵循本仓库的 `Repository<T, ID>` 端口规范与 `in-memory` / `db` 双 Profile 约定：实体继承 `BaseEntity`（提供 `id`、`createdAt`、`updatedAt`），关键聚合根引入 `@Version` 乐观锁（冲突由 `waves-common` 统一映射为错误码 `9001`），`db` profile 由 Flyway 脚本 `db/migration/waves-auth/V1__init_schema.sql` 独占建表并开启 `ddl-auto=validate`。

### 4.1 实体与表结构设计

> 注：SQL 列名使用 `perm_group` 避开 PostgreSQL 保留字 `group`。

1. **`sys_user`（用户表）**

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键 |
| `user_code` | `VARCHAR(64)` | NOT NULL, UK | 对外业务编码（如 `U-ADMIN`、`U-000001`） |
| `username` | `VARCHAR(64)` | NOT NULL, UK | 登录账号名（全小写或区分大小写统一 trim） |
| `display_name` | `VARCHAR(128)` | NOT NULL | 显示姓名 |
| `password_hash` | `VARCHAR(255)` | NOT NULL | BCrypt 密码哈希（strength 10） |
| `status` | `VARCHAR(32)` | NOT NULL | `ACTIVE` / `DISABLED`（防爆破临时锁定纯由 Redis 承载，不持久化为 DB 状态） |
| `last_login_at` | `TIMESTAMP` | NULL | 最近登录时间 |
| `version` | `BIGINT` | NOT NULL, DEFAULT 0 | `@Version` 乐观锁 |
| `created_at` / `updated_at` | `TIMESTAMP` | NOT NULL | 审计时间戳 |

2. **`sys_role`（角色表）**

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键 |
| `role_code` | `VARCHAR(64)` | NOT NULL, UK | 角色编码（如 `ADMIN`、`OPERATOR`、`VIEWER`） |
| `role_name` | `VARCHAR(128)` | NOT NULL | 角色中文名称 |
| `description` | `VARCHAR(512)` | NULL | 角色说明 |
| `built_in` | `BOOLEAN` | NOT NULL, DEFAULT FALSE | 是否内置角色（`true` 禁止删除或修改 `role_code`） |
| `status` | `VARCHAR(32)` | NOT NULL | `ACTIVE` / `DISABLED` |
| `version` | `BIGINT` | NOT NULL, DEFAULT 0 | `@Version` 乐观锁 |
| `created_at` / `updated_at` | `TIMESTAMP` | NOT NULL | 审计时间戳 |

3. **`sys_permission`（权限点字典表，由各业务服务自动上报维护）**

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键 |
| `perm_code` | `VARCHAR(128)` | NOT NULL, UK | 三段式权限编码（如 `purchase:order:confirm`） |
| `display_name` | `VARCHAR(128)` | NOT NULL | 权限中文展示名（来自枚举 `displayName`） |
| `domain` | `VARCHAR(64)` | NOT NULL | 一级业务域（如 `purchase`） |
| `perm_group` | `VARCHAR(64)` | NOT NULL | 二级分组（如 `采购单`） |
| `source_service` | `VARCHAR(64)` | NOT NULL | 上报来源服务名（如 `waves-purchase`） |
| `status` | `VARCHAR(32)` | NOT NULL | `ACTIVE` / `DEPRECATED`（预留，绝不自动物理删除） |
| `last_reported_at` | `TIMESTAMP` | NOT NULL | 最近一次服务上报时间 |
| `version` | `BIGINT` | NOT NULL, DEFAULT 0 | `@Version` 乐观锁 |
| `created_at` / `updated_at` | `TIMESTAMP` | NOT NULL | 审计时间戳 |

4. **`sys_user_role`（用户-角色关联表）** & **`sys_role_permission`（角色-权限关联表）**
   - `sys_user_role`：`id`、`user_id`（FK → `sys_user.id`）、`role_id`（FK → `sys_role.id`）、`created_at`，唯一索引 `(user_id, role_id)`。
   - `sys_role_permission`：`id`、`role_id`（FK → `sys_role.id`）、`permission_id`（FK → `sys_permission.id`）、`created_at`，唯一索引 `(role_id, permission_id)`。

### 4.2 初始 Flyway DDL 草案（`db/migration/waves-auth/V1__init_schema.sql`）

```sql
CREATE TABLE sys_user (
    id            BIGSERIAL    PRIMARY KEY,
    user_code     VARCHAR(64)  NOT NULL,
    username      VARCHAR(64)  NOT NULL,
    display_name  VARCHAR(128) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status        VARCHAR(32)  NOT NULL,
    last_login_at TIMESTAMP,
    version       BIGINT       NOT NULL DEFAULT 0,
    created_at    TIMESTAMP    NOT NULL,
    updated_at    TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_sys_user_code     ON sys_user (user_code);
CREATE UNIQUE INDEX uk_sys_user_username ON sys_user (username);

CREATE TABLE sys_role (
    id          BIGSERIAL    PRIMARY KEY,
    role_code   VARCHAR(64)  NOT NULL,
    role_name   VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    built_in    BOOLEAN      NOT NULL DEFAULT FALSE,
    status      VARCHAR(32)  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0,
    created_at  TIMESTAMP    NOT NULL,
    updated_at  TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_sys_role_code ON sys_role (role_code);

CREATE TABLE sys_permission (
    id               BIGSERIAL    PRIMARY KEY,
    perm_code        VARCHAR(128) NOT NULL,
    display_name     VARCHAR(128) NOT NULL,
    domain           VARCHAR(64)  NOT NULL,
    perm_group       VARCHAR(64)  NOT NULL,
    source_service   VARCHAR(64)  NOT NULL,
    status           VARCHAR(32)  NOT NULL,
    last_reported_at TIMESTAMP    NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMP    NOT NULL,
    updated_at       TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_sys_perm_code   ON sys_permission (perm_code);
CREATE INDEX        idx_sys_perm_domain ON sys_permission (domain);

CREATE TABLE sys_user_role (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT    NOT NULL REFERENCES sys_user (id) ON DELETE CASCADE,
    role_id    BIGINT    NOT NULL REFERENCES sys_role (id) ON DELETE CASCADE,
    created_at TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_sys_user_role ON sys_user_role (user_id, role_id);

CREATE TABLE sys_role_permission (
    id            BIGSERIAL PRIMARY KEY,
    role_id       BIGINT    NOT NULL REFERENCES sys_role (id) ON DELETE CASCADE,
    permission_id BIGINT    NOT NULL REFERENCES sys_permission (id) ON DELETE CASCADE,
    created_at    TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_sys_role_perm ON sys_role_permission (role_id, permission_id);
```

### 4.3 内置角色与引导账号策略

| 角色编码 | 角色名 | 权限策略 | 约束 |
|---|---|---|---|
| `ADMIN` | 系统管理员 | 鉴权层直接识别通配符 `*`，天然具备全量已有及未来新增权限 | 不可删除、不可禁用；不可修改 `ADMIN` 自身关联权限 |
| `OPERATOR` | 业务操作员 | 首次自动上报新权限时，默认自动授予所有非 `iam:*` 的业务权限；后续支持管理员在后台按单个权限微调（需记录或仅对**首次写入库的新权限**自动挂接，避免管理员手工取消后又被重启上报覆盖） | `built_in=true`，不可删除，可调权限 |
| `VIEWER` | 只读审计员 | 首次自动上报新权限时，默认自动授予所有非 `iam:*` 且以 `:read` 结尾的只读权限，后续支持管理员微调 | `built_in=true`，不可删除，可调权限 |

- **引导种子账号**（`AuthBootstrapInitializer` 在服务启动且表为空时幂等初始化，保证 `in-memory` 与 `db` 均开箱可用）：
  - `admin`（`userCode=U-ADMIN`，绑定 `ADMIN`）
  - `operator`（`userCode=U-OPERATOR`，绑定 `OPERATOR`）
  - `viewer`（`userCode=U-VIEWER`，绑定 `VIEWER`，可选用于演示只读视角与 E2E）
  - **口令外置原则**：默认开发口令通过配置属性 `waves.auth.bootstrap.admin-password`（env：`WAVES_AUTH_BOOTSTRAP_ADMIN_PASSWORD`）等注入，非 dev 生产环境开启强制校验禁止默认弱口令（详见 `docs/roadmap.md` 阶段 1「密钥与敏感配置外置」）。

---

## 5. Redis 会话与授权缓存设计（踢下线与权限实时生效闭环）

本方案将 **「会话认证（Session）」** 与 **「角色权限快照（Authz）」** 拆分为两个独立的 Redis Key，做到：**踢下线只删会话、改权限只清授权缓存（不踢用户掉线）**。

### 5.1 Redis Key 规范

| Key 模板 | 数据结构 | TTL 策略 | 存储内容 |
|---|---|---|---|
| `waves:auth:session:{tokenHash}` | String (JSON) | 滑动 8h（`maxExpireAt` 绝对上限 7d） | `{ sessionId, userCode, username, displayName, loginAt, lastActiveAt, maxExpireAt, ip, userAgent }` |
| `waves:auth:user-sessions:{userCode}` | Hash | 7d（每次登录刷新） | `field = sessionId`，`value = tokenHash`（用于查看在线设备、单端踢人、全端踢人） |
| `waves:auth:user-authz:{userCode}` | String (JSON) | 30m 缓存 | `{ userCode, status, roles: ["OPERATOR"], permissions: ["goods:sku:read", ...] }`（`ADMIN` 存 `["*"]`） |
| `waves:auth:login-fail:{username}` | String (计数) | 15m | 连续密码错误次数（达到阈值 5 次触发 15 分钟防爆破临时拒绝登录，仅拦截新登录请求，不修改 DB 状态且不踢本人已在线会话） |

> 说明：`tokenHash = hex(SHA-256(rawToken))`。即使 Redis 数据意外泄露，攻击者也无法反推原始 Token 进行冒用。

### 5.2 网关热路径与节流滑动续期

1. 客户端携带 `rawToken`（Bearer 或 Cookie）到达 `waves-gateway`。
2. 网关计算 `tokenHash = sha256(rawToken)`，先读 `GET waves:auth:session:{tokenHash}`（或先读 session 拿到 `userCode` 后再读 `user-authz:{userCode}`；也可将少量 `userCode` 绑定或两次内网 Pipelined 读取，总延迟 < 1ms）。
3. **会话有效性校验**：若 `session` 不存在，或当前时间 `>= maxExpireAt` → 清理残余键并直接返回 **HTTP 401**。
4. **权限快照加载**：读取 `waves:auth:user-authz:{userCode}`；若缓存未命中（已过期或刚被管理员改权限失效），网关经内网调用 `waves-auth` 内部接口 `GET /api/auth/internal/user-authz/{userCode}` 回源拉取并写入 Redis（TTL 30m）；若 `status != ACTIVE`（账号被管理员禁用）→ 直接返回 **HTTP 401**。
5. **节流滑动续期**：为避免每次静态/轮询请求都写 Redis，仅当 `now - lastActiveAt > 30 分钟`（且未超 `maxExpireAt`）时，网关异步更新 `session` 的 `lastActiveAt` 并将 TTL 续期至 `min(8h, maxExpireAt - now)`。
6. **下游头注入**：网关用 `WAVES_AUTH_INTERNAL_SECRET` 签名生成 `X-Waves-Auth-Context`（含 `userCode`, `username`, `displayName`, `roles`, `permissions`, `sessionId`, `exp=now+60s`）转发下游业务服务。

### 5.3 四类生命周期操作的 Redis 状态流转

| 操作场景 | 触发位置 | 执行的 Redis / DB 动作 | 用户侧表现 |
|---|---|---|---|
| **1. 主动登出** | `POST /api/auth/logout` | `DEL session:{tokenHash}` + `HDEL user-sessions:{userCode} {sessionId}` + 清理 `Set-Cookie` | 当前设备立即退出，跳转 `/login` |
| **2. 单端踢下线** | `DELETE /api/iam/users/{userCode}/sessions/{sessionId}` | `HGET user-sessions:{userCode} {sessionId}` 取 `tokenHash` → `DEL session:{tokenHash}` + `HDEL user-sessions:{userCode} {sessionId}` | 被踢设备**下一毫秒**请求即返回 401，其他设备不受影响 |
| **3. 全端踢下线 / 禁用账号 / 重置密码 / 自己改密** | `DELETE .../sessions` / `.../status` / `.../reset-password` / `PUT /api/auth/password` | `HVALS user-sessions:{userCode}` 批量 `DEL` 所有 `session:{tokenHash}` + `DEL user-sessions:{userCode}` + `DEL user-authz:{userCode}` | 该用户**所有在线设备立即失效（401）**，必须用新凭证重新登录 |
| **4. 修改用户角色 / 修改角色权限** | `PUT /api/iam/users/{userCode}/roles` / `PUT /api/iam/roles/{roleCode}/permissions` | 数据库事务提交后，收集受影响的 `userCode` 集合，批量 `DEL waves:auth:user-authz:{userCode}` | **在线用户不掉线**，下一次请求经过网关时自动回源加载最新权限并实时生效 |

### 5.4 双 Profile 兼容（无 Redis 本地极速开发模式）

为不破坏仓库既有「无需外部中间件也能 `in-memory` 单启调试」的体验，会话读写抽象双实现端口：

- **`waves-auth`**：定义 `SessionStore` 端口，默认 `db`/`redis` Profile 启用 `RedisSessionStore`；当关闭 Redis（`waves.auth.session.store=in-memory`）时回退 `InMemorySessionStore`（`ConcurrentHashMap`）。
- **`waves-gateway`**：定义 `SessionResolver` 端口：
  - `waves.gateway.auth.mode=redis`（Compose / 生产默认）：使用 `ReactiveStringRedisTemplate` 直连 Redis，零跨服务跳数。
  - `waves.gateway.auth.mode=http`（本地纯 `in-memory` 联调可选）：使用响应式 `WebClient` 调用 `waves-auth` 内部校验接口 `POST /api/auth/internal/introspect`，本地无需启动 Redis 容器也能跑通全套登录/踢人/RBAC。

---

## 6. 声明式权限注解与自动上报机制（方案 1 + 方案 2 融合）

采用**「各服务本地 4 字段强类型枚举 + 元注解 `@PermissionBinding` + `waves-common` 启动自动扫描与内部 HTTP 异步上报」**：既享有枚举编译期防错和 IDE 查找便利，又让权限增删**只改动业务服务自身**，完全不修改 `waves-common` 或 `waves-auth`，从而避免触发全仓 Maven CI 回归。

### 6.1 `waves-common` 公共契约（仅新增一次，不随业务权限变化）

位于 `waves-common/src/main/kotlin/cc/miaooo/waves/common/security/`：

```kotlin
/** 全仓统一的声明式权限抽象契约，由各业务服务的 4 字段权限枚举实现 */
interface BasePermission {
    val code: String        // 唯一编码，如 "purchase:order:confirm"
    val displayName: String // 前端展示中文名，如 "确认采购单"
    val domain: String      // 一级业务域，如 "purchase"
    val group: String       // 二级分组，如 "采购单"

    fun toMetadata(): PermissionMetadata = PermissionMetadata(code, displayName, domain, group)
}

data class PermissionMetadata(
    val code: String,
    val displayName: String,
    val domain: String,
    val group: String,
)

enum class LogicalMode { ANY, AND }

/** 元注解：标注在各业务服务自己的 @RequirePermission 注解上 */
@Target(AnnotationTarget.ANNOTATION_CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class PermissionBinding

/** 标记无需登录即可访问的 Controller / 方法（需同步配白名单，慎用） */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class PublicEndpoint

/** 标记仅需已登录即可访问的 Controller / 方法（如 /api/auth/me、/api/auth/password） */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class AuthenticatedOnly

/** 角色兜底注解（可选） */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class RequireRole(vararg val value: String, val logical: LogicalMode = LogicalMode.ANY)

/** 可选 Bean 接口：若服务存在纯前端菜单等未绑定在 Controller 的权限，可通过此接口补充声明 */
fun interface BasePermissionProvider {
    fun permissions(): List<BasePermission>
}
```

### 6.2 业务服务侧声明与 Controller 标注示例

每个业务服务只需维护一个 `*Permission.kt` 文件（如 `waves-purchase` 中的 `PurchasePermission.kt`），**完全零耦合 `waves-auth`**：

```kotlin
enum class PurchasePermission(
    override val code: String,
    override val displayName: String,
    override val domain: String = "purchase",
    override val group: String,
) : BasePermission {
    ORDER_READ("purchase:order:read", "查看采购单", group = "采购单"),
    ORDER_WRITE("purchase:order:write", "编辑采购单", group = "采购单"),
    ORDER_CONFIRM("purchase:order:confirm", "确认采购单", group = "采购单"),
    SUPPLIER_READ("purchase:supplier:read", "查看供应商", group = "供应商"),
    SUPPLIER_WRITE("purchase:supplier:write", "管理供应商", group = "供应商"),
}

@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@PermissionBinding
annotation class RequirePermission(
    vararg val value: PurchasePermission,
    val logical: LogicalMode = LogicalMode.ANY,
)
```

Controller 方法上直接引入枚举名即可（多个枚举值默认满足其一即可访问，也可支持 `logical = LogicalMode.AND` 扩展参数）：

```kotlin
@RequirePermission(PurchasePermission.ORDER_CONFIRM)
@PutMapping("/code/{code}/confirm")
fun confirm(@PathVariable code: String): ResponseDto<PurchaseOrderResponse>
```

### 6.3 运行时拦截与默认保护策略（`waves-common` 自动配置）

在 `waves-common` 中新增 `WavesServletSecurityAutoConfiguration`（注册于 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`，`@ConditionalOnWebApplication(SERVLET)` 守卫，确保不污染 `waves-gateway` 与纯 client 库）：

1. **`AuthContextFilter`（`OncePerRequestFilter`）**：
   - 若命中健康检查/排除路径，放行；
   - 否则校验 `X-Waves-Internal-Token` 或 `X-Waves-Auth-Context` 的 HMAC-SHA256 签名与有效期，将解析后的 `AuthPrincipal` 写入 `AuthContextHolder`（`finally` 必清理）；
   - 当 `waves.auth.enforce=true` 且请求未携带合法凭证（又非白名单）时，直接返回 HTTP `401` + `ResponseDto(401, "未登录或会话已失效")`。
2. **`PermissionInterceptor`（`HandlerInterceptor`，零反射运行时开销）**：
   - 对每个 `HandlerMethod` 在首次命中时扫描其方法及所在类上的 `@PermissionBinding` 注解与 `@RequireRole` / `@AuthenticatedOnly` / `@PublicEndpoint`，反射读取实现 `BasePermission` 的枚举 `code` 列表，**缓存在 `ConcurrentHashMap`** 中；
   - 若身份为 `INTERNAL_SERVICE` 或角色包含 `ADMIN`（权限含 `*`），直接放行已声明权点的接口；
   - 若用户 `permissions` 满足所需 `code`，放行；否则返回 **HTTP `403`** + `ResponseDto(403, "无权执行此操作: 需要权限 [...]")`（覆盖写 HTTP 状态码 `403`，与 `ResponseDto.code=403` 对齐）。
3. **默认保护策略（Fail-Closed）**：
   - 所有 `/api/**` 接口默认要求已认证（`authenticated`）；
   - 通过配置项 `waves.auth.require-annotation-by-default` 控制未标注任何 `@PermissionBinding` / `@RequireRole` / `@AuthenticatedOnly` / `@PublicEndpoint` 的接口行为：
     - 阶段 B 全部 10 个业务服务（含 `waves-auth`）已完成声明式标注并在 Docker Compose / `waves-auth` 默认开启 **`true`（deny-by-default，未显式标注权限的业务接口一律返回 403，包括 ADMIN）**，杜绝新接口漏加权限的隐患。

### 6.4 启动自动扫描与上报机制（`PermissionReporter`）

1. **为什么走内部 HTTP 而不是 Kafka**：如 §1 所述，`waves-goods` 与 `waves-task` 不依赖 `waves-eventing`（Kafka），且本地单服务开发经常不启动 Kafka。因此选择 `RestClient` 调用 `POST ${waves.auth.auth-service-url:http://localhost:8092}/api/iam/internal/permissions/sync`（带 `X-Waves-Internal-Token`）。
2. **双源全量枚举扫描 + 启动本地自检**：
   - `PermissionReporter` 监听 `ApplicationReadyEvent`，同时结合：**（a）** 扫描 `RequestMappingHandlerMapping` 上所有标有 `@PermissionBinding` 的注解提取枚举类全部 `enumConstants`；**（b）** 扫描服务根包（`AutoConfigurationPackages` + `waves.auth.permission-report.scan-packages`）下的全部 `BasePermission` 实现枚举类；**（c）** 合并所有 `BasePermissionProvider` bean 的输出。
   - **本地冲突阻断**：上报前先在本地检查：若同服务内出现相同 `code` 但 `displayName` / `domain` / `group` 不一致，**直接抛异常阻断启动**，在研发阶段暴露定义错误。
3. **非阻塞异步重试**：
   - 在守护后台线程中异步发送上报请求，不阻塞服务主端口就绪；
   - 若启动时 `waves-auth` 尚未健康就绪（例如并行启动或本地先起业务后起 auth），执行指数退避重试（`2s → 4s → 8s → 16s → 30s`，最多持续重试直至成功或达到上限后转为低频保活）。
   - 单测通过 `waves.auth.permission-report.enabled=false` 自动禁用。
4. **`waves-auth` 侧合并与幂等规则**：
   - 接收 `{ serviceName, permissions: [...] }`，按 `perm_code` 幂等 **Upsert**：
     - **新增**：写入 `sys_permission`；若属于非 `iam:*` 新权限，按规则为尚未手工定制过的内置 `OPERATOR`（全部业务权限）与 `VIEWER`（`*:read` 权限）补充默认绑定；
     - **更新**：若已存在且 `source_service` 一致（或原为空），更新 `display_name`、`domain`、`perm_group`、`last_reported_at`；
     - **跨服务冲突拦截**：若某 `perm_code` 已由另一 `source_service` 注册，拒绝覆盖并记录 ERROR 日志；
     - **不物理删除**：绝不因为某次上报列表缺少旧权限而删除 `sys_permission` 及已绑定的角色关系（避免单服务调试或滚动发布误伤已有角色配置）。

### 6.5 全仓 9 服务权限域规划与 `waves-task` 模板映射

三段式编码规范：`{domain}:{resource}:{action}`（action 统一收敛为 `read` / `write` / 关键状态动作如 `confirm` / `cancel` / `handover` / `dispatch` / `import` / `export`）。

| 服务 | `domain` | 二级 `group` 示例 | 代表权限编码示例 |
|---|---|---|---|
| `waves-goods` | `goods` | 商品、SPU、SKU、类目、属性 | `goods:item:read`、`goods:item:write`、`goods:sku:read`、`goods:sku:write`、`goods:category:write`、`goods:attr:write` |
| `waves-inventory` | `inventory` | 库存、仓库、入库单、出库单 | `inventory:stock:read`、`inventory:stock:adjust`、`inventory:warehouse:write`、`inventory:inbound:read`、`inventory:inbound:confirm`、`inventory:outbound:confirm` |
| `waves-purchase` | `purchase` | 供应商、采购单、收货单、采购退货 | `purchase:supplier:write`、`purchase:order:read`、`purchase:order:write`、`purchase:order:confirm`、`purchase:receive:confirm`、`purchase:return:write` |
| `waves-order` | `order` | 销售订单、履约单、包裹 | `order:sales:read`、`order:sales:confirm`、`order:fulfillment:write`、`order:package:handover` |
| `waves-order-sync` | `order` | 平台同步 | `order:sync:read`、`order:sync:trigger` |
| `waves-logistics` | `logistics` | 物流渠道、运费模板、运单、多包裹 | `logistics:channel:write`、`logistics:freight:write`、`logistics:shipment:read`、`logistics:shipment:write` |
| `waves-transfer` | `transfer` | 调拨计划、调拨单、调拨履约、箱单 | `transfer:plan:read`、`transfer:plan:write`、`transfer:order:read`、`transfer:order:confirm`、`transfer:fulfillment:dispatch` |
| `waves-settlement` | `settlement` | 结算明细、结算单、付款记录 | `settlement:item:read`、`settlement:order:write`、`settlement:order:confirm`、`settlement:payment:write` |
| `waves-task` | `task` | 任务中心、通用导入导出 | `task:job:read`、`task:job:cancel`、`task:import:create`、`task:export:create` |
| `waves-auth` | `iam` | 用户管理、角色权限、会话管控 | `iam:user:read`、`iam:user:write`、`iam:session:kick`、`iam:role:read`、`iam:role:write` |

> **`waves-task` 模板级权限防越权**：除了 `task:import:create` / `task:export:create` 基础权限外，扩展 `ImportBinding` / `ExportBinding`（或 `@SheetModel`）可选属性 `requiredPermission`（例如 `importer.goods.sku` 导入绑定 `goods:sku:write`，导出绑定 `goods:sku:read`）。用户在 `TemplateController` / `TaskController` 发起导入、导出、下载模板或检索数据源时，先校验发起人是否同时拥有对应业务权限，彻底堵死“借异步导入接口越权写入”漏洞。

---

## 7. API 契约与错误码规范

所有对外 REST 接口统一返回 `ResponseDto<T>`（分页接口返回 `ResponseDto<PageResponse<T>>`），由 `waves-common` 统一处理异常。

### 7.1 认证接口（`/api/auth/**`，网关路由至 `waves-auth:8092`）

| 方法与路径 | 鉴权要求 | 请求体 / 参数 | 响应 `data` 与说明 |
|---|---|---|---|
| `POST /api/auth/login` | 公开 | `{ username, password }` | 校验密码成功后写入 Redis 会话，种 `HttpOnly` Cookie `WAVES_SESSION`，并返回 `{ token, expiresIn, user: { userCode, username, displayName, roles, permissions } }` |
| `POST /api/auth/logout` | 公开（有则销） | — | 删除当前会话 Redis 键并下发过期 `Set-Cookie` |
| `GET /api/auth/me` | 已登录 | — | 返回当前最新 `{ userCode, username, displayName, roles, permissions }`（前端刷新恢复态调用） |
| `PUT /api/auth/password` | 已登录 | `{ oldPassword, newPassword }` | 校验旧密码并更新 BCrypt 哈希，成功后**全端踢下线**要求重新登录 |

### 7.2 IAM 管理接口（`/api/iam/**`，网关路由至 `waves-auth:8092`）

| 方法与路径 | 所需权限 | 说明 |
|---|---|---|
| `GET /api/iam/users` | `iam:user:read` | 分页查询用户（支持 `keyword`、`status` 筛选），返回含已绑角色编码列表 |
| `POST /api/iam/users` | `iam:user:write` | 创建用户（`username`、`displayName`、`password`、`roleCodes`） |
| `PUT /api/iam/users/{userCode}` | `iam:user:write` | 编辑用户显示名等基础资料 |
| `PUT /api/iam/users/{userCode}/status` | `iam:user:write` | 启用 / 禁用用户（禁用时同步全端踢下线；禁止禁用当前操作人自己） |
| `DELETE /api/iam/users/{userCode}/login-lock` | `iam:user:write` | 提前解除连续输错密码触发的 Redis 防爆破登录锁定 |
| `PUT /api/iam/users/{userCode}/reset-password` | `iam:user:write` | 管理员重置密码（同步全端踢下线） |
| `PUT /api/iam/users/{userCode}/roles` | `iam:user:write` | 覆盖用户角色集合（事务提交后清 `user-authz` 缓存，权限实时生效） |
| `GET /api/iam/users/{userCode}/sessions` | `iam:session:kick` | 查看目标用户当前在线会话列表（`sessionId`、`loginAt`、`lastActiveAt`、`ip`、`userAgent`、`current`） |
| `DELETE /api/iam/users/{userCode}/sessions/{sessionId}` | `iam:session:kick` | 踢掉指定单台设备会话 |
| `DELETE /api/iam/users/{userCode}/sessions` | `iam:session:kick` | 踢掉目标用户全部在线会话 |
| `GET /api/iam/roles` | `iam:role:read` | 角色列表（含每角色已绑权限数 / 权限编码列表） |
| `POST /api/iam/roles` | `iam:role:write` | 新建自定义角色 |
| `PUT /api/iam/roles/{roleCode}` | `iam:role:write` | 更新角色名称/描述/状态 |
| `DELETE /api/iam/roles/{roleCode}` | `iam:role:write` | 删除自定义角色（内置角色与仍绑定用户的角色禁止删除） |
| `PUT /api/iam/roles/{roleCode}/permissions` | `iam:role:write` | 保存角色关联权限编码集合（事务后批量失效该角色下所有用户的 `user-authz` 缓存） |
| `GET /api/iam/permissions` | `iam:role:read` | **返回全仓已上报的权限树**：按 `domain` → `group` 分组返回 `{ code, displayName, domain, group, sourceService, status }` |

### 7.3 内部调用接口（仅服务间内网直连，不对外开放）

| 方法与路径 | 校验 | 用途 |
|---|---|---|
| `POST /api/iam/internal/permissions/sync` | `X-Waves-Internal-Token` | 接收各业务服务启动上报的 `{ serviceName, permissions }` 并执行幂等 Upsert |
| `GET /api/auth/internal/user-authz/{userCode}` | `X-Waves-Internal-Token` | 网关 `user-authz` 缓存 miss 时回源查询最新角色与权限并回填 Redis |
| `POST /api/auth/internal/introspect` | `X-Waves-Internal-Token` | 仅在无 Redis 本地极简模式（`waves.gateway.auth.mode=http`）供网关校验会话 |

### 7.4 HTTP 状态码与 `BusinessException` `8xxx` 错误码

- **认证与鉴权失败响应**（同时设置真实 HTTP 状态码与标准 JSON 体，满足网关/前后端/测试框架统一解包）：
  - **HTTP `401`** + `ResponseDto(401, "未登录或会话已失效", null)`
  - **HTTP `403`** + `ResponseDto(403, "无权访问该资源", null)`
- **`BusinessException.kt` 新增 `8xxx` 域错误码**（HTTP `200` + 业务错误码，与现有 `1xxx`–`7xxx` 一致）：
  - `8001 AUTH_INVALID_CREDENTIALS`：用户名或密码错误（统一模糊文案防账号枚举）
  - `8002 AUTH_ACCOUNT_DISABLED`：账号已被禁用
  - `8003 AUTH_ACCOUNT_LOCKED`：连续密码错误次数过多，账号已临时锁定
  - `8004 AUTH_OLD_PASSWORD_INCORRECT`：原密码不正确
  - `8005 IAM_USER_NOT_FOUND`：用户不存在
  - `8006 IAM_USERNAME_DUPLICATE`：用户名已存在
  - `8007 IAM_USER_CODE_DUPLICATE`：用户编码已存在
  - `8008 IAM_ROLE_NOT_FOUND`：角色不存在
  - `8009 IAM_ROLE_CODE_DUPLICATE`：角色编码已存在
  - `8010 IAM_BUILT_IN_ROLE_IMMUTABLE`：内置角色不可删除或禁用
  - `8011 IAM_ROLE_IN_USE`：角色仍被用户使用，不可删除
  - `8012 IAM_CANNOT_DISABLE_SELF`：不允许禁用或踢掉当前登录账号自己
  - `8013 IAM_PERMISSION_NOT_FOUND`：权限编码不存在
  - `8014 IAM_ADMIN_PERMISSIONS_IMMUTABLE`：超级管理员默认拥有全部权限，无需手工调整
  - `8015 IAM_PERMISSION_CONFLICT`：权限编码归属服务冲突

---

## 8. 前端设计（`waves-frontend/`）

前端依托现有 React 19 + TanStack Router/Query + Zod `.strict()` + shadcn/ui + sonner 体系，改动主要集中在认证层、请求客户端收口、路由守卫与 IAM 管理页面：

1. **会话状态与初始化（`src/lib/auth/`）**：
   - 使用轻量模块级状态 / Zustand store 维护 `{ initialized, user, loading }`，其中 `user` 由 `GET /api/auth/me` 返回的 Zod `.strict()` Schema 解析，包含 `userCode`, `username`, `displayName`, `roles`, `permissions`；
   - **刷新保持**：应用启动（或进入 `_authed` 路由 `beforeLoad`）时执行单飞 `initAuth()` 调用 `GET /api/auth/me`；浏览器自动携带 `WAVES_SESSION` Cookie，无需在前端存任何敏感 Token，彻底规避 XSS 窃取 Token 风险；
   - 提供 `hasPermission(code)`、`hasAnyPermission(codes)`、`hasRole(code)`（当 `permissions` 含 `"*"` 时始终返回 `true`）。

2. **HTTP 客户端与 `task.ts` 统一收口**：
   - 改造 [`src/lib/api/client.ts`](../waves-frontend/src/lib/api/client.ts)：
     - 显式配置 `credentials: "same-origin"`；
     - 非 `GET/HEAD/OPTIONS` 写请求自动附带 `X-Requested-With: WavesUI`；
     - 统一拦截 **HTTP `401`**：清空本地 `user` 状态，若当前不在 `/login` 则用防抖跳转 `/login?redirect=<currentPath>`（避免页面并行发 5 个请求导致连续跳 5 次）；
     - 统一拦截 **HTTP `403`**：通过 `sonner` 弹出无权操作提示并抛出 `ApiError(403, ...)`，**不清空登录态**。
   - **收口 [`src/lib/api/task.ts`](../waves-frontend/src/lib/api/task.ts)**：将其中 12 处直接调用原生 `fetch()` 的接口改为调用 `client.ts` 暴露的 `apiFetchRaw` / `request` 底层工具，获得统一的 `X-Requested-With` 与 `401`/`403` 拦截；`FormData` 上传时自动省略 `Content-Type` 让浏览器生成 boundary。
   - **5 处 `<a href="/api/task/...">` 直链下载**：因浏览器在同一源 `/api/task/...` 下会自动携带 `HttpOnly` Cookie，现有下载链接**天然鉴权通过**，无需重写为内存 Blob。

3. **路由守卫与公开页面**：
   - 新增 `src/routes/login.tsx`（在 `_authed/` 之外）：提供干净的 B2 风格账号密码登录页（表单校验、密码显隐切换、错误提示、登录后回跳 `redirect` 参数或首页 `/goods`）；已登录访问 `/login` 自动重定向至首页。
   - 新增 `src/routes/403.tsx`：无权访问提示页（提供返回首页与切换账号入口）。
   - 改造 [`src/routes/_authed.tsx`](../waves-frontend/src/routes/_authed.tsx)：在 `beforeLoad` 中等待 `initAuth()`，未登录则 `throw redirect({ to: "/login", search: { redirect: location.href } })`。
   - 对敏感子路由（如 `/system/users`、`/system/roles` 或具体业务写页面）通过 `beforeLoad` 校验权限，无权跳转 `/403`。

4. **导航过滤、用户面板与操作级控制**：
   - 改造 [`src/components/layout/sidebar.tsx`](../waves-frontend/src/components/layout/sidebar.tsx)：
     - 为 `NavChild` 增加可选 `permission?: string`；渲染侧边栏、`collapsed` 图标栏以及 `⌘K` 菜单检索时统一过滤掉当前用户无权限的菜单项（分组下无子项时隐藏整组）；
     - 侧边栏底部新增当前用户卡片：展示 `displayName`、`username`、主角色标签，并提供「修改密码」弹窗与「退出登录」按钮。
   - 新增 `src/components/auth/permission-gate.tsx`：提供 `<PermissionGate permission="..." fallback={null}>` 组件与 `usePermission()` Hook，用于隐藏或禁用无权限用户的「新建 / 编辑 / 确认 / 取消 / 踢下线」按钮（最终安全边界仍由后端 403 兜底）。

5. **IAM 管理前端页面（阶段 C 落地）**：
   - 在侧边栏「系统工具」下新增 `/system/users`（用户管理：新建/编辑、启停用、重置密码、分配角色、查看在线会话 & 单端/全端踢下线）与 `/system/roles`（角色权限：角色管理 + **调 `GET /api/iam/permissions` 按 `domain` → `group` 动态渲染可折叠权限勾选树**，零硬编码权限名称）。

---

## 9. 基础设施、容器化、CI 与测试影响清单

| 类别 | 涉及文件 | 变更内容 |
|---|---|---|
| **BOM 与依赖** | [`waves-bom/pom.xml`](../waves-bom/pom.xml) | 新增 `waves-auth` 模块条目；确认 `spring-boot-starter-data-redis`、`spring-boot-starter-data-redis-reactive`、`spring-security-crypto`（仅需密码编码器，不强制全服务引入沉重的 `spring-security` FilterChain）版本由 Boot BOM 统一管理 |
| **CI 差异测试** | [`.github/scripts/affected-modules.py`](../.github/scripts/affected-modules.py) | 在 `MODULES` 和 `ORDER` 中注册 `"waves-auth": "waves-auth"`，保证模块清单与磁盘目录自检通过 |
| **PostgreSQL 初始化** | [`db/init/01-create-databases.sql`](../db/init/01-create-databases.sql)<br/>[`db/init/02-create-users.sql`](../db/init/02-create-users.sql) | 新增 `waves_auth` database 及受限账号 `waves_auth_app`（含 `SCHEMA public` 授权） |
| **Gateway 路由** | [`waves-gateway/src/main/resources/application.yml`](../waves-gateway/src/main/resources/application.yml)<br/>[`waves-gateway/src/main/resources/application-docker.yml`](../waves-gateway/src/main/resources/application-docker.yml) | 新增 `auth-service`（`Path=/api/auth/**`）与 `iam-service`（`Path=/api/iam/**`）路由指向 `:8092` / `http://waves-auth:8092`（注意 Spring Boot 3.x 对 List 覆盖是 REPLACE，两个 YAML 均需同步增补）；注入认证开关、Redis 连接及 `WAVES_AUTH_INTERNAL_SECRET` |
| **容器编排** | [`docker-compose.yml`](../docker-compose.yml)<br/>[`docker-compose.e2e.yml`](../docker-compose.e2e.yml)<br/>[`prometheus/prometheus.yml`](../prometheus/prometheus.yml) | 新增 `waves-redis`（`redis:7-alpine`, `:6379`, `mem_limit: 128m`, `redis-cli ping` healthcheck）与 `waves-auth`（`:8092`, `mem_limit: 512m`, 依赖 `waves-postgres` 与 `waves-redis`）；为 `waves-gateway` 与各业务服务注入 `WAVES_AUTH_URL` / `WAVES_AUTH_INTERNAL_SECRET`；`prometheus.yml` 增加 `waves-auth` job |
| **自动化 E2E 与 Smoke** | [`waves-test/.../SmokeConfig.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/SmokeConfig.kt)<br/>[`waves-test/.../ServiceUrls.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt)<br/>[`waves-test/.../TestClient.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/TestClient.kt) | `EXPECTED_DATABASES` 增加 `"waves_auth"`；`ServiceUrls` 增加 `AUTH`；`TestClient` 扩展 `withBearerToken` 及自动登录测试管理员能力（现有 9 组业务集成测试建议统一通过网关凭证运行）；新增 `AuthRbacE2ETest` |
| **既有单测兼容性** | 各服务 `src/test/` | 通过 `waves.auth.enabled=false`（或测试辅助 `TestAuthContext` 注入 Mock 用户）保证现有 Controller / MockMvc 单测在升级 `waves-common` 后零侵入、零回归失败；各服务新增独立鉴权切片测试验证注解生效 |

> 注：本地已有持久化 Postgres 数据卷的用户在引入 `waves_auth` 新库时，需按 [`docs/runbook.md`](runbook.md) 提示执行一次 `docker compose down -v` 重建初始化卷，或手工执行建库/建用户 SQL。

---

## 10. 分阶段实施计划与验收标准

为保持每个 PR 可独立评审、构建和验证，拆分为三个渐进阶段：

### 阶段 A：认证底座 + Redis 会话/踢人 + 前端登录闭环（✅ 已完成）
- **交付范围**：
  1. [x] 新建 `waves-auth`（`:8092`）：User / Role / Permission 实体、双 Profile Repository、`V1__init_schema.sql`、BCrypt、`RedisSessionStore` & `InMemorySessionStore`、种子角色与引导账号、`login`/`logout`/`me`/`password`/会话查询与踢下线/内部 `introspect` & `user-authz` 接口；
  2. [x] `waves-common`：HMAC 签名编解码器、`AuthContextFilter`、`AuthContextHolder`、`8xxx` 错误码与 `X-Waves-Internal-Token`；
  3. [x] `waves-gateway`：WebFlux 全局认证 Filter（剥离伪造头、Cookie/Bearer 解析、Redis `MGET` + 节流滑动续期、写请求 CSRF 头校验、`/api/auth/**` & `/api/iam/**` 路由）；
  4. [x] 基础设施起步：`waves-redis` 与 `waves-auth` 接入 `waves-bom`、`affected-modules.py`、`db/init/`、`docker-compose.yml`；
  5. [x] 前端：`initAuth()`、[`client.ts`](../waves-frontend/src/lib/api/client.ts) 与 [`task.ts`](../waves-frontend/src/lib/api/task.ts) 收口、`/login` 页、[`_authed.tsx`](../waves-frontend/src/routes/_authed.tsx) 守卫、侧边栏当前用户与登出/改密入口。
- **验收标准**：
  - 未登录访问受保护 `/api/**` 返回 HTTP `401`；
  - 账号密码登录成功，页面刷新后会话保持；
  - 踢下线 / 修改密码后原会话毫秒级返回 `401`；
  - `waves-task` 模板与导入结果 `<a download>` 直链在登录后正常下载，未登录返回 `401`；
  - 放行 `/actuator/health` 与 `/actuator/prometheus`。

### 阶段 B：声明式权限枚举 + 自动上报 + 全服务 RBAC + 内部调用闭环（✅ 已完成）
- **交付范围**：
  1. [x] `waves-common`：`BasePermission`、`@PermissionBinding`、`@PublicEndpoint`、`@AuthenticatedOnly`、`@RequireRole`、`PermissionInterceptor`（反射缓存）、`PermissionReporter`（启动枚举扫描 + 冲突自检 + 异步退避 HTTP 上报）、`WavesFeignAuthInterceptor`（透传用户上下文 / 签发内部凭证）；
  2. [x] `waves-auth`：`POST /api/iam/internal/permissions/sync` 幂等 Upsert + 默认内置角色授权逻辑 + `GET /api/iam/permissions` 分组树接口 + 角色权限接口失效缓存联动；
  3. [x] `waves-task`：`ImportBinding`/`ExportBinding` 绑定业务权限校验、`RestSaveInvoker` & `GenericRestExporter` 附带 `X-Waves-Internal-Token` + `actAs` 过网关、`cancelledBy` 自动填充当前用户；
  4. [x] 其余业务服务（`goods` / `inventory` / `purchase` / `order` / `order-sync` / `logistics` / `transfer` / `settlement`）：各自编写 `*Permission.kt`（实现 `BasePermission`）与本地 `@RequirePermission` 并完成 Controller 全量标注，开启 `require-annotation-by-default=true`；
  5. [x] 前端：[`sidebar.tsx`](../waves-frontend/src/components/layout/sidebar.tsx) 菜单按权限过滤、`<PermissionGate>` 按钮级守卫、`/403` 无权页；
  6. [x] 测试：`waves-test` 适配认证与全部 9 组现有 E2E 回归，并新增 `AuthRbacE2ETest`。
- **验收标准**：
  - 全部服务启动后，`GET /api/iam/permissions` 返回各服务上报的完整权限树与中文名称，不依赖任何服务启动顺序；
  - `VIEWER` 调写接口返回 HTTP `403`，`OPERATOR` 调 `/api/iam/**` 返回 HTTP `403`，`ADMIN` 全量放行；
  - 修改角色权限后无需重登，下一次请求实时生效；
  - 跨服务 Feign 调用、Kafka 事件驱动链路、`waves-order-sync` 定时拉单与 `waves-task` 导入/导出全部跑通无 401/403 误杀。

### 阶段 C：IAM 管理后台 UI + 全仓 CI/容器/文档收口（✅ 已完成）
- **交付范围**：
  1. [x] 前端新增 `/system/users` 与 `/system/roles` 管理页面（用户增改停用、解锁、重置密码、分配角色、查看在线会话 & 单端/全端踢下线；角色管理 + 动态权限勾选树）；
  2. [x] 同步 `docker-compose.e2e.yml`、`.github/workflows/e2e.yml`、`prometheus/prometheus.yml`、`waves-test` `DatabaseFlywaySmokeTest`、`PersistenceVerifySmokeTest`；
  3. [x] 更新 [`docs/roadmap.md`](roadmap.md)、[`docs/runbook.md`](runbook.md) 与 [`docs/frontend-architecture-design.md`](frontend-architecture-design.md) 中的鉴权状态与运维说明。
- **验收标准**：
  - 管理员在前端完成「建用户 → 建角色并勾选自动上报的权限树 → 分配角色 → 实时生效验证 → 查看在线会话并踢下线」全链路闭环；
  - 后端差异测试 + 前端 `typecheck && lint && test && build` + `db-smoke` + `integration` E2E 全绿。
