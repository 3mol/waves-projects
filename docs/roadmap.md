# Waves 产品路线图

> 最后更新：2026-11-29
>
> 当前原则：**先稳定，再生产化，夯实质量门禁后推进业务增量，运维基线随业务演进逐步完善**。全仓 21 项审计缺陷（#10–#30）、阶段 0 收尾及阶段 1 核心底座（1.1 鉴权与 RBAC 权限体系 + 1.2 可观测性与事件可靠性）均已落地；原阶段 1.3 **运维基线**已后置至阶段 4，在实现业务增量的过程中按需逐步完善。阶段 2 **质量与覆盖率**（`#71–#75` 与并发幂等补强 `#81`）已全部落地；下一步正式推进 **阶段 3 · 第 1 站【基础数据】**（详见 [`docs/phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md)），随后打通多店铺逻辑库存与平台可售数量上报、财务成本核算及平台延展。

## 一、当前状态

### 可运行服务

| 服务 | 端口 | 业务域 | 状态 |
|------|------|--------|------|
| `waves-gateway` | 8080 | API 网关 | 已实现（YAML 维护，41 条路由 + 全局 Redis 会话校验与签名透传 + `X-Trace-Id` 透传） |
| `waves-goods` | 8081 | 商品中心 | 已实现 |
| `waves-order` | 8082 | 销售订单 / 履约 / 包裹 | 已实现 |
| `waves-settlement` | 8083 | 结算 | 已实现 |
| `waves-base` | 8084 | 基础共享库（无启动类） | 占位（阶段 3 拟启用为基础数据/数据字典与多店铺主数据服务，网关已预留 `/api/base/**`） |
| `waves-purchase` | 8085 | 采购 | 已实现 |
| `waves-inventory` | 8086 | 库存 | 已实现（四量库存：可用/锁定/在途/不可用） |
| `waves-transfer` | 8087 | 调拨 | 已实现（DDD 三聚合改造完成：计划/调拨单/履约单） |
| `waves-logistics` | 8088 | 物流 | 已实现 |
| `waves-order-sync` | 8090 | 平台订单同步 | 已实现（Mock + Amazon 占位） |
| `waves-task` | 8091 | 异步任务 / 导入导出 | 已实现（声明式导入/导出框架 Phase A + 预检查一体化） |
| `waves-auth` | 8092 | 认证与 RBAC 权限中心 | 已实现（单 Token + Redis 会话/踢下线、`BasePermission` 自动上报、用户/角色管理） |

### 已打通的能力

- **六条主链路**：采购入库/退货、销售履约、调拨三聚合（计划额度 → 调拨单 → 履约装箱交运签收）、结算、平台订单同步、声明式导入/导出与异步任务。
- **领域事件（6 投产 + 1 预留 + 10 域内）**：
  - 跨服务已投产（6 类）：`PlatformOrderReceived`（order-sync → order）、`ShipmentCompleted`（logistics → inventory / transfer）、`SalesOrderReceivableRequested`（order → settlement）、`PurchaseInboundSettlementRequested`（purchase → settlement）、`PurchaseReturnSettlementRequested`（purchase → settlement）、`ShipmentFreightSettlementRequested`（logistics → settlement）。
  - 跨服务预留（1 类）：`TransferCompleted`（transfer 生产，预留给未来财务成本核算与统计模块消费）。
  - 调拨域内聚合协作（10 类）：`TransferOrderConfirmed`、`TransferOrderCancelled`、`TransferPlanCancelled` 以及 7 类 `TransferFulfillment*` 事件，通过 Kafka 异步推进聚合状态，避免跨聚合事务双写。
  - 事件可靠性与可观测性：`X-Trace-Id` 网关/Servlet 响应头 + OpenTelemetry/Tempo 链路追踪 + Loki/Grafana Alloy 结构化日志聚合（Tempo ↔ Loki 双向串联）+ Prometheus 11 条告警规则/Grafana 双看板 + `waves-kafka-exporter` Lag 监控；4 个持久化 Producer 服务启用 Transactional Outbox（单业务事务原子落库 + `afterCommit` 异步排空/退避重试）；4 个持久化 Consumer 服务启用统一 `dead_letter_event` 归档、`/api/ops/waves-<svc>/**` 管理员重试/重放接口及前端 `/ops/events` 运维面板（含 `ShipmentCompletedConsumer` 幂等加固）；`outbox_event` / `dead_letter_event` DDL 统一收敛在 `waves-eventing` classpath 按独立 Flyway 历史表自动迁移。
