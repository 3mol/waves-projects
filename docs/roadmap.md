# Waves 产品路线图

> 最后更新：2026-12-26
>
> 当前原则：**先稳定，再生产化，夯实质量门禁后推进业务增量，运维基线随业务演进逐步完善**。全仓 21 项审计缺陷（#10–#30）、阶段 0 收尾、阶段 1 核心底座（1.1 鉴权与 RBAC + 1.2 可观测性与事件可靠性）、阶段 2 质量与覆盖率（`#71–#75` + `#81` + 全仓 JaCoCo 门禁）、全站前端 B2 统一改造、**阶段 3 · 第 1 站【基础数据与多店铺规则配置】**（PR #86–#89，详见 [`docs/phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md)）、**阶段 3 · 第 2 站【渠道库存与平台可售数量上报】**（PR #98–#102/#104，详见 [`docs/phase3-step2-channel-inventory-plan.md`](phase3-step2-channel-inventory-plan.md)）、**阶段 3 · 第 3 站【财务与结算】**（PR #105–#111，详见 [`docs/phase3-step3-finance-settlement-plan.md`](phase3-step3-finance-settlement-plan.md)）、**阶段 3 · 第 4 站【`waves-stats` 统计中心与 `/dashboard` 经营看板】**（PR #113–#117，详见 [`docs/phase3-step4-stats-dashboard-plan.md`](phase3-step4-stats-dashboard-plan.md)）、**演示与全链路压测模式（`waves-demo`）**（PR #118–#124，详见 [`docs/demo-mode-design.md`](demo-mode-design.md)）、**11 服务 GraalVM CE 25 Native Image 迁移与 GHCR 发布**（PR #125–#129，详见 [`docs/native-image-migration-guide.md`](native-image-migration-guide.md)）、**Medusa v2 独立部署与订单增量拉取**（PR #131）及前端 `preloadRoute` OOM 修复（PR #132）均已合入 `main`。下一步推进**阶段 3 · 第 5 站【外部渠道集成中枢（`waves-order-sync` 多模块重构 + PG `JSONB` 原始文档留存与重放）与 Medusa v2 全闭环】**（详见 [`docs/phase3-step5-channel-hub-plan.md`](phase3-step5-channel-hub-plan.md)）；原阶段 1.3 **运维基线**已后置至阶段 4，随业务演进逐步完善。

## 一、当前状态

### 可运行服务

| 服务 | 端口 | 业务域 | 状态 |
|------|------|--------|------|
| `waves-gateway` | 8080 | API 网关 | 已实现（YAML 维护，49 条路由，含 `/api/base/**`、`/api/stats/**`、`/api/demo/**`、`/api/purchase-cost/**`、`/api/credit-term/**`、`/api/reconciliation-statement/**` 及 `/api/ops/waves-*` + 全局 Redis 会话校验与签名透传 + `X-Trace-Id` 透传） |
| `waves-goods` | 8081 | 商品中心 | 已实现（支持多店铺刊登、强制非空 `shopCode` 默认 `WAVESSHOP`、`(shop_code, platform_sku)` 联合唯一及 `GoodsListingChanged` Outbox） |
| `waves-order` | 8082 | 销售订单 / 履约 / 包裹 | 已实现（强制透传非空 `shopCode` 并按 `(shopCode, platformSku)` 精确解析） |
| `waves-settlement` | 8083 | 结算 | 已实现（多币种单池吸收与汇兑损益、账期与 AR/AP 五区间账龄、对账单差异核销，导出已迁至 `waves-task` 并移除 POI 依赖 PR #125、DLT 归档） |
| `waves-base` | 8084 | 基础数据服务 | 已实现（独立微服务，双 Profile `in-memory`/`db` + 独立库 `waves_base`；承载数据字典与 4 组内置种子字典、平台 1:N 多店铺主数据与默认店铺 `WAVESSHOP`、汇率主数据 `exchange_rate` 及 `clients/base-client` 契约） |
| `waves-purchase` | 8085 | 采购 | 已实现（多币种与含税未税拆分、附加费用分摊与红冲、事后价差调账与 Outbox） |
| `waves-inventory` | 8086 | 库存 | 已实现（四量库存 + 仓库国家/区域属性 + 店铺与 SKU 级渠道库存规则 + 中央/逻辑/可售三层计算引擎与防抖重算 + 基于 CQRS 的移动加权平均成本引擎、调拨在途与头程运费资本化、红冲蓝减与未关账重放、顺序月结关账及 SHA-256 不可篡改审计链、Outbox/DLT） |
| `waves-transfer` | 8087 | 调拨 | 已实现（DDD 三聚合改造完成：计划/调拨单/履约单） |
| `waves-logistics` | 8088 | 物流 | 已实现（含单/多包裹运单币种与头程运费事件补发） |
| `waves-stats` | 8089 | 经营统计与读模型 | 已实现（ACL 防腐翻译层 + `stats_fact_journal` + 微批合并投影 + Redis 缓存 + 独立库 `waves_stats` + 前端 `/dashboard` 零依赖 SVG 经营看板，PR #113–#117；已完成 Native 化） |
| `waves-order-sync` | 8090 | 外部渠道集成中枢（规划升级） | 已实现（双 Profile `in-memory`/`db` + 独立库 `waves_order_sync` + DLT 归档 + `order_sync_cursor` 游标持久化；支持 Mock 与 Medusa v2 订单增量拉取 PR #131 及可售库存上报闭环，规划多模块重构 + PG `JSONB` 原始文档留存与 Medusa 5 大能力全闭环） |
| `waves-task` | 8091 | 异步任务 / 导入导出 | 已实现（声明式导入/导出框架 Phase A + 预检查一体化，含 SKU 导入/导出及 4 组财务异步导出、对账单 `.xlsx` 导出 PR #125） |
| `waves-auth` | 8092 | 认证与 RBAC 权限中心 | 已实现（单 Token + Redis 会话/踢下线、`BasePermission` 自动上报、用户/角色管理；已修复启动引导与权限上报竞态 PR #90/#91） |
| `waves-demo` | 8093 | 演示与全链路压测 | 已实现（独立叠加编排 `deploy/docker-compose.demo.yml`，无业务库依赖，经网关驱动全链路角色/场景/Chaos 幂等压测与游戏化指挥台 `/demo`，PR #118–#124） |

### 已打通的能力