- **认证与 RBAC 鉴权**：独立 `waves-auth`（`:8092`）+ Redis（`waves-redis`）实现单 Opaque Token 会话（滑动续期、防爆破锁定、在线会话查询与毫秒级踢下线）；网关统一鉴权并 HMAC 签名注入 `X-Waves-Auth-Context`，全服务默认闭环校验 Controller 声明的 `BasePermission` 权限并启动异步上报聚合动态权限树；前端已落地 `/login`、`/403`、菜单/按钮级 `<PermissionGate>` 守卫以及 `/system/users` & `/system/roles` IAM 管理台。
- **持久化与基础设施**：默认 `in-memory`；`db` profile = PostgreSQL 16 + Spring Data JPA + Flyway（9 个持久化服务独立 database）+ Redis 7（会话与授权缓存），`docker compose` 默认以 `db` 启动且已加固 `service_healthy` 依赖、重启策略与内存上限；单据创建原子化与 DB 行锁/乐观锁映射已加固。
- **架构与契约一致性**：`GlobalExceptionHandler` 自动配置下沉至 `waves-common`；Feign 契约统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义；4 个 `clients/*-client` 均已补齐契约测试。
- **前端工程**：覆盖 7 个业务域 + 任务中心 + 系统权限管理（`/system/users` & `/system/roles`）+ 事件与死信运维（`/ops/events`），独立 pnpm 工程经网关访问后端；调拨计划/调拨单/履约单全套页面与 B2 风格、服务端状态筛选 + `/stats` 接口已落地；SKU 导入/导出已对接任务中心与在线表格预检查；已引入 Vitest 轻量单测基线与 Storybook 8 调试台，CI 已接入 lint / typecheck / test / build。
- **CI 与监控**：PR/push 触发基于 `.github/scripts/affected-modules.py` 的差异测试（模块清单单一事实源）与 JaCoCo 覆盖率汇总；Actuator + Prometheus + Tempo + Loki/Alloy + Kafka Exporter + Grafana 已内置 compose。

### 当前限制

- 默认 `in-memory`，重启即丢数据；生产使用必须切 `db`（`Transactional Outbox` 与 `DLT` 数据库归档仅在 `db` profile 激活）。
- 开发默认内置 `WAVES_AUTH_INTERNAL_SECRET` 示例密钥，生产部署时需通过环境变量覆盖（不入库）。
- 已有全链路 OpenTelemetry/Tempo、Loki/Grafana Alloy 日志检索与 Prometheus Alert Rules，暂未配置 Alertmanager 外部告警通知渠道（邮件/Webhook/企微/Slack 等按需补齐）。
- E2E（`waves-test` 11 组集成测试）与 `db` profile 冒烟已通过 `.github/workflows/e2e.yml` 接入 nightly 与手动 `workflow_dispatch`，但暂未作为每个 PR 的阻断门禁（仅在夜间/手动全栈运行）。
- 单测覆盖仍不均衡：`waves-goods`、`waves-logistics`、`waves-purchase`、`waves-inventory`、`waves-auth`、`waves-order-sync` 核心 Service 单测仍偏薄；JaCoCo 仅接入 5 个模块（`auth` / `order-sync` / `settlement` / `task` / `transfer`）且无覆盖率门禁；前端 Vitest 纯单元测试仍有 4 个 Schema（`auth` / `inventory` / `task` / `transfer`）及部分工具/API 封装待补齐。
- 声明式导入/导出框架当前仅试点 `goods.sku`，配置外部化（#48）尚未落地；`waves-task` 文件存储默认落本地磁盘，未支持多实例共享对象存储。
- 无服务发现/配置中心；跨服务一致性依赖事件最终一致，没有分布式事务。
- `/ops/events`「事件与死信运维」当前在前端静态维护服务与 Topic 清单（`waves-frontend/src/lib/schemas/ops.ts` 中的 `DLT_OPS_SERVICES` / `OUTBOX_OPS_SERVICES`），后续需优化为后端接口动态查询。

## 二、当前判断

1. **核心生产底座已就绪**：阶段 0 稳态收口、阶段 1.1 鉴权与 RBAC、阶段 1.2 可观测性与事件可靠性均已闭环，核心安全与可观测能力不再裸奔。
2. **质量与覆盖率先行（阶段 2）**：在开启阶段 3 大规模业务增量前，先统一全仓 JaCoCo 覆盖率门禁、补厚薄弱后端服务单测与并发/幂等测试，并补齐前端轻量纯单元测试（无须 UI/DOM 渲染测试或 Playwright），用低维护成本守住回归底线。
3. **业务增量渐进推进（阶段 3）**：优先落地【基础数据】（数据字典、仓库国家/区域、多店铺与规则配置）并打通【渠道库存与平台上报】（中央库存、逻辑库存拆分与平台可售数量上报），再推进【财务】采购/存货成本核算与【平台延展】（导入导出扩域、`waves-stats`、真实平台对接）。
4. **运维基线后置随业务演进（阶段 4）**：原阶段 1.3 运维基线（K8s 探针、网关限流、S3/MinIO 对象存储、`/ops/events` 动态元数据、按需 Nacos）不阻塞近期质量与业务迭代，放在阶段 3 之后，在实现业务的过程中按实际部署需求逐步完善。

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