- **六条主链路 + 多店铺渠道库存 + 财务成本与结算闭环**：采购入库/退货、销售履约、调拨三聚合（计划额度 → 调拨单 → 履约装箱交运签收）、结算、平台订单同步与可售库存双向回传、声明式导入/导出与异步任务；已落地跨服务数据字典（`COUNTRY_CODE`、`WAREHOUSE_REGION`、`CURRENCY`、`COST_ITEM_TYPE`）、平台多店铺（`Shop` 与默认店铺 `WAVESSHOP`）、商品/订单全链路非空 `shopCode`、仓库国家/区域属性、店铺/SKU 级渠道规则及中央/逻辑/可售三层动态计算与防超卖上报闭环；并打通汇率主数据、采购成本构成/附加费分摊/价差调账、CQRS 移动加权平均存货成本核算、调拨在途与头程运费资本化、红冲蓝减与未关账期事件重放、顺序月结关账与 SHA-256 审计链、多币种单池结算/汇兑损益、账期与五区间账龄、对账单差异核销与 4 组财务报表异步导出。
- **领域事件（11 投产 + 1 预留 + 11 域内，共 23 类）**：
  - 跨服务已投产（11 类）：`PlatformOrderReceived`（order-sync → order）、`ShipmentCompleted`（logistics → inventory / transfer）、`SalesOrderReceivableRequested`（order → settlement）、`PurchaseInboundSettlementRequested`（purchase → settlement）、`PurchaseReturnSettlementRequested`（purchase → settlement）、`ShipmentFreightSettlementRequested`（logistics → settlement）、`GoodsListingChanged`（goods → inventory）、`SellableInventoryReportRequested`（inventory → order-sync）、`TransferCompleted`（transfer → inventory 在途成本核销）、`PurchaseCostAdjusted`（purchase → inventory 成本调账）、`SettlementAdjustmentRequested`（purchase → settlement 差额明细）。
  - 跨服务预留（1 类）：`InventoryCostChanged`（inventory 生产，预留给后续 `waves-stats` 经营看板与审计扩展消费）。
  - 域内聚合/模块协作（11 类）：`InventoryAvailableChanged`（inventory 自域防抖重算触发）、`TransferOrderConfirmed`、`TransferOrderCancelled`、`TransferPlanCancelled` 以及 7 类 `TransferFulfillment*` 事件，通过 Kafka 异步推进，避免跨聚合事务双写。
  - 事件可靠性与可观测性：`X-Trace-Id` 网关/Servlet 响应头 + `waves-logging-starter` 统一 HTTP 与 Kafka Listener 入口结构化日志自动配置（PR #97）+ OpenTelemetry/Tempo 链路追踪 + Loki/Grafana Alloy 日志聚合（Tempo ↔ Loki 双向串联）+ Prometheus 告警规则/Grafana 双看板 + `waves-kafka-exporter` Lag 监控；**6 个持久化 Producer 服务**启用 Transactional Outbox（`goods` / `inventory` / `order` / `purchase` / `logistics` / `transfer`）；**5 个持久化 Consumer 服务**启用统一 `dead_letter_event` 归档（`inventory` / `order` / `order-sync` / `settlement` / `transfer`）、`/api/ops/waves-<svc>/**` 管理员重试/重放接口及前端 `/ops/events` 运维面板。
- **认证与 RBAC 鉴权**：独立 `waves-auth`（`:8092`）+ Redis（`waves-redis`）实现单 Opaque Token 会话（滑动续期、防爆破锁定、在线会话查询与毫秒级踢下线）；网关统一鉴权并 HMAC 签名注入 `X-Waves-Auth-Context`，全服务默认闭环校验 Controller 声明的 `BasePermission` 权限并启动异步上报聚合动态权限树；前端已落地 `/login`、`/403`、菜单/按钮级 `<PermissionGate>` 守卫以及 `/system/users` & `/system/roles` IAM 管理台。
- **持久化与基础设施**：默认 `in-memory`；`db` profile = PostgreSQL 16 + Spring Data JPA + Flyway（**12 个持久化服务独立 database**，含 `waves_base`、`waves_order_sync` 与 `waves_stats`，`waves-postgres` `max_connections` 上调至 `300` PR #103）+ Redis 7（会话与授权缓存），Docker 编排与可观测配置统一收口至 `deploy/`（PR #84），`docker compose` 默认以 `db` 启动且已加固 `service_healthy` 依赖、重启策略与内存上限；单据创建原子化与 DB 行锁/乐观锁映射已加固（#81）。
- **架构与契约一致性**：`GlobalExceptionHandler` 自动配置下沉至 `waves-common`；Feign 契约统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义；5 个 `clients/*-client`（`base` / `goods` / `inventory` / `logistics` / `settlement`）均已补齐契约测试。
- **前端工程**：全站 7 个业务域 + 基础数据（`/base/dicts`、`/base/shops`、`/base/exchange-rates`）+ 渠道库存三视图监控（`/inventory/channel-stock`、SKU 覆写规则）+ 存货成本台账（`/inventory/cost-ledger` 四 Tab）+ 对账单管理（`/settlements/reconciliations`）与账期账龄（`/settlements/credit-terms`）+ `/orders/sync` 双 Tab 订单拉取与可售上报台账 + 任务中心 + IAM 权限管理（`/system/users` & `/system/roles`）+ 事件运维（`/ops/events`）已完成 **B2 设计体系统一改造**；SKU 导入/导出已对接任务中心与在线表格预检查；Vitest 单测已覆盖全部 Zod Schema、核心 API 封装、导航与纯逻辑（共 **32 个单测文件 / 191 条用例**），并配备 Storybook 8 调试台，CI 已接入 lint / typecheck / test / build。
- **CI 与质量门禁**：PR/push 触发基于 `.github/scripts/affected-modules.py` 的差异测试（模块清单单一事实源，PR #93 优化去重与无关打包）与 Node 24 Actions（PR #92）；全仓 **15 个后端模块**（12 个可运行服务 + `waves-common` + `waves-eventing` + `waves-logging-starter`）全部接入 JaCoCo 行覆盖率阻断门禁并按最新基线上调（57%–93%，业务服务 62%–91%，PR #94/#97）；Actuator + Prometheus + Tempo + Loki/Alloy + Kafka Exporter + Grafana 已内置 `deploy/` compose。
- **GraalVM Native Image 架构演进（JVM + Native 双轨）**：统一构建与运行 JDK 至 **JDK 25**（字节码目标暂保持 `21` 以兼容 Kotlin 2.1.20 / Spring Boot 3.4.2，`waves-bom` 覆盖 Byte Buddy `1.17.8`）；容器 / `db` profile 内部端口统一为 **`8080`**，OpenFeign 默认走 Docker 服务域名 `:8080` 并经 `DynamicFeignUrlInterceptor` 支持运行期环境变量动态覆盖；**11 个核心业务服务已完成 GraalVM CE 25 Native 化**（`waves-logistics`、`waves-goods`、`waves-base`、`waves-purchase`、`waves-order-sync`、`waves-auth`、`waves-inventory`、`waves-order`、`waves-settlement`、`waves-transfer`、`waves-stats`），镜像总体积下降 **34.1%**（`4,559.9 MB` → `3,004.4 MB`）、稳态总内存下降约 **81%**（`~5.6 GiB` → `1,066.8 MiB`）、启动耗时 `0.82s – 1.95s`（详见 [`docs/native-image-migration-guide.md`](native-image-migration-guide.md)）。

### 当前限制

- 默认 `in-memory`，重启即丢数据；生产使用必须切 `db`（`Transactional Outbox` 与 `DLT` 数据库归档仅在 `db` profile 激活）。
- 开发默认内置 `WAVES_AUTH_INTERNAL_SECRET` 示例密钥，生产部署时需通过环境变量覆盖（不入库）。
- 已有全链路 OpenTelemetry/Tempo、Loki/Grafana Alloy 日志检索与 Prometheus Alert Rules，暂未配置 Alertmanager 外部告警通知渠道（邮件/Webhook/企微/Slack 等按需补齐）。
- E2E（`waves-test` **13 组集成测试 + 3 组 `db-smoke`**，校验全部 11 库、6 Outbox 与 5 DLT，含 `FinanceCostAndSettlementE2ETest`）已通过 `.github/workflows/e2e.yml` 接入 nightly 与手动 `workflow_dispatch`，但暂未作为每个 PR 的阻断门禁（仅在夜间/手动全栈运行）。
- 声明式导入框架当前仅试点 `goods.sku`（导出已扩展至 SKU 及 4 组财务报表：结算单、结算明细、往来账龄、存货成本凭证），配置外部化（#48）尚未落地；`waves-task` 文件存储默认落本地磁盘，未支持多实例共享对象存储。
- 无服务发现/配置中心；跨服务一致性依赖事件最终一致，没有分布式事务。
- `/ops/events`「事件与死信运维」当前在前端静态维护服务与 Topic 清单（`waves-frontend/src/lib/schemas/ops.ts` 中的 `DLT_OPS_SERVICES` / `OUTBOX_OPS_SERVICES`），后续需优化为后端接口动态查询。

## 二、当前判断

1. **生产底座与质量门禁已就绪**：阶段 0 稳态收口、阶段 1（RBAC + 可观测/Outbox/DLT）、阶段 2 质量与覆盖率门禁（全仓 15 模块 JaCoCo 阈值锁底 + 前端全量 Schema 单测）以及全站前端 B2 统一改造均已闭环。
2. **阶段 3 第 1–4 站及核心工程演进已落地**：第 1 站【基础数据】（PR #86–#89）、第 2 站【渠道库存与平台可售数量上报】（PR #98–#102/#104）、第 3 站【财务与结算】（PR #105–#111）、第 4 站【`waves-stats` 统计中心与 `/dashboard` 经营看板】（PR #113–#117）、演示模式 `waves-demo`（PR #118–#124）、11 服务 GraalVM Native Image 迁移与 GHCR 发布（PR #125–#129）及 Medusa v2 独立部署与订单增量拉取（PR #131）均已合入 `main`。
3. **下一步进入阶段 3 第 5 站【外部渠道集成中枢与 Medusa v2 全闭环】**：将 `waves-order-sync` 重构为多模块渠道集成中枢（`sync-spi` + `sync-platform-*` + `sync-app`），移除 `goods-client` Feign 实现 100% Kafka 解耦，采用 PostgreSQL 16 `JSONB` 持久化第三方原始订单/商品模型以支持重放，并在零修改 Medusa 源码前提下打通拉商品、拉订单、推物流跟踪号、推可售库存、推取消单 5 大双向闭环（方案见 [`docs/phase3-step5-channel-hub-plan.md`](phase3-step5-channel-hub-plan.md)）。
4. **运维基线后置随业务演进（阶段 4）**：原阶段 1.3 运维基线（K8s 探针、网关限流、S3/MinIO 对象存储、`/ops/events` 动态元数据、按需 Nacos）不阻塞近期业务迭代，放在阶段 3 之后，在实现业务的过程中按实际部署需求逐步完善。

## 三、阶段 0：稳定基线（已完成）

- [x] 修复 main CI：clients 迁移后的 workflow 路径（#7）
- [x] CI 差异测试与模块清单单一事实源（#9 / #25 / #38）
- [x] 重写并持续更新路线图与项目文档（#1 / #3 / #8 / #29 / #30）
- [x] 2026-11-12 全仓 7 维度审计 21 项修复清零：P0 业务 bug 6 项、P1 Kafka 与 Task 可靠性 5 项、P2/P3 异常与解包收敛、锁一致性、compose 加固、契约测试与前端卫生（#10–#30，PR #32–#40）
- [x] 调拨域 DDD 三聚合改造全量落地（#41–#46）及调拨前端一期 + B2 化（#52）
- [x] 声明式导入/导出框架 Phase A、预检查一体化与前端任务中心（#47 / #49–#51）
- [x] 网关路由配置 YAML 化（PR #51）与 README / 路线图对齐（2026-11-21）
- [x] 核验并收口关闭审计总览 Issue #31
- [x] `db` profile 自动化冒烟：`waves-test` `@Tag("db-smoke")` 覆盖 8 库 Flyway 迁移历史、Kafka DLT 净度与重启持久化复读校验（#62）
- [x] E2E 自动化：compose（含 `docker-compose.e2e.yml`）+ `waves-test`（`smoke` / `db-smoke` / `integration`）接入 nightly 与手动 GitHub workflow `.github/workflows/e2e.yml`（#62）
- [x] 关键脚本回归与退役：旧 `.sh` 测试脚本（`scripts/happy-path.sh`、`test-product-center.sh`、`transfer-test.sh`）已退役，全部能力统一收敛至 `waves-test`（#61）
- [x] 对齐容器构建环境：`waves-frontend/Dockerfile` 升级至 Node 22 + pnpm 11（与 CI 一致）（#60）
- [x] 补充运行手册：启动顺序、常见故障、本地 `db` 切换、DLT 死信排查与清理（[`docs/runbook.md`](runbook.md)，#63）

**出口标准（已达成）**：main 绿；文档与实现一致；`db` profile 与 E2E 在 CI 可一键复跑；阶段 0 剩余运维脚本/镜像对齐项清零。

## 四、阶段 1：生产化核心底座（已完成）

> 注：原阶段 1.3「运维基线」已后置至阶段 4，随业务演进逐步完善。

### 1. 鉴权与权限（✅ 已完成）

- [x] 新建独立认证中心 `waves-auth`（`:8092`，YAML 配置，支持 `in-memory`/`db` 双 Profile）与 Redis 会话存储（单 Opaque Token、滑动续期、防爆破锁定、在线会话踢下线）。
- [x] 网关统一鉴权（`HttpOnly` Cookie + `X-Requested-With: WavesUI` CSRF 防护 + `Bearer`），校验通过后向后端透传 HMAC 签名的 `X-Waves-Auth-Context`；Feign 调用与 `waves-task` 通用 REST 调用自动签名/透传认证上下文。
- [x] 全服务基于 `BasePermission` 接口定义子枚举并标注 `@RequirePermission`，启动自动扫描冲突并异步上报 `waves-auth`，默认闭环拦截未标注接口（`require-annotation-by-default=true`）。
- [x] 前端登录/登出/修改密码、`_authed` 路由守卫、菜单权限过滤、`<PermissionGate>` 按钮守卫、`/403` 页及 `/system/users`、`/system/roles` IAM 管理后台（含动态权限树配置）。
- 详细方案见 [`docs/rbac-auth-design.md`](rbac-auth-design.md)。

### 2. 可观测性与事件可靠性（✅ 已完成）

- [x] 网关注入并统一回写 `X-Trace-Id`；全 11 服务接入 OpenTelemetry OTLP（Tempo）跨服务/Kafka/`waves-task` 异步链路追踪与 `logstash` JSON + Loki/Grafana Alloy 结构化日志聚合（Tempo ↔ Loki 双向跳转）。
- [x] 补齐 HTTP 异常与调拨失败指标、引入 `waves-kafka-exporter`，交付 Prometheus 11 条告警规则（`prometheus/rules/`）与 Grafana 双看板 dashboard as code。
- [x] 补齐事件最终一致闭环：4 个持久化 Producer 服务接入 **Transactional Outbox**（单事务原子落库 + `afterCommit` 唤醒/退避重试 + per-key SQL FIFO）；4 个持久化 Consumer 服务接入 **DLT 自动归档与 `/api/ops/waves-<svc>/**` 管理员重试/重放接口**（`waves-inventory` `ShipmentCompletedConsumer` 幂等加固），DDL 统一收敛于 `waves-eventing` classpath 独立 Flyway 迁移；前端上线仅 `ADMIN` 可见的 `/ops/events`「事件与死信运维」工作台。
- 详细方案见 [`docs/observability-and-event-reliability-design.md`](observability-and-event-reliability-design.md)。

**出口标准（已达成）**：未登录访问被拒；请求可跨服务追踪；事件投递具备 Outbox + DLT 闭环；E2E 在 CI 可一键复跑。

## 五、阶段 2：质量与覆盖率（已完成）

> 前置：阶段 0 与阶段 1 核心底座已完成。详细盘点、5 步拆单方案与验收标准见 [`docs/phase2-quality-and-coverage-plan.md`](phase2-quality-and-coverage-plan.md)。

- **第 1 步 · JaCoCo 全模块接入与 CI 门禁**：将 JaCoCo 插件从现有 5 个模块推广至全部 11 个可运行服务及 `waves-common`、`waves-eventing`，跑出全仓覆盖率基线并设定 CI 分阶段门禁（40–50% 起步，逐步提高）。
- **第 2 步 · 薄弱核心域后端单测补厚**：优先补厚 `waves-goods`、`waves-logistics`、`waves-purchase` 缺失的核心 Service 单测（商品 SPU/SKU/分类/属性、物流渠道/运费模板与计费公式、供应商与采购分析等）。
- **第 3 步 · 库存、认证、同步与网关单测补齐**：补齐 `waves-inventory`（`InventoryService` 四量不变式）、`waves-auth`（`IamService`）、`waves-order-sync`（同步去重与容错）及 `waves-gateway` 边界单测。
- **第 4 步 · 深化并发与事件幂等测试**：在 `waves-order` 已有并发测试基础上，扩展采购超收/退货并发、库存并发锁库/扣减/释放，以及调拨三聚合与结算模块的事件乱序/重投幂等测试。
- **第 5 步 · 前端轻量纯单元测试补齐**：坚持轻量路线（**无须 UI/DOM 渲染测试，也不引入 Playwright**），在 Node-only Vitest 环境下补齐缺失的 4 个 Zod Schema（`auth` / `inventory` / `task` / `transfer`）、`src/lib/utils.ts`、核心 `src/lib/api/*` 及纯业务辅助函数单元测试。