## 六、阶段 3：业务增量与平台延展（进行中 · 当前推进第 1 站）

> 前置：阶段 2 质量与覆盖率门禁已落地。推进顺序：**【基础数据】→【渠道库存与平台可售数量上报】→【财务与结算】→【平台延展与新业务域】**。

### 1. 基础数据（第 1 站，详细规划见 [`docs/phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md)）

- **【基础数据】数据字典设计**（拟启用 `waves-base`，端口 8084，网关已预留 `/api/base/**`）：建设跨服务共享的基础数据字典服务，统一管理国家/地区二字码、仓库区域、币种、费用/成本项类型、物流属性等字典定义与编码校验；提供标准查询契约与前端下拉/校验数据源，并与声明式导入/导出框架 `@SheetField` 的 `DICT` 数据源衔接（具体表结构、缓存与同步策略在独立设计文档中明确）。
- **【基础数据】仓库新增国家与区域属性**（`waves-inventory`）：在 `Warehouse` 实体、仓库 API 契约及前端仓库表单中新增 ISO 3166-1 alpha-2 二字国家编码（`CHAR(2)`）及仓库区域/仓组属性，与数据字典联动校验，并与既有买家/收货人及运单 `destinationCountry` 口径对齐；支撑海外仓国别标识、按仓库区域筛选可售库存上报范围、调拨目的国自动推导，以及按仓库/国别维度的财务存货成本核算。
- **【基础数据】平台多店铺主数据**（`waves-base`）：在既有 `SalesPlatform` 枚举基础上建立 **平台 → 多店铺（1:N）** 主数据模型（`shopCode`、所属 `salesPlatform`、站点国别、启用状态及平台凭证/对接配置占位），供商品刊登、拉单、销售订单、库存与统计多域共用。
- **【库存策略】店铺库存与可售上报规则配置**（`waves-inventory`）：遵循「单域策略归属对应子系统」原则，在 `waves-inventory` 中承载 `shop_inventory_rule`（关联 `shopCode`），维护逻辑库存开关与模式（**店铺独占 / 按比例分配共享池 / 不开启**）、可售数量上报来源（物理/中央库存 vs 店铺逻辑库存）、仓库区域过滤及安全库存缓冲。

### 2. 渠道库存与平台可售数量上报（优先主线）

> 目标：打通「多店铺配置 → 中央库存聚合 → 逻辑库存动态拆分 → 平台侧可售数量上报」闭环。核心口径定义：
> - **中央库存**：SKU 在所有仓库（或按规则限定仓库区域）的可用库存总和。
> - **逻辑库存**：在中央库存基础上按规则拆分后的渠道库存，支持三种模式：**店铺独占**、**按比例分配共享池（入库、出库等变动操作触发动态重算）**、**不开启**。
> - **可售库存**：实际上报到销售平台的销售数量，按店铺规则可取自中央库存（含区域过滤）或店铺逻辑库存。

- **商品刊登与订单补齐店铺维度**（`waves-goods`、`waves-order-sync`、`waves-order`）：在 `Goods`（商品刊登）中补齐 `shopCode`（建立 `(shopCode, platformSku) → skuCode` 映射，支持同一内部 SKU 在同平台多个店铺分别刊登并独立上报）；在 `PlatformOrder` 与 `SalesOrder` 中透传 `shopCode`，支撑按店铺维度回溯库存扣减与渠道统计。
- **中央库存与逻辑库存引擎**（`waves-inventory`）：
  - 基于既有 Transactional Outbox 补齐物理库存可用量变动领域事件（如 `InventoryAvailableChanged`），作为逻辑库存重算与可售数上报的统一触发源；
  - 建设 **中央库存** 聚合视图（按 SKU 汇总全仓或按仓库区域汇总 `availableQty`）；
  - 建设 **逻辑库存** 拆分引擎，维护 `(skuCode, shopCode)` 渠道可用量与分配规则：优先扣减**店铺独占**配额，剩余中央库存进入**共享池按比例拆分**（明确取整/余数规则防超卖），**不开启**模式直通跳过；任何入库、出库（含锁库/释放/确认出库/盘点）均触发单 SKU 维度的防乱序动态重算。
- **可售库存计算与平台侧上报闭环**（`waves-inventory` 计算 + `waves-order-sync` 双向扩展）：
  - 在 `waves-inventory` 中按 `(shopCode, platformSku)` 结合本域 `shop_inventory_rule` 与 `waves-base` 店铺主数据计算**可售库存**，引入防抖合并（debounce/coalesce）与变化量判定，避免高频出入库引发上报风暴；
  - 扩展 `waves-order-sync` 为渠道双向同步服务（拉单 + 推库存），抽象 `InventoryReporter` 上报端口（沿用 Mock + Amazon 占位模式，先落地 Mock 上报回执与上报流水台账，后续平滑接入真实平台 API），补齐全量/单 SKU 人工对账重推，失败进入既有 DLT 与 `/ops/events` 运维面板。