**出口标准（已达成）**：全部可运行业务模块与核心共享库均有单测、JaCoCo 覆盖率报告与 CI 门禁（`#71–#75` + `#81` 已全量合入）；高风险并发与事件幂等链路具备稳定单测保护；前端 `src/lib/schemas/` 全量覆盖且核心纯逻辑具备快速单测。

## 六、阶段 3：业务增量与平台延展（进行中 · 第 1–4 站已完成，当前规划第 5 站）

> 前置：阶段 2 质量与覆盖率门禁已落地。推进顺序：**【基础数据（已完成）】→【渠道库存与平台可售数量上报（已完成）】→【财务与结算（已完成）】→【`waves-stats` 经营看板（已完成）】→【外部渠道集成中枢与 Medusa 全闭环（第 5 站，规划中）】→【其余平台延展】**。

### 1. 基础数据（✅ 第 1 站已完成，PR #86–#89，详细规划见 [`docs/phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md)）

- [x] **【基础数据】正式启用 `waves-base`（`:8084`）与 `clients/base-client`**：完成服务底座、双 Profile（`in-memory`/`db` + `waves_base` 库）、`BaseDomainPermission`、Dockerfile、Compose 接入与网关容器路由切换（PR #86）。
- [x] **【基础数据】跨服务数据字典设计**（`waves-base`）：完成 `dict_type` / `dict_item` 实体、双实现仓储、内置 4 组种子字典（`COUNTRY_CODE` / `WAREHOUSE_REGION` / `CURRENCY` / `COST_ITEM_TYPE`）、`/options` 与 `/validate` 接口及前端字典管理页（PR #87）。
- [x] **【基础数据】平台多店铺主数据**（`waves-base`）：在 `SalesPlatform` 枚举下建立 **平台 → 多店铺（1:N）** 主数据（`shop` 表及 `/api/base/shops` 接口、`BaseShopFeignClient` 契约与前端店铺管理页）（PR #88）。
- [x] **【基础数据与库存策略】仓库国家/区域属性与店铺库存上报规则配置**（`waves-inventory`）：为 `Warehouse` 新增 `countryCode`（`VARCHAR(2)`）/ `regionCode`（`VARCHAR(32)`）并与字典联动校验；新增 `shop_inventory_rule`（`V4`）与 `/api/inventory/shop-rules/**` 及前端规则配置页（PR #89）。

### 2. 渠道库存与平台可售数量上报（✅ 第 2 站已完成，PR #98–#102，详细技术方案见 [`docs/phase3-step2-channel-inventory-plan.md`](phase3-step2-channel-inventory-plan.md)）

> 已完成：在多店铺主数据、仓库区域及 `shop_inventory_rule` 底座之上，分 **5 步** 打通「多店铺刊登/订单透传 → 中央库存聚合 → 逻辑库存动态拆分 → 事件防抖重算 → 平台侧可售数量上报与台账闭环」。

- [x] **商品刊登与订单补齐店铺维度**（`waves-base`、`waves-goods`、`clients/goods-client`、`waves-order-sync`、`waves-order`）：预置默认店铺 `WAVESSHOP`（`WavesShop`）；`Goods` 与 `SalesOrder` 新增非空 `shopCode`（存量回填 `WAVESSHOP`）、联合唯一索引 `(shop_code, platform_sku)` 与 `GoodsListingChanged` Outbox；`GoodsFeignClient` 扩展按店/按 SKU 查询；拉单与下单按 `(shopCode, platformSku)` 精确解析（PR #98）。
- [x] **中央库存、SKU 覆写与逻辑库存分配引擎**（`waves-inventory`）：落地 `CentralInventoryService`、`shop_sku_inventory_rule` 覆写、纯函数 `LogicalInventoryAllocator`（`DISABLED` / `EXCLUSIVE` / `SHARED_POOL` 最大余数法与 $S>1$ 归一化防超卖）及 `V6` 迁移（PR #99）。
- [x] **事件驱动防抖重算与可售派发闭环**（`waves-inventory`）：`InventoryService` 8 条 `availableQty` 变动路径开启 Outbox 发布 `InventoryAvailableChanged`；域内消费写入 `sellable_recalc_queue` 防抖合并；`ChannelInventoryRecalcWorker` 单 SKU 全量重算、增量 Diff 剪枝并递增单调 `reportVersion` 发布 `SellableInventoryReportRequested`，补齐人工/定时对账接口（PR #100）。
- [x] **平台侧双向同步上报闭环、前端监控与 E2E 验收**（`waves-order-sync`、`waves-gateway`、`waves-frontend`、`waves-test`）：`waves-order-sync` 升级双 Profile（`waves_order_sync` 库）与 DLT 归档，落地 `InventoryReporter`（`Mock` + `Amazon` 占位）及单调版本号防乱序；网关补齐 `ops-goods` / `ops-order-sync`（41 → 43 路由）；前端上线 `/inventory/channel-stock` 三视图监控与 `/orders/sync` 上报台账；`waves-test` 补齐 11 库 `db-smoke` 与 `ChannelInventoryE2ETest`（PR #101–#102）。

### 3. 财务与结算（✅ 第 3 站已完成，PR #105–#111，详细技术方案见 [`docs/phase3-step3-finance-settlement-plan.md`](phase3-step3-finance-settlement-plan.md)）

> 已完成：围绕「汇率与采购成本构成 → 基于 CQRS 的仓库存货移动加权平均核算 → 红冲蓝减修改存货价格快照与不可篡改审计 → 多币种、账期账龄、对账单核销与异步报表导出」分 **6 步** 全量交付并经 Compose `db` 全栈验收（`smoke` 23/23、`db-smoke` 4/4、全量 `integration` 84/84 含 `FinanceCostAndSettlementE2ETest` 3/3、事后 `KafkaDltSmokeTest` 1/1，16 容器 0 重启）。

- [x] **【基础数据与采购成本】多币种汇率底座与采购成本构成核算**（1–2/6，PR #105）：`waves-base` 新增 `exchange_rate` 汇率主数据与 `BaseExchangeRateFeignClient`；`PurchaseOrder` 扩展多币种、汇率快照与含税/未税计算；新增 `purchase_cost_charge` 与 `purchase_price_adjustment`；`ReceiveOrder` / `PurchaseReturn` 透传本位币未税到仓成本至库存，调账与附加费经 Outbox 扇出 `PurchaseCostAdjusted` 与 `SettlementAdjustmentRequested`。
- [x] **【存货成本】基于 CQRS 的移动加权平均成本引擎**（3/6，PR #106）：按 `(warehouseCode, skuCode)` 建设写侧 append-only `inventory_cost_ledger` 与读侧 `inventory_cost_snapshot` / `inventory_cost_price_snapshot` / `cost_variance_entry`，完整覆盖采购入库、销售出库、采购退货（`PURCHASE_RETURN_OUT`）、调拨在途成本转移与 `MultiPackageShipment` 头程运费资本化，消费 `TransferCompleted` 核销在途。
- [x] **【红冲蓝减与不可篡改审计】存货价格快照调整、未关账重放与 SHA-256 审计链**（4/6，PR #107）：支持量价红冲（及原子红冲+蓝补）、蓝减、蓝补与人工重估；提供当期即时重算与未关账期 CQRS 事件重放（`projectionEpoch` + 旧快照 Diff + 历史 COGS 差额）；落地 `cost_accounting_period` 顺序关账冻结；同事务写入 `inventory_cost_audit_log` + SHA-256 哈希链 `verify-chain` 验签。
- [x] **【结算增强与报表导出】多币种汇兑损益、账期账龄、对账单核销与异步导出**（5/6，PR #108）：同结算单单币种吸收与汇兑损益（`fxGainLossBase`）；`counterparty_credit_term` 与五区间 AR/AP 账龄分析；`reconciliation_statement` / `reconciliation_discrepancy` 对账与差异核销工作流及 3-Sheet `.xlsx` 下载；`waves-task` 4 组报表导出绑定与网关 3 条新路由（43 → 46 条）、Compose 接线与 3 条 Prometheus 告警。
- [x] **【前端 B2 工作台、E2E 验收与热修收口】**（6/6，PR #109–#111）：上线 `/base/exchange-rates`、采购单成本面板、`/inventory/cost-ledger` 四 Tab 审计工作台、`/settlements/reconciliations`、`/settlements/credit-terms`；补齐 Node-only Vitest 单测（32 文件 / 191 用例）；`waves-test` 新增 `FinanceCostAndSettlementE2ETest` 与 5 条网关路由冒烟用例（PR #109）；实跑验收修复 `inventory_cost_ledger.idempotency_key` 扩列 `V8` + `SHA256` 归一化、重型容器 `mem_limit` 提升至 `768m`、对账单 E2E 断言（PR #110）以及运单/多包裹货件前端 Schema `currencyCode` 契约对齐（PR #111）。

### 4. `waves-stats` 统计中心与首页经营看板（✅ 第 4 站已完成，PR #113–#117，详细技术方案见 [`docs/phase3-step4-stats-dashboard-plan.md`](phase3-step4-stats-dashboard-plan.md)）

- [x] **底座与增量事件**：扩展 `InventoryCostChanged` 可选增量字段；新建 `waves-stats`（`:8089` / 容器 `:8080`、独立库 `waves_stats`），补齐网关路由（46 → 49 条）、Compose、Prometheus 与 CI 接线（PR #114）。
- [x] **ACL 防腐层与微批投影**：4 个纯函数 Translator 将上游事件映射为标准化 `StatsFactEvent`，同事务落 `stats_fact_journal` 并微批合并更新 4 张预聚合宽表，支持按事实日志重放重建（PR #115）。
- [x] **统计 API、`/dashboard` 看板与 E2E 验收**：交付 `/api/stats/**` 与 Redis 版本化缓存、零依赖 React + SVG B2 经营看板，以及 12 库 `db-smoke` 与 `StatsDashboardE2ETest`（PR #116–#117）。

### 5. 外部渠道集成中枢与 Medusa v2 全闭环（📝 第 5 站规划中，详细技术方案见 [`docs/phase3-step5-channel-hub-plan.md`](phase3-step5-channel-hub-plan.md)）

- [x] **Medusa v2 独立部署与订单增量拉取**（PR #131）：落地 `deploy/medusa/`（直连 `ghcr.io/3mol/medusa-dtc-starter:latest`）、`order_sync_cursor`（`V2`）与 `MedusaOrderSynchronizer`（单向增量拉单）。
- [ ] **多模块重构与 100% Kafka 解耦**：`waves-order-sync` 拆分为 `sync-spi` / `sync-platform-medusa` / `sync-platform-mock` / `sync-platform-amazon` / `sync-app`，消费 `GoodsListingChanged` 维护 `local_goods_listing`，移除 `clients/goods-client` Feign 依赖并开启 Transactional Outbox。
- [ ] **PostgreSQL 16 `JSONB` 原始文档留存、重放与库存元数据索引**：新增 `external_order_document` / `external_product_document` / `external_product_sku_index`（`JSONB` + GIN 索引）留存第三方完整原始报文与库存上报元数据（热路径单次 POST 直推、冷路径 `404` 自愈回写），提供单条/批量条件重放 API（不引入 MongoDB）。
- [ ] **5 大双向能力与异常订单自愈闭环（零修改 Medusa 源码）**：在 `sync-spi` 统一抽象下完成获取商品（`PlatformProductSynced` → `waves-goods` DLT 幂等 Upsert）、获取订单（`PlatformOrderReceived`；未匹配 SKU 落 `ABNORMAL` 发 `SalesOrderSkuMissing` 按需补拉并复用 `GoodsListingChanged` 自动解锁转 `PENDING`）、上报可售库存（店铺级路由 + `DIRECT_STOCKED` 防超卖）、上报物流跟踪号（`SalesPackageHandedOver` → 两步协议 + 双重幂等写 `tracking_number`）与取消订单（`SalesOrderCancelled` → 幂等取消防回环）。
- [ ] **前端 5-Tab 渠道集成工作台与全链路验收**：升级 `/orders/sync`（含原始 JSON 预览与重放、回写重试）、更新 `/ops/events` 静态清单、补齐 Vitest 单测并完成 5 大能力实机闭环验收。

### 6. 平台延展与新业务域

- [x] **前端体验统一（已完成）**：将调拨域落地的 B2 设计体系与服务端筛选四件套推广至其余 6 个业务域及任务中心/平台同步，补齐仓库、采购退货、多包裹货件等缺失页面并完成旧组件退役（详见 [`docs/frontend-b2-unification-plan.md`](frontend-b2-unification-plan.md)）。
- [x] **演示与全链路压测模式（已完成）**：独立 `waves-demo`（`:8093`）+ `deploy/docker-compose.demo.yml` + 游戏化指挥台 `/demo` + 5 套预置场景 + Chaos 幂等压测与夜间 CI 门禁（PR #118–#124，详见 [`docs/demo-mode-design.md`](demo-mode-design.md)）。
- **导入/导出框架演进**：推进 Phase B 映射配置外部化（#48：`ImportBinding` 落库 + 管理页）；将声明式模板与批量预检查扩展至库存、采购、调拨配额导入等高频业务域。
- **更多真实平台适配器**：在 `waves-order-sync` 多模块中枢落地后，按需新增 `sync-platform-shopify` / 完善 `sync-platform-amazon`（SP-API）。

### 5. 外部渠道集成中枢与 Medusa v2 全闭环（✅ 第 5 站 5-PR 代码已完成，PR #134–#138）