### 3. 财务与结算

- **【财务】采购单与采购成本**（`waves-purchase`）：在现有采购单价与总金额（`unitPrice` / `totalAmount`）基础上，补齐采购成本构成与核算口径（覆盖货款、附加费用如运费/税费/杂费分摊及币种等维度），打通采购单 → 收货单 → 采购入库的单位采购成本传递链路，并与 `waves-settlement` 供应商应付结算口径衔接（具体费用分摊规则、含税/未税及汇率细节留待详细设计文档）。
- **【财务】仓库存货成本计算**（`waves-inventory`）：依赖采购成本口径与仓库基础属性，按 `(warehouseCode, skuCode)` 维度建立仓库存货成本台账与成本变动流水；串联采购入库成本、仓间调拨成本结转（衔接 `waves-transfer` / `waves-logistics` 头程运费与既有 `TransferCompleted` 预留事件）、销售出库及采购退货成本结转、盘点调整等全链路场景（具体计价方法如移动加权平均/月末加权/FIFO 与重算关账策略留待详细设计文档）。
- **结算增强**（`waves-settlement`）：对账单、账期管理、结算报表导出。

### 4. 平台延展与新业务域

- **导入/导出框架演进**：推进 Phase B 映射配置外部化（#48：`ImportBinding` 落库 + 管理页）；将声明式模板与批量预检查扩展至库存、采购、调拨配额导入等高频业务域。
- **前端体验统一**：将调拨域落地的 B2 设计体系与服务端筛选四件套（stats / status 筛选 / DocRef）逐步推广至其余 6 个业务域。
- **`waves-stats` + 首页看板**（端口 8089 预留）：消费 `PlatformOrderReceived`、`ShipmentCompleted`、`SalesOrderReceivableRequested`、`TransferCompleted`、采购入库/退货等既有事件，构建 SKU 销量、平台业绩、履约时效看板（规划 `/api/stats/*`）。
- **真实平台同步**：接入 Amazon SP-API 或 Shopify，替换 `waves-order-sync` 占位拉单与可售库存上报适配器，补齐限流、游标断点与去重。

## 七、阶段 4：运维基线与部署加固（后置，随业务演进逐步完善）

> 原阶段 1.3 后置至此：不阻塞阶段 2 质量建设与阶段 3 业务增量，在业务开发与实际部署过程中按需分批完善。

- 完善 Kubernetes/容器化 `readiness` / `liveness` 探针、优雅停机、网关限流。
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
    GW["waves-gateway :8080<br/>统一入口（41 条 YAML 路由 + Redis 鉴权）"]

    subgraph AuthInfra["认证与会话"]
        AU["waves-auth :8092<br/>登录 / IAM / 动态权限树"]
        RD["waves-redis :6379<br/>会话与授权缓存"]
        AU --- RD
    end

    subgraph Core["核心业务域"]
        G["waves-goods :8081<br/>商品中心"]
        I["waves-inventory :8086<br/>库存四量 + 出入库"]
        P["waves-purchase :8085<br/>采购 / 收货 / 退货"]
        O["waves-order :8082<br/>销售订单 / 履约 / 包裹"]
        TR["waves-transfer :8087<br/>调拨（计划/单/履约三聚合）"]
        L["waves-logistics :8088<br/>物流 / 运费 / 多包裹"]
    end

    subgraph Support["支撑与异步域"]
        SE["waves-settlement :8083<br/>结算与收付款"]
        SY["waves-order-sync :8090<br/>外部平台拉单"]
        TK["waves-task :8091<br/>异步任务 / 导入导出"]
    end

    GW -->|"Cookie / Bearer 校验"| RD
    GW --> AuthInfra
    GW --> Core
    GW --> Support
    Core -. "启动异步上报 BasePermission" .-> AU
    Support -. "启动异步上报 BasePermission" .-> AU

    P -->|Feign| G
    P -->|"Feign 出入库单"| I
    O -->|Feign| G
    O -->|"Feign 出库单"| I
    O -->|"Feign 运单"| L
    TR -->|"Feign 出入库单"| I
    TR -->|"Feign 多包裹货件"| L
    TK -->|"通用 REST（经网关）/ Feign"| GW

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
| 前端 | [`frontend-architecture-design.md`](frontend-architecture-design.md)、[`frontend-two-level-menu.md`](frontend-two-level-menu.md)、[`frontend-missing-endpoints-design.md`](frontend-missing-endpoints-design.md) |

## 十二、最近变更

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