- [x] **Step 1（PR #134）**：`waves-order-sync` 拆分为 `sync-spi`（5 接口收敛）/`sync-platform-medusa`/`sync-platform-mock`/`sync-platform-amazon`/`sync-app`；移除 `waves-goods-client` Feign 依赖，启用 Transactional Outbox 与 `local_goods_listing` 只读镜像（`V3`）。
- [x] **Step 2（PR #135）**：PG `JSONB` 原始文档留存（`external_order_document` / `external_product_document` / `external_product_sku_index`，`V4`）与单/批量 Replay API；`MedusaProductPuller` / `MedusaOrderPuller`、`waves-goods` 幂等 Upsert Consumer + `PlatformProductSynced-dlt`；`waves-order` `ABNORMAL(SKU_UNMATCHED)` + `SalesOrderSkuMissing`（60s 冷却防抖按需补拉）+ `GoodsListingChanged` 自动解锁与 `retry-match`。
- [x] **Step 3（PR #136）**：退役 `InventoryReporter` 统一至 `PlatformInventoryPusher` 并按 `(salesPlatform, shopCode)` 双维度隔离路由；实现 `MedusaInventoryPusher`（`DIRECT_STOCKED` 热路径零 GET 直推、缺失/`404` 冷路径自愈回写、`ALIGN_AVAILABLE`）。
- [x] **Step 4（PR #137）**：`waves-common` 新增 `SalesPackageHandedOver` / `SalesOrderCancelled`；`waves-order` 在 `PackageService.handover` 与 `SalesOrderService.cancel` 经 Outbox 发布；`V5` 落地回写台账；实现 `MedusaTrackingPusher`（两步协议 + 双重幂等断点续传）与 `MedusaOrderCancelPusher` 及重试 API。
- [x] **Step 5（本 PR）**：`/api/sync/capabilities` 补齐适配器 `shopCode`；前端 `/orders/sync` 升级为 5-Tab 渠道集成中枢控制台（含 JSON 原始报文预览抽屉、重放与回写重试）、销售订单详情页补齐 `ABNORMAL` 提示与「重新匹配商品」按钮、更新 `/ops/events` 服务清单与 `deploy/medusa/README.md`；`waves-demo` `verify-chain` 参数缺失问题已登记为 GitHub Issue [#139](https://github.com/3mol/waves-projects/issues/139)。

### 5. 外部渠道集成中枢与 Medusa v2 全闭环（✅ 第 5 站 5-PR 代码已完成，PR #134–#138）

- [x] **Step 1（PR #134）**：`waves-order-sync` 拆分为 `sync-spi`（5 接口收敛）/`sync-platform-medusa`/`sync-platform-mock`/`sync-platform-amazon`/`sync-app`；移除 `waves-goods-client` Feign 依赖，启用 Transactional Outbox 与 `local_goods_listing` 只读镜像（`V3`）。
- [x] **Step 2（PR #135）**：PG `JSONB` 原始文档留存（`external_order_document` / `external_product_document` / `external_product_sku_index`，`V4`）与单/批量 Replay API；`MedusaProductPuller` / `MedusaOrderPuller`、`waves-goods` 幂等 Upsert Consumer + `PlatformProductSynced-dlt`；`waves-order` `ABNORMAL(SKU_UNMATCHED)` + `SalesOrderSkuMissing`（60s 冷却防抖按需补拉）+ `GoodsListingChanged` 自动解锁与 `retry-match`。
- [x] **Step 3（PR #136）**：退役 `InventoryReporter` 统一至 `PlatformInventoryPusher` 并按 `(salesPlatform, shopCode)` 双维度隔离路由；实现 `MedusaInventoryPusher`（`DIRECT_STOCKED` 热路径零 GET 直推、缺失/`404` 冷路径自愈回写、`ALIGN_AVAILABLE`）。
- [x] **Step 4（PR #137）**：`waves-common` 新增 `SalesPackageHandedOver` / `SalesOrderCancelled`；`waves-order` 在 `PackageService.handover` 与 `SalesOrderService.cancel` 经 Outbox 发布；`V5` 落地回写台账；实现 `MedusaTrackingPusher`（两步协议 + 双重幂等断点续传）与 `MedusaOrderCancelPusher` 及重试 API。
- [x] **Step 5（本 PR）**：`/api/sync/capabilities` 补齐适配器 `shopCode`；前端 `/orders/sync` 升级为 5-Tab 渠道集成中枢控制台（含 JSON 原始报文预览抽屉、重放与回写重试）、销售订单详情页补齐 `ABNORMAL` 提示与「重新匹配商品」按钮、更新 `/ops/events` 服务清单与 `deploy/medusa/README.md`；`waves-demo` `verify-chain` 参数缺失问题已登记为 GitHub Issue [#139](https://github.com/3mol/waves-projects/issues/139)。

## 七、阶段 4：运维基线与部署加固（后置，随业务演进逐步完善）

> 原阶段 1.3 后置至此：不阻塞阶段 2 质量建设与阶段 3 业务增量，在业务开发与实际部署过程中按需分批完善。

- 完善 Kubernetes/容器化 `readiness` / `liveness` 探针、优雅停机、网关限流。
- **Native Image 演进后续**：评估 `waves-gateway`（Reactive Netty / Spring Cloud Gateway）的 Native 可行性；`waves-task` 因重度依赖 Apache POI（Excel 模板解析与异步导入/导出）短期保留 JVM JAR，后续按需拆分或评估替代库。
- 密钥与敏感配置外置（不入库，覆盖 `WAVES_AUTH_INTERNAL_SECRET` 及数据库/Redis 凭据）。
- `waves-task` 文件存储增加 S3 / MinIO 对象存储实现，解除多副本部署的本地磁盘限制。
- 事件与死信运维（`/ops/events`）服务清单与 Topic 列表由前端静态写死改造为后端接口动态查询（聚合已启用 Outbox/DLT 的服务及对应 Topic）。
- Alertmanager 外部告警通道（邮件/Webhook/企微/飞书/Slack）按实际运维需求补齐。
- 服务发现/配置中心（如 Nacos）按最终部署形态按需引入。
- **验收**：滚动重启不丢在途请求；敏感配置不入库；task 文件可跨实例读写；`/ops/events` 元数据动态发现。

## 八、暂缓事项

- 阶段 4 运维基线（K8s 探针、网关限流、S3/MinIO、`/ops/events` 动态查询、Nacos）后置至业务增量之后，随业务演进按需逐步完善。
- 导入/导出配置外部化（#48）待 Phase A 在多业务试用验证后再排期。
- 前端 UI 组件渲染测试与 Playwright 浏览器 E2E 暂不引入，阶段 2 仅保持轻量 Node-only Vitest 纯单元测试。
- 分布式事务（Seata 等）暂不引入，继续坚持事件最终一致 + Outbox。
- 大规模架构推倒重来或更换主框架暂不做。

## 九、关键设计原则

- **单据驱动库存**：所有跨模块库存变动通过入库单/出库单驱动，不直接修改库存数值。
- **单据编码引用**：模块间通过单据编码（`purchaseOrderCode`、`outboundOrderCode`、`transferPlanCode` 等）关联，不使用数据库自增 ID。
- **在途职责分离**：采购在途由采购单 `SHIPPED` 状态追踪；调拨在途由库存 `inTransitQty` 承载（调拨发货记目的仓在途，签收从在途转可用）。
- **履约单驱动出库**：销售履约单创建时建出库单锁定库存，包裹交接后确认出库单扣减；调拨履约单合并同目的仓调拨单完成装箱交运，通过领域事件异步回写调拨单。
- **DDD 聚合边界与自域事件解耦**：聚合状态迁移收口在聚合根内部，同服务跨聚合联动经 Kafka 领域事件完成，不在同一事务内强耦合多个聚合。
- **配置驱动导入/导出**：表格结构与前后端校验由 `@SheetModel` / `@SheetField` 单一事实源派生，导入执行与业务 save 接口通过 `ImportBinding` 解耦。
- **统一响应、异常与解包**：所有 HTTP API 返回 `ResponseDto<T>`（分页为 `PageResponse`）；公共异常处理器由 `waves-common` 自动配置；Feign 调用统一 `ResponseDto.unwrapOrThrow` 解包。
- **端口-适配器与契约隔离**：持久化走 `Repository<T, ID>` 端口（支持 `in-memory` / `db` 切换），事件走 `EventPublisher` 端口，跨服务同步契约收敛在 `clients/waves-*-client`。

## 十、模块依赖

```mermaid
flowchart TB
    GW["waves-gateway :8080<br/>统一入口（43 条 YAML 路由 + Redis 鉴权）"]

    subgraph AuthInfra["认证与会话"]
        AU["waves-auth :8092<br/>登录 / IAM / 动态权限树"]
        RD["waves-redis :6379<br/>会话与授权缓存"]
        AU --- RD
    end

    subgraph Core["核心业务域"]
        G["waves-goods :8081<br/>商品中心（含 shopCode）"]
        I["waves-inventory :8086<br/>库存四量 + 出入库 + 渠道可售引擎"]
        P["waves-purchase :8085<br/>采购 / 收货 / 退货"]
        O["waves-order :8082<br/>销售订单 / 履约 / 包裹"]
        TR["waves-transfer :8087<br/>调拨（计划/单/履约三聚合）"]
        L["waves-logistics :8088<br/>物流 / 运费 / 多包裹"]
    end

    subgraph Support["支撑与基础域"]
        B["waves-base :8084<br/>数据字典 / 平台多店铺"]
        SE["waves-settlement :8083<br/>结算与收付款"]
        SY["waves-order-sync :8090<br/>双向拉单与可售上报"]
        TK["waves-task :8091<br/>异步任务 / 导入导出"]
    end

    GW -->|"Cookie / Bearer 校验"| RD
    GW --> AuthInfra
    GW --> Core
    GW --> Support
    Core -. "启动异步上报 BasePermission" .-> AU
    Support -. "启动异步上报 BasePermission" .-> AU

    G -->|"Feign 店铺校验"| B
    I -->|"Feign 字典与店铺校验"| B
    P -->|Feign| G
    P -->|"Feign 出入库单"| I
    O -->|Feign| G
    O -->|"Feign 出库单"| I
    O -->|"Feign 运单"| L
    TR -->|"Feign 出入库单"| I
    TR -->|"Feign 多包裹货件"| L
    TK -->|"通用 REST（经网关）/ Feign"| GW

    G -. "GoodsListingChanged" .-> I
    I -. "SellableInventoryReportRequested" .-> SY
    SY -. "PlatformOrderReceived" .-> O
    L -. "ShipmentCompleted" .-> I
    L -. "ShipmentCompleted" .-> TR
    P -. "采购入库/退货结算事件" .-> SE
    O -. "SalesOrderReceivableRequested" .-> SE
    L -. "ShipmentFreightSettlementRequested" .-> SE
```

## 十一、文档索引

| 主题 | 文档 |
|------|------|
| 项目总览与快速开始 | [`README.md`](../README.md)、[`QUICKSTART.md`](../QUICKSTART.md)、[`PROJECT_SUMMARY.md`](../PROJECT_SUMMARY.md) |
| 阶段 2 质量与覆盖率规划 | [`phase2-quality-and-coverage-plan.md`](phase2-quality-and-coverage-plan.md) |
| 阶段 3 第 1 站基础数据规划 | [`phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md) |
| 阶段 3 第 2 站渠道库存与可售上报方案 | [`phase3-step2-channel-inventory-plan.md`](phase3-step2-channel-inventory-plan.md) |
| 阶段 3 第 3 站财务与结算详细方案 | [`phase3-step3-finance-settlement-plan.md`](phase3-step3-finance-settlement-plan.md) |
| 阶段 3 第 4 站统计中心与经营看板方案 | [`phase3-step4-stats-dashboard-plan.md`](phase3-step4-stats-dashboard-plan.md) |
| 阶段 3 第 5 站外部渠道集成中枢与 Medusa 闭环方案 | [`phase3-step5-channel-hub-plan.md`](phase3-step5-channel-hub-plan.md) |
| 演示与全链路压测模式设计 | [`demo-mode-design.md`](demo-mode-design.md) |
| 运维与排障 | [`runbook.md`](runbook.md) |
| 认证与 RBAC 权限 | [`rbac-auth-design.md`](rbac-auth-design.md) |
| 商品中心 | [`product-center-design.md`](product-center-design.md) |
| 库存 | [`inventory-module-design.md`](inventory-module-design.md) |
| 采购 | [`purchase-module-design.md`](purchase-module-design.md) |
| 订单 | [`order-module-design.md`](order-module-design.md) |
| 物流 | [`logistics-module-design.md`](logistics-module-design.md)、[`freight-template-and-buyer-info-design.md`](freight-template-and-buyer-info-design.md) |
| 结算 | [`settlement-module-design.md`](settlement-module-design.md) |
| 调拨 | [`transfer-feature-design.md`](transfer-feature-design.md)、[`transfer-feature/`](transfer-feature/)、[`transfer-ddd/transfer-domain-design.md`](transfer-ddd/transfer-domain-design.md)（[计划](transfer-ddd/01-plan-aggregate.md) / [调拨单](transfer-ddd/02-transfer-order-aggregate.md) / [履约](transfer-ddd/03-fulfillment-aggregate.md)） |
| 任务与导入导出 | [`task-module-design.md`](task-module-design.md)、[`import-export-framework-design.md`](import-export-framework-design.md) |
| 订单同步 | [`order-sync-design.md`](order-sync-design.md) |
| 契约收敛 | [`clients-module-consolidation-design.md`](clients-module-consolidation-design.md) |
| 持久化与分页 | [`persistence-design.md`](persistence-design.md)、[`postgresql-jpa-flyway-design.md`](postgresql-jpa-flyway-design.md)、[`pagination-design.md`](pagination-design.md) |
| Kafka 事件 | [`kafka-domain-event-design.md`](kafka-domain-event-design.md) |
| 监控 | [`Prometheus-Grafana.md`](Prometheus-Grafana.md)、[`observability-and-event-reliability-design.md`](observability-and-event-reliability-design.md) |
| Native 演进 | [`native-image-migration-guide.md`](native-image-migration-guide.md) |
| 前端 | [`frontend-architecture-design.md`](frontend-architecture-design.md)、[`frontend-b2-unification-plan.md`](frontend-b2-unification-plan.md)、[`frontend-two-level-menu.md`](frontend-two-level-menu.md)、[`frontend-missing-endpoints-design.md`](frontend-missing-endpoints-design.md) |

## 十二、最近变更

- **2026-12-26**：合入 **Medusa v2 独立部署与订单增量同步**（PR #131，直连 `ghcr.io/3mol/medusa-dtc-starter:latest` + `order_sync_cursor` 游标持久化）及前端 `redirect({ href })` 引发的 `preloadRoute` 无限递归 OOM 修复（PR #132）；输出 **阶段 3 · 第 5 站技术方案** [`docs/phase3-step5-channel-hub-plan.md`](phase3-step5-channel-hub-plan.md)（`waves-order-sync` 多模块按平台隔离、移除 `goods-client` Feign 实现 100% Kafka 解耦、PostgreSQL 16 `JSONB` 持久化第三方原始模型与重放 API、零修改 Medusa 对接 5 大双向能力及 5 步 PR 拆单），并刷新本路线图对齐 PR #113–#132 现状。
- **2026-12-25**：明确 **GraalVM Native Image 架构演进方向**（PR #125 / #126 / #127 / #128 / #129）：移除 `waves-settlement` 的 Apache POI 依赖并收敛导出至 `waves-task`；统一构建/运行环境至 JDK 25（字节码目标 21，Byte Buddy `1.17.8`）与容器内部端口 `8080`（Feign 默认走 Docker 服务域名 `:8080` + `DynamicFeignUrlInterceptor` 运行期覆盖）；完成 11 个核心业务服务 Native 化（镜像降 `34.1%`、稳态内存降约 `81%`、`deploy` Demo 栈全链路验收通过），实测报告与踩坑沉淀至 [`docs/native-image-migration-guide.md`](native-image-migration-guide.md)，并新增 Tag 触发的 GHCR 发布工作流。
- **2026-12-19 – 2026-12-20**：完成 **阶段 3 · 第 4 站【`waves-stats` 统计中心与 `/dashboard` 经营看板】**（PR #113–#117，12 库 `db-smoke` 与 `StatsDashboardE2ETest` 验收通过）以及 **演示与全链路压测模式（`waves-demo`）**（PR #118–#124，含 P1–P5 全链路、5 套预置场景、Chaos 幂等压测、夜间 CI 门禁与游戏化指挥台 `/demo`）。

- **2026-12-13**：更新路线图标记阶段 3 第 2 站（PR #98–#102）及近期底座加固（PR #97 `waves-logging-starter`、PR #103 PostgreSQL `max_connections=300`）全部完成，并输出阶段 3 第 3 站详细技术方案 [`docs/phase3-step3-finance-settlement-plan.md`](phase3-step3-finance-settlement-plan.md)（涵盖汇率与采购成本分摊、基于 CQRS 的移动加权平均存货成本引擎、红冲蓝减对存货价格快照的当期比例分摊与未关账重放修订、不可篡改审计与 SHA-256 哈希链、结算多币种汇兑损益/账期账龄/对账核销与 4 组报表导出及 6 步实施拆单）。
- **2026-12-06 – 2026-12-08**：完成 **阶段 3 · 第 2 站【渠道库存与平台可售数量上报】**全部 5 步落地（PR #98–#102，含默认店铺 `WAVESSHOP` 与商品/订单/拉单强制非空 `shopCode`、中央/逻辑/可售三层计算引擎与防抖重算、`waves-order-sync` 双 Profile `waves_order_sync` 库与双向可售上报闭环、网关 43 路由与 11 库 `db-smoke`、`ChannelInventoryE2ETest` 及前端三视图监控）；新增 `waves-logging-starter` 统一 HTTP 与 Kafka Listener 入口日志自动配置并纳入全仓 15 模块 JaCoCo 门禁（PR #97）；上调 `waves-postgres` `max_connections` 至 `300` 以支撑 11 个持久化微服务（PR #103）。

- **2026-12-06**：更新路线图同步阶段 3 第 1 站、全站前端 B2 统一改造与近期工程/CI 演进状态，并输出阶段 3 第 2 站详细技术方案 [`docs/phase3-step2-channel-inventory-plan.md`](phase3-step2-channel-inventory-plan.md)（涵盖 `waves-goods`/`waves-order`/`waves-order-sync` `shopCode` 维度补齐、`waves-inventory` 中央/逻辑/可售三层计算与防抖重算、`waves-order-sync` 双 Profile 持久化与双向可售上报闭环及 5 步实施拆单）。
- **2026-11-30**：完成 **阶段 3 · 第 1 站【基础数据】**全部 4 步落地（PR #86–#89，含 `waves-base` 服务化与 `clients/base-client`、4 组内置种子字典、平台多店铺 `Shop`、仓库国家/区域属性与 `shop_inventory_rule` 及 PG 空关键词查询修复）；修复 `waves-auth` 启动引导与权限上报竞态（PR #90/#91）及采购并发断言竞态；将 Docker 编排与可观测配置统一收口至 `deploy/`（PR #84）；完成 GitHub Actions Node 24 升级、差异构建去重优化及全仓 14 模块 JaCoCo 行覆盖率门禁阈值按基线上调（PR #92–#94）；同步补记全站 7 域前端 B2 统一改造完成（[`docs/frontend-b2-unification-plan.md`](frontend-b2-unification-plan.md)）。
- **2026-11-29**：标记阶段 2「质量与覆盖率」（`#71–#75` + `#81`）已完成，并输出阶段 3 第 1 站详细规划文档 [`docs/phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md)（涵盖 `waves-base` 服务化与 `clients/base-client`、数据字典与平台多店铺主数据、`waves-inventory` 仓库国家/区域属性与店铺库存上报规则 `shop_inventory_rule` 及 4 步实施拆单方案）。
- **2026-11-28**：更新阶段 3 路线图，新增「**多店铺、逻辑库存与平台可售数量上报**」优先业务主线（置于【基础数据】之后、【财务与结算】之前）：明确 `waves-base` 承载平台多店铺与上报规则配置、`waves-inventory` 承载仓库区域属性与中央/逻辑/可售库存计算引擎（支持店铺独占、共享池按比例动态重算、不开启三种模式）、`waves-goods`/`waves-order` 补齐 `shopCode`、`waves-order-sync` 扩展双向可售库存上报闭环。
- **2026-11-28**：调整路线图优先级并细化阶段 2 规划（[`docs/phase2-quality-and-coverage-plan.md`](phase2-quality-and-coverage-plan.md)）：将原阶段 1.3「运维基线」后置至阶段 4（随业务演进逐步完善），标记阶段 1 核心底座完成；优先推进阶段 2「质量与覆盖率」5 步实施计划，并明确前端测试坚持轻量 Node-only Vitest 纯单元测试路线（不做 UI/DOM 渲染测试与 Playwright）。
- **2026-11-28**：完成阶段 1.2 **可观测性与事件可靠性**（[`docs/observability-and-event-reliability-design.md`](observability-and-event-reliability-design.md)）：全 11 服务接入 OpenTelemetry/Tempo 链路追踪、`X-Trace-Id` 响应头与 Loki/Grafana Alloy 结构化日志聚合（Tempo ↔ Loki 双向关联）；交付 `waves-kafka-exporter`、Prometheus 11 条告警规则与 Grafana 双看板；实现 `waves-eventing` 统一 classpath Flyway 迁移的 Transactional Outbox、DLT 自动归档/去重/重放引擎与 `@RequireRole("ADMIN")` `/api/ops/waves-<svc>/**` 运维接口，上线仅 `ADMIN` 可见的前端 `/ops/events`「事件与死信运维」工作台，并补齐 `ShipmentCompletedConsumer` 消费幂等及 `ObservabilityEventReliabilityE2ETest`。
- **2026-11-27**：完成阶段 1.1 **全链路认证与 RBAC 权限体系**（阶段 A/B/C，[`docs/rbac-auth-design.md`](rbac-auth-design.md)）：新建 `waves-auth`（`:8092`）与 Redis 会话底座、实现 `BasePermission` 自动扫描上报与全服务默认拒绝拦截、补齐网关 Cookie/CSRF/Bearer 鉴权与 `waves-task`/Feign 内部签名透传，并上线前端登录页、权限守卫、`/system/users` 与 `/system/roles` IAM 管理后台及 `AuthRbacE2ETest`。
- **2026-11-27**：完成阶段 0 第 1–4 步全部收尾事项（#60–#63）：新增运维与排障单一事实源 [`docs/runbook.md`](runbook.md)，修正 `docker-compose.yml` 过时注释，同步 `README.md` / `QUICKSTART.md` / `PROJECT_SUMMARY.md` / `.agents/rules/` / `AGENTS.md` 并清理已退役 `.sh` 测试脚本指引，阶段 0 出口标准达成。
- **2026-11-26**：更新路线图阶段 3 规划，新增【基础数据】（数据字典设计拟启用 `waves-base`、仓库新增 ISO 3166-1 二字国家编码）与【财务】（采购单与采购成本、仓库存货成本计算）路线项及模块衔接关系。
- **2026-11-21**：优化并更新 [`README.md`](../README.md) 与本路线图，对齐 11 月中下旬全部架构与功能演进。
- **2026-11-20**：调拨计划与调拨履约前端全套页面与 B2 风格落地，补全 `/stats` 与服务端状态筛选，修复调拨单契约与流水 JPA 映射（PR #52）。
- **2026-11-18 – 2026-11-19**：声明式导入/导出框架 Phase A、两步式导入预检查一体化、行级进度/重导与前端任务中心 + Storybook 调试台落地，网关路由迁移至 YAML 维护（PR #47 / #49 / #50 / #51；Phase B 外部化单独立 Issue #48）。
- **2026-11-17 – 2026-11-18**：调拨域 DDD 三聚合改造（`TransferPlan` / `TransferOrder` / `TransferFulfillment` + 10 类域内事件）设计并分三步全部落地（#41–#46）。
- **2026-11-12 – 2026-11-13**：完成 2026-11-12 全仓 7 维度审计的全部 21 项修复（#10–#30，PR #32–#40）：涵盖 P0 订单/库存/采购核心 bug、P1 Kafka 发布可观测与消费重试/DLT/Task 恢复、P2 `GlobalExceptionHandler` 下沉与 `unwrapOrThrow` 统一、单据原子化与锁语义、compose 与 CI 模块单一事实源加固、4 client 契约测试与网关 E2E、前端工程卫生与文档重写纠偏。
- **2026-11-03**：上线 CI 差异测试（PR #9），修复 `clients/` 迁移后的构建路径（PR #7），重写路线图（PR #8）。
- **2026-11-02**：`waves-*-client` 收敛到 `clients/` 聚合目录（PR #4）；接入 Gitflow CI（PR #5）；README / QUICKSTART / PROJECT_SUMMARY 对齐（PR #1 / #3）。
