# 演示与链路测试模式（`waves-demo`）详细设计方案

> **文档状态**：设计规划（暂未实施业务代码）  
> **目标分支**：`docker_demo_mode`  
> **涉及服务**：新增 `waves-demo`（端口 `8093`）、`deploy/docker-compose.demo.yml` 叠加编排、`scripts/demo-reset.sh` 硬重置脚本及前端 `/demo` 控制台。**10 个核心业务/基础/认证/任务服务代码零改动**。

---

## 1. 目标与定位

- **核心用途**：自动化全链路压测与位点体检。让销售、采购、调拨、物流、结算、库存及任务导入导出在演示环境下长期持续运转，暴露各环节的**卡点、报错、积压、锁冲突（`9001`）与数据不一致**。
- **架构形态**：
  - 新建独立服务 `waves-demo`（Kotlin + Spring Boot 3.4.2，端口 **`8093`**，无数据库/Redis 依赖，不挂业务数据卷，仅通过网关 `/api/*` 与业务交互）。
  - **仅保留硬重置**（`scripts/demo-reset.sh`，执行 `down -v && up -d`）：不做软重置、不连 Postgres/Redis、不引入额外重置组件或 Kafka 广播通知，保持演示模式简单彻底、零残留。
  - 使用独立 Compose 叠加文件 **`deploy/docker-compose.demo.yml`** 启动（不使用纯 `--profile demo`，原因见 8.1）：
    ```bash
    docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.demo.yml up -d
    ```
- **设计原则**：
  1. 角色业务操作**一律经网关 `/api/*` 调用**（自写 HTTP 客户端，不复用 `clients/*` Feign 契约），完整覆盖网关路由、认证鉴权与请求头透传。
  2. **任何业务服务都不感知演示重置**：不连库、不留重置端点、不预埋“自杀开关”，彻底与生产隔离。
  3. 严守单据驱动库存与 DDD 聚合边界，模块间只通过单据编码关联。
  4. 角色操作、卡点与控制变更全部结构化记录，可按角色、单据、运行批次与 `traceId` 回放。

---

## 2. 总体架构

```mermaid
flowchart LR
    UI["waves-frontend /demo 控制台"] --> GW["waves-gateway :8080"]
    GW --> DEMO["waves-demo :8093"]
    subgraph demo["waves-demo 内部组件"]
        SEED["Seeder 幂等初始化"]
        ENG["Role Engine 角色引擎 + 本地领取锁"]
        CLI["RoleHttpClient (自动续期 + W3C baggage)"]
        TRK["Tracker 单据时间线 / 卡点检测"]
        CTL["Control API 参数热更新 / 场景 / 报告"]
        LOG["Action RingBuffer + 结构化 JSON 日志"]
        MET["Micrometer Metrics"]
    end
    SEED --> CLI
    ENG --> CLI
    TRK --> CLI
    CLI --> GW
    GW --> SVC["12 个后端服务\n(零重置代码 / 无自杀开关)"]
    OS["waves-order-sync :8090\nMock 下单器"] --> K["Kafka"]
    CTL -.控制 Mock /api/sync/mock.-> GW
    MET --> PROM["Prometheus :9090"]
    LOG --> ALLOY["Alloy -> Loki"]
    PROM --> GRAF["Grafana 演示看板"]
    ALLOY --> GRAF
```

| 组件 | 职责 |
|---|---|
| `Seeder` | 启动或重置完成后幂等初始化 RBAC 演示角色/账号、基础主数据、商品上架与 `WAVESSHOP` 绑定、店铺库存规则、初始库存、供应商、物流渠道与运费模板 |
| `Role Engine` | 管理每个角色的轮询任务、弹性工人池、本地领取锁（In-flight Claim）、耗时采样、班次控制与错误/取消注入 |
| `RoleHttpClient` | 自写 HTTP 客户端（基于 Spring `RestClient` 或 `WebClient`），统一走网关 `/api/*`，支持 `401` 自动重登续期、携带 `traceparent` 与 W3C `baggage` |
| `Tracker` | 按单据编码记录各状态进入时间，区分 `human` 段与 `system` 段；检测超时卡点与数据守恒 |
| `Control API` | 暴露 `/api/demo/**` 给前端控制台与自动化脚本：启停、参数热更新、场景切换/导入导出、报告与时间线查询 |
| `Action RingBuffer` | 内存保留最近 N 条（默认 10,000 条）动作日志，支撑无 Grafana 时的快速排障 |
| `Metrics` | 暴露 Micrometer 指标至 `/actuator/prometheus`，供 Prometheus 抓取并在 Grafana 展示 |

---

## 3. 已核查的关键修正（相对初稿）

| 修正项 | 原初稿假设 | 核查事实与最终设计 |
|---|---|---|
| 服务端口 | `waves-demo` 暂定 `8092` | `waves-auth` 已占用 `8092`；**`waves-demo` 改用 `8093`** |
| 错误码分区 | 新开 `8xxx` | `8001`–`8015` 已被 `waves-auth` / IAM 占用，`9001` 为并发冲突，`9101`–`9109` 已被 `waves-base` 占用；**`waves-demo` 使用 `9200`–`9299`（`92xx`）** |
| 重置方式 | 曾讨论 Kafka 广播软重置与外部清库软重置 | **简化为仅硬重置（`scripts/demo-reset.sh`，`down -v && up -d`）**；不做软重置与排空逻辑，`waves-demo` 不连数据库/Redis/数据卷，业务服务零改动 |
| Compose 编排 | `--profile demo` | Docker Compose `profiles` 无法向非 profile 的现有服务注入环境变量；**改用叠加文件 `deploy/docker-compose.demo.yml`** |
| 服务总数 | “10 个业务服务 + auth” | 当前 compose 共 **12 个后端可运行服务**（含 `waves-base:8084`、`waves-auth:8092`、`waves-gateway:8080` 及 9 个业务/任务服务） |
| 调拨链路环节 | 仅列到 `TransferFulfillment` | 补全漏掉的多包裹发运聚合 **`MultiPackageShipment`**（`/api/multi-package-shipment`） |
| 月结关账位置 | 归入财务角色（易误以为在 `settlement`） | 实际位于 `waves-inventory`：`POST /api/inventory/cost/periods/{periodKey}/close` |
| `waves-auth` 演示账号 | 考虑改 Flyway 种子 | `AuthBootstrapInitializer` 已自动引导 `admin`；**由 `Seeder` 用 `admin` 登录后调 `/api/iam/roles` 与 `/api/iam/users` 幂等创建**，不改 `waves-auth` 迁移 |
| `baggage` 写 MDC | 拟改 `waves-logging-starter` 代码 | `WavesGatewayAuthFilter` 仅剥离伪造 `X-Waves-*` 头，天然透传 `baggage`；**通过 Spring Boot 3.4 / Micrometer Tracing 配置即可自动写入 MDC**，无需改日志组件代码 |
| 并发防重与会话保活 | 未说明 | 新增**本地领取锁**（`capacity > 1` 防重复抢单）与 **`401` 自动重登续期** |
| 一致性保障 | 曾拟做事件围栏或排空后清库 | 硬重置直接重建容器与数据卷，天然干净彻底、无残留事件/缓存/假 DLT，无需额外一致性机制 |

---

## 4. 角色、操作时间与短板模型

### 4.1 每个角色的可配置参数

| 参数 | 类型 / 说明 | 模拟的系统短板 |
|---|---|---|
| `enabled` | `Boolean`，单独启停该角色 | 模拟某环节停摆 / 故障 |
| `thinkTime` | 分布类型（`FIXED` / `UNIFORM` / `LOGNORMAL`）+ `p50Ms` / `p95Ms` | 人工处理慢、尾延迟高 |
| `capacity` | `Int >= 0`，并发工人线程/协程数 | 人手不足导致队列积压 |
| `pollIntervalMs` | `Long > 0`，待办列表轮询间隔 | 响应不及时、波峰脉冲 |
| `batchSize` | `Int >= 1`，单次轮询拉取待办条数 | 批量吞吐受限 |
| `shift` | 可选 `{ enabled, startHour, endHour, timezone }` | 夜间积压、早高峰冲击 |
| `errorRate` | `0.0..1.0`，触发异常/驳回分支的概率 | 异常流覆盖 |
| `cancelRate` | `0.0..1.0`，执行取消分支的概率 | 逆向取消流覆盖 |
| `claimEnabled` | `Boolean`（默认 `true`），本地领取锁开关 | `chaos` 场景关闭以压测后端 `9001` 乐观锁 |
| `extra` | 角色特有参数（如采购补货阈值、承运商异常率、部分收货率） | 业务策略参数化 |
| 全局 `timeScale` | `Double > 0`，所有 `thinkTime` 与 `pollIntervalMs` 的统一系数（如 `0.1` 为 10 倍速） | 加速跑完长周期链路 |

### 4.2 排队模型与本地领取锁

- **排队传导**：买家（`waves-order-sync`）下单速率与各角色处理速率（`capacity / avgThinkTime`）构成串联排队网络。将任一角色 `capacity` 压低或 `thinkTime` 拉高，即可观测下游饿死、上游积压以及重试/锁冲突是否异常放大。
- **本地领取锁（In-flight Claim）**：
  - 同一角色 `capacity > 1` 时，多个工人可能轮询到同一批待办单据。
  - 通过内存 `ConcurrentHashMap<String, ClaimInfo>` 按 `(docType, docCode)` 抢占；动作完成（或失败退避）后释放。
  - 仅在 `chaos` 场景允许显式关闭 `claimEnabled=false`，故意触发并发抢单以压测服务端行锁和 `@Version` 乐观锁（`9001`）。
- **单据退避（Backoff）**：若某单据连续多次因业务前置条件未就绪或 `9001` 失败，按指数退避延后重试，避免死循环打爆网关与日志。

### 4.3 认证与权限隔离

- **独立演示账号**：每个角色使用独立的演示账号（如 `demo_order_reviewer`、`demo_picker`、`demo_carrier` 等），仅授予对应域的最小权限集合。
- **权限自检**：权限缺失或越权时网关直接返回 `403`，顺带验证 `waves-auth` RBAC 策略正确性。
- **会话自动续期**：长时浸泡测试下 Redis Session 可能到期。`RoleHttpClient` 遇到 `401` 时，自动加锁重新调用 `POST /api/auth/login` 刷新 Token 并重试原请求一次；续期本身记 `CONTROL` 日志。
- **`waves-demo` 自身权限**：接入 `PermissionReporter` 向 `waves-auth` 上报 `demo:view`（只读状态/日志/报告）与 `demo:operate`（启停/调参/场景/重置）。

---

## 5. 全链路角色与已核实 API 映射

> 以下接口均已按现有 Controller `@RequestMapping` 核对；实施 P1/P2 时再逐个核对请求体 DTO 与必填字段。

### 5.1 销售主链路（P1）

| 角色 | 负责流转 | 查询待办（GET） | 执行动作 |
|---|---|---|---|
| 平台买家 | 周期生成平台订单 | `waves-order-sync` 内部 `PlatformSkuPoolLoader` 拉在售 SKU | 由 `waves-order-sync` Mock 下单器发布 `PlatformOrderReceived`（`waves-demo` 仅控制其参数） |
| 审单员 (`order_reviewer`) | `SalesOrder`: `PENDING → CONFIRMED`（或 `CANCELLED`） | `GET /api/sales-order`（按状态分页） | `PUT /api/sales-order/code/{code}/confirm`、`PUT .../cancel` |
| 拣货员 (`picker`) | 创建并拣货 `FulfillmentOrder` | `GET /api/sales-order`（`CONFIRMED`）、`GET /api/fulfillment-order` | `POST /api/fulfillment-order`、`PUT /api/fulfillment-order/code/{code}/pick`、`PUT .../cancel` |
| 打包/交接员 (`packer`) | `Package`: `CREATED → PACKED → HANDED_OVER` | `GET /api/fulfillment-order`、`GET /api/package` | `POST /api/package`、`PUT .../weigh`、`PUT .../pack`、`PUT .../handover` |
| 出库员 (`outbound_clerk`) | `OutboundOrder`: `PROCESSING → CONFIRMED` | `GET /api/outbound-order` | `PUT /api/outbound-order/code/{code}/confirm`（可按比例走 `confirm-partial` 或 `cancel`） |
| 承运商 (`carrier`) | `Shipment`: `CREATED → LABEL_PRINTED → PICKED_UP → ... → COMPLETED`（可注入 `EXCEPTION`） | `GET /api/shipment` | `PUT .../print-label`、`PUT .../pick-up`、`POST .../event`、`PUT .../complete`、`PUT .../exception` |

### 5.2 采购、调拨、财务与任务链路（P2）

| 角色 | 负责流转 | 查询待办（GET） | 执行动作 |
|---|---|---|---|
| 采购员 (`buyer`) | 低库存触发补货；可选退货与采购费用 | `GET /api/inventory`、`GET /api/purchase-order` | `POST /api/purchase-order`、`PUT .../submit`；可选 `POST /api/purchase-return`、`submit` 及 `/api/purchase-cost/charges|adjustments` |
| 供应商 (`supplier`) | `PurchaseOrder`: `SUBMITTED → CONFIRMED → SHIPPED` | `GET /api/purchase-order` | `PUT /api/purchase-order/code/{code}/confirm`、`PUT .../ship` |
| 收货员 (`receiver`) | `ReceiveOrder` 与 `InboundOrder` 确认（支持部分收货 `PARTIAL_RECEIVED`） | `GET /api/receive-order`、`GET /api/inbound-order` | `POST /api/receive-order`、`PUT .../confirm`；`PUT /api/inbound-order/code/{code}/confirm` |
| 调拨计划员 (`transfer_planner`) | 仓间库存不均时发起调拨计划与调拨单 | `GET /api/inventory`、`GET /api/transfer-plan`、`GET /api/transfer-order` | `POST /api/transfer-plan`、`PUT .../submit`、`PUT .../finish`；`POST /api/transfer-order`、`PUT .../confirm` |
| 调拨仓/干线 (`transfer_ops`) | `TransferFulfillment` 组波、装箱、量测、发运 + **`MultiPackageShipment`** 派送签收 | `GET /api/transfer-fulfillment`、`GET /api/multi-package-shipment` | `POST /api/transfer-fulfillment`、`POST .../members`、`PUT .../dispatch-to-warehouse`、`POST .../boxes`、`PUT .../boxes/{boxCode}/measurements`、`PUT .../complete-packing`、`POST .../dispatch`；`PUT /api/multi-package-shipment/code/{code}/dispatch`、`PUT .../deliver-box` |
| 财务 (`finance`) | `SettlementOrder` 确认/对账/关单、`ReconciliationStatement`、`Payment`；月结关账（位于库存服务） | `GET /api/settlement-order`、`GET /api/reconciliation-statement`、`GET /api/inventory/cost/periods` | `PUT /api/settlement-order/code/{code}/confirm`、`reconcile`、`close`；`/api/reconciliation-statement`（`POST`、`send`、`feedback`、`discrepancies/{code}/resolve`、`confirm`）；`POST /api/payment`；`POST /api/inventory/cost/periods/{periodKey}/close` |
| 任务中心用户 (`task_user`，可选) | 定期触发导入/导出与状态校验 | `GET /api/task`、`GET /api/task/template` | `POST /api/task/import`、`POST /api/task/export` |

### 5.3 Seeder 初始化顺序（幂等）

为保证演示商品能被 `waves-order-sync` 的 `PlatformSkuPoolLoader` 拉取、订单扣减能找到仓库与库存，Seeder 按以下顺序执行（每步先查是否存在再创建）：

1. **认证与角色**：使用引导账号 `admin` 登录，经 `POST /api/iam/roles` 与 `POST /api/iam/users` 创建演示角色和演示账号，并绑定最小权限。
2. **基础主数据确认**：确认 `waves-base` 内置店铺 **`WAVESSHOP`**、币种汇率及字典已就绪（由 `V2`/`V3`/`V4` 种子提供）。
3. **主数据准备**：创建仓库（如主仓 + 备仓以支持调拨）、供应商、物流渠道与运费模板。
4. **商品与渠道绑定**：创建分类、SPU、SKU（单品与可选组合装）、Goods；将 Goods **绑定至 `WAVESSHOP` 并置为 `ON_SALE`**；配置 `PUT /api/inventory/shop-sku-rules/{shopCode}/{skuCode}`。
5. **初始库存**：通过 `POST /api/inbound-order` + `confirm` 注入期初可用库存（严守“库存只经入/出库单变更”原则，避免破坏流水守恒）。
6. **释放开关**：待上述全部就绪后，调用 `waves-order-sync` 运行时控制接口开启 Mock 下单，并启动各角色引擎。

---

## 6. 位点测试、守恒断言与角色行为日志

### 6.1 卡点检测与守恒断言

每张单据（按编码）在 `Tracker` 中记录阶段时间线，严格区分两类耗时：
- **`human`**：单据进入可操作状态 → 角色动作调用完成（模拟压力源）。
- **`system`**：角色动作完成 → 下游事件/异步任务自动推进到下一状态（**真正要测的系统能力**）。

判定规则与指标：

| 问题类型 | 判定逻辑 | Prometheus 指标 |
|---|---|---|
| 卡点 (`STUCK`) | `system` 段超过该阶段 SLA 仍未流转 | `demo_stuck_total{stage}` |
| 报错 (`ERROR`) | 动作失败，按角色与错误码聚合（`1xxx`–`9xxx`） | `demo_action_total{role, result, code}` |
| 积压 (`BACKLOG`) | 角色轮询到的待办总数与平均等待耗时 | `demo_backlog{role}`、`demo_stage_duration_seconds{stage, kind}` |
| 数据不一致 | 定时断言：① 库存可用/锁定/在途与出入库流水一致；② 订单应收与结算金额一致；③ `GET /api/inventory/cost/audits/verify-chain` 审计链校验通过 | `demo_invariant_violation_total{rule}` |
| 消息异常 | 采集 Kafka 消费延迟、DLT 新增与 Outbox `DEAD` 计数 | `demo_dlt_delta_total`、`demo_outbox_dead_total` |

### 6.2 角色行为日志规范

输出 JSON 至 stdout，沿用 `waves-logging-starter` 现有 logstash 格式，由 Alloy 采集入 Loki。

**事件类型**：
- `ACTION`（`INFO`）：每次动作必记（成功/失败都记）
- `PICKUP`（`DEBUG`）：工人领取待办并采样出 `thinkMs`
- `HEARTBEAT`（`INFO`）：每 60s 汇总各角色在岗工人数、积压、完成数、失败数（空轮询不刷屏）
- `SHIFT`（`INFO`）：角色上下班及参数变更
- `STAGE`（`DEBUG`）：`Tracker` 观测到状态跃迁（标记 `human` / `system`）
- `STUCK`（`WARN`）：系统段超 SLA
- `INVARIANT`（`ERROR`）：守恒断言失败
- `CONTROL`（`INFO`）：启停、调参（含 diff）、场景切换、会话续期、重置各阶段状态

**`ACTION` JSON 字段**：
```json
{
  "event": "ACTION",
  "runId": "20261219-1801",
  "scenario": "bottleneck-picker",
  "role": "picker",
  "actor": "demo_picker_02",
  "worker": "picker-2",
  "action": "fulfillment.pick",
  "docType": "FULFILLMENT",
  "docCode": "FF202612190031",
  "refCodes": { "salesOrder": "SO202612190012" },
  "fromStatus": "PENDING",
  "toStatus": "PICKING",
  "waitMs": 41200,
  "thinkMs": 18500,
  "apiMs": 87,
  "result": "SUCCESS",
  "httpStatus": 200,
  "errorCode": null,
  "errorMsg": null,
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```
`result` 枚举：`SUCCESS` / `BIZ_ERROR` / `HTTP_ERROR` / `TIMEOUT` / `SKIPPED` / `INJECTED`。

### 6.3 Loki 标签基数控制与业务日志关联

- **Alloy (`deploy/observability/alloy/config.alloy`)**：在 `loki.process "waves_json"` 中解析字段：
  - 低基数 `labels`：`service`、`level`、`event`、`role`、`result`。
  - 高基数 `structured_metadata`：`runId`、`docCode`、`actor`、`traceId`、`spanId`、`logger`（避免标签基数爆炸）。
- **常用 LogQL**：
  ```logql
  # 某角色最近操作
  {service="waves-demo", event="ACTION", role="picker"} | json
  # 某单据全链路经历
  {service="waves-demo"} | json | docCode="SO202612190012" or refCodes_salesOrder="SO202612190012"
  # 失败分布
  sum by (role, errorCode) (count_over_time({service="waves-demo", result!="SUCCESS"} | json [5m]))
  ```
- **跨服务日志关联（W3C `baggage`）**：
  - `RoleHttpClient` 发请求时附带 `traceparent` 与 `baggage: demo.role=...,demo.actor=...,demo.runId=...`。
  - 核查结论：`WavesGatewayAuthFilter` 仅剥离伪造的 `X-Waves-*` 头，会天然透传 `baggage`。
  - 下游服务无需改 `waves-logging-starter` 代码，只需在 `deploy/docker-compose.demo.yml` 中注入 Spring Boot 3.4 / Micrometer Tracing 环境变量配置 `management.tracing.baggage.remote-fields` 与 `management.tracing.baggage.correlation.fields`，即可把 `demo.role`、`demo.actor`、`demo.runId` 自动写入 MDC。

### 6.4 内置查询接口（不依赖 Grafana）

| 接口 | 用途 |
|---|---|
| `GET /api/demo/roles` | 各角色当前状态：在岗数、处理中单据、积压、吞吐、成功率、平均 think/api 耗时 |
| `GET /api/demo/roles/{role}/actions?limit=50` | 指定角色最近动作流水 |
| `GET /api/demo/docs/{code}/timeline` | 指定单据完整时间线（推进方、耗时类型与时长、`traceId`） |
| `GET /api/demo/report` | 卡点单据、错误码汇总、守恒失败项及对应 `traceId` |
| `GET /api/demo/runs/{runId}/summary` | 单次运行汇总报告 |

---

## 7. 场景配置、参数热更新与前端控制台

### 7.1 预置场景

场景是包含 `global` + `roles[]` + `mockSync` 的完整参数快照（默认配置在 YAML，调整后支持导出为 YAML 以便复用于本地或仓库）：

| 场景名 | 说明 |
|---|---|
| `smoke` | 低速，每条主/支链路至少走通一单后自动停止（适合 CI/发布后冒烟） |
| `steady` | 稳态持续运行（长时间浸泡测试） |
| `stress` | 高下单速率 + 较高并发（测吞吐与延迟） |
| `bottleneck-<role>` | 把指定角色调成短板（低 `capacity` 或高 `thinkTime`），观察积压传导 |
| `chaos` | 提高取消率、物流异常、对账争议、部分收货，并关闭 `claimEnabled` 压测 `9001` 与幂等 |

### 7.2 控制与参数接口（`/api/demo/**`）

| 接口 | 用途 |
|---|---|
| `GET /api/demo/status` | 运行状态（`RUNNING` / `PAUSED`）、`runId`、当前场景、已运行时长 |
| `GET /api/demo/config` | 完整参数：`version`、`global`、`roles[]`、`mockSync` |
| `PATCH /api/demo/global` | 修改 `timeScale` 等全局参数 |
| `PATCH /api/demo/roles/{role}` | 修改单个角色参数（含 `extra`） |
| `PATCH /api/demo/mock-sync` | 修改 `waves-order-sync` 的 `MockOrderProperties` 全部字段，由 `waves-demo` 代为下发给 `/api/sync/mock` |
| `GET /api/demo/scenarios` | 列出预置及自定义场景 |
| `POST /api/demo/scenarios/{name}/apply` | 应用场景快照 |
| `POST /api/demo/scenarios` | 将当前参数另存为自定义场景 |
| `POST /api/demo/start` / `pause` | 启动与暂停角色引擎及 Mock 下单 |

**热更新与校验规则**：
- **热更新**：修改即刻生效。`capacity` 缩容时等待在途工人完成手上单据后优雅退出；`pollIntervalMs` 与 `order-sync` 的 `intervalMs` 从下一轮开始生效（`SyncSchedulingConfig` 需改为动态 `Trigger`）。
- **乐观锁版本控制**：`PATCH` 请求体携带 `version`，不匹配时返回业务错误码 **`9001`**（`CONCURRENT_CONFLICT`），避免多人并发覆盖。
- **范围校验**：使用 `92xx` 演示域错误码（如 `p95Ms >= p50Ms`、`capacity >= 0`、`0 <= rate <= 1`、`min <= max`、`0 <= startHour < 24`）。
- **留痕**：每次修改记 `CONTROL` 日志（操作人、字段前后值、生效时间）。
- **持久化**：运行时临时参数驻留内存，硬重置（`down -v`）后按配置文件默认场景重启；如需长期复用调好的参数，可在控制台“导出为场景 YAML”保存到本地或仓库（注意：`down -v` 会一并清空容器卷，因此不依赖卷做永久存储）。

### 7.3 前端演示控制台（`waves-frontend/src/features/demo`）

- **路由与菜单**：新增 `/demo`，挂载在 `nav-config.ts` 的运维/系统组下，权限 `demo:view`（操作按钮受 `demo:operate` 控制）。
- **按需显隐**：应用初始化时探测 `GET /api/demo/status`；若返回 `404` 或网关无路由，表示未开启演示模式，自动隐藏菜单入口。
- **页面分区**：
  1. **顶部控制栏**：运行状态（`RUNNING` / `PAUSED`）、`runId`、当前场景、运行计时；启停、场景切换、`timeScale` 滑块，以及一条简洁的硬重置命令提示（`./scripts/demo-reset.sh`）。
  2. **Mock 同步器卡片**：下单速率、累计生成/失败数、最近拉单结果；可调 `MockOrderProperties` 全部字段（启停、`intervalMs`、`initialDelayMs`、`batchSize`、`platforms`、`defaultShopCode`、`priceMin/Max`、`qtyMin/Max`、`itemsPerOrderMin/Max`、`skuPool`、`skuRefreshMs`、`codePrefix`）。
  3. **角色卡片矩阵**：每个角色展示在岗数、积压、吞吐、成功率、平均 `thinkMs`/`apiMs` 与积压迷你图；支持在线调整启停、耗时分布、`capacity`、轮询间隔、班次、错误/取消率、`claimEnabled` 与角色特有参数。
  4. **角色详情抽屉**：实时动作流水（来自 `/actions`），点击单据打开时间线抽屉，点击 `traceId` 跳至 Grafana / Tempo。
  5. **问题面板**：卡点单据、守恒断言失败与 DLT 新增数。
- **规范对齐**：遵循前端既有约定——只经 `/api/demo/*` 访问网关，响应 Zod schema 使用 `.strict()`，表单提供“恢复场景默认”与“导出为 YAML”。

---

## 8. 编排与重置

### 8.1 Compose 编排：`deploy/docker-compose.demo.yml`

因为 Docker Compose `profiles` 无法向 `docker-compose.yml` 中已定义的服务注入环境变量，使用叠加文件：

```bash
# 启动演示模式
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.demo.yml up -d
# 普通模式完全不受影响
docker compose -f deploy/docker-compose.yml up -d
```

`deploy/docker-compose.demo.yml` 负责：
1. 新增 `waves-demo`（端口 `8093`，依赖 `waves-gateway`、`waves-kafka`、`waves-order-sync` 健康；**不注入数据库/Redis 凭据，不挂载业务数据卷**）。
2. 为 12 个后端服务仅注入无侵入观测环境配置（**不注入任何重置开关或 token**）：
   - `TZ: Asia/Shanghai`（统一日志与时间戳口径）
   - Spring Boot / Micrometer Tracing `baggage` 关联环境变量（见 6.3）
3. 为 `waves-order-sync` 注入 `WAVES_SYNC_MOCK_ENABLED=true`、`WAVES_SYNC_MOCK_AUTO_START=false`（启动保持暂停，等待 `Seeder` 灌数完毕后再放开）。

### 8.2 重置方式（仅硬重置）

演示模式**不做软重置**，统一使用硬重置脚本 `scripts/demo-reset.sh`：

```bash
#!/usr/bin/env bash
set -euo pipefail

COMPOSE="docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.demo.yml"
$COMPOSE down -v
$COMPOSE up -d
```

这样做的优点：
- **最简单可靠**：无需维护清库逻辑、排空超时状态机、缓存失效、事件围栏或任何业务服务改动。
- **绝对干净**：Postgres、Kafka、Redis、本地缓存、导入导出文件卷全部回到初始状态，零脏数据、零假 DLT。
- **绝对安全**：`waves-demo` 只走网关 `/api/*`，不持有数据库凭据，生产环境完全隔离、无任何“自杀开关”。

> 提示：若在控制台调整了满意的场景参数，执行 `./scripts/demo-reset.sh` 前先导出 YAML（`down -v` 会清空所有数据卷）。

---

## 9. 现有代码与基建改动清单

> **10 个核心业务/基础/认证/任务服务（`goods`、`inventory`、`logistics`、`transfer`、`order`、`settlement`、`purchase`、`base`、`auth`、`task`）代码零改动。**

| 模块 / 文件 | 改动内容 | 阶段 |
|---|---|---|
| `waves-common` | 仅新增 `92xx` 演示域错误码（**不新增重置事件类**） | P1 |
| `waves-demo`（新建，`:8093`） | Seeder、Role Engine、本地领取锁、RoleHttpClient、Tracker、Control API、RingBuffer、Metrics、PermissionReporter | P1–P4 |
| `waves-order-sync` | `SyncSchedulingConfig` 改为动态 `Trigger`；新增 `/api/sync/mock` 运行时启停/状态/全参数控制接口；支持 `auto-start=false` | P1 |
| `waves-gateway` | `application.yml` 与 `application-docker.yml` 新增 `/api/demo/**` 路由（及 `/api/sync/mock/**` 如需单独声明） | P1 |
| `waves-frontend` | 新增 `features/demo` 控制台、`/demo` 路由、`nav-config.ts` 按需显隐菜单与 Zod `.strict()` schema | P1 / P3 / P4 |
| `deploy/docker-compose.demo.yml`（新建） | 编排 `waves-demo:8093`（仅连网关，无 DB/Redis/卷挂载）；向 12 个后端服务仅注入 `TZ` 与 `baggage` 观测配置；为 `waves-order-sync` 注入 Mock 参数 | P1 |
| `deploy/observability/prometheus/prometheus.yml` | 新增 `waves-demo:8093` scrape job | P1 |
| `deploy/observability/alloy/config.alloy` | 在 `waves_json` 解析 `event`/`role`/`result`（labels）与 `runId`/`docCode`/`actor`（structured_metadata） | P1 / P3 |
| `deploy/observability/grafana/` | 新增演示模式 Dashboard（含积压、阶段耗时对比、卡点、错误码、Loki 角色动作日志面板） | P3 |
| `.github/scripts/affected-modules.py` & `scripts/docker-build.sh` | 注册 `waves-demo` | P1 |
| `scripts/demo-reset.sh`（新建） | 硬重置脚本（`down -v && up -d`） | P4 |

---

## 10. 分阶段实施计划

| 阶段 | 核心内容 | 验收标准 |
|---|---|---|
| **P1 骨架 + 销售主链路** | `waves-demo:8093` 骨架、`RoleHttpClient`（含续期与 baggage）、`Seeder`（IAM + 基础数据 + 商品上架 + 期初入库）、Role Engine（耗时/人手/领取锁）、`ACTION`/`HEARTBEAT` 日志、`waves-order-sync` 运行时控制、网关路由、`docker-compose.demo.yml`、前端 `/demo` 最小控制台、Prometheus/Alloy 接入 | 一条叠加 compose 命令拉起；订单自动从 Mock 流入跑通至 `Shipment COMPLETED`；Loki 可按角色查询日志；页面可调参并即时生效 |
| **P2 全链路闭环** | 采购补货、供应商发货、收货/部分收货入库、调拨三聚合 + `MultiPackageShipment`、结算对账与付款、月结关账、可选任务中心导入/导出 | 库存可自动补货长期运转，所有 7 大业务域单据持续流转 |
| **P3 测试与可观测能力** | `Tracker` 卡点检测、守恒断言与审计链校验、DLT/Outbox 指标采集、`/report` 与 `/timeline` 接口、Grafana 演示看板、控制台抽屉与问题面板 | 制造 `bottleneck-picker` 时可观测到积压传导；卡点单据可通过 `traceId` 一键跳转 Tempo 与下游服务日志 |
| **P4 重置与场景** | `scripts/demo-reset.sh` 硬重置脚本；预置场景切换与场景 YAML 导入/导出；控制台场景管理 | 执行 `./scripts/demo-reset.sh` 后能干净重建并自动完成 Seeder 初始化与全链路运行；核心业务服务零重置代码 |
| **P5（可选）Chaos 与 CI 门禁** | `chaos` 场景（异常注入、关闭领取锁压测 `9001`、重复提交测幂等）；CI 夜间跑 `smoke` / `steady` 并将卡点与守恒断言作为门禁 | 夜间自动回归发现系统短板与退化 |

---

## 11. 已确认决策

| 决策项 | 结论 |
|---|---|
| 网关调用方式 | `waves-demo` 自写 HTTP 客户端，统一经网关 `/api/*` 调用，不复用 `clients/*` |
| 订单来源 | 复用 `waves-order-sync` Mock 下单器，补运行时控制接口与动态 `Trigger` |
| 重置方式 | **仅采用硬重置（`scripts/demo-reset.sh`，`down -v && up -d`）**；不做软重置，保持演示模式简单彻底，`waves-demo` 不连数据库/Redis/数据卷，业务服务零改动 |
| 控制台能力 | 前端新增 `/demo` 页面，支持在线热更新所有角色、全局参数及同步器全部参数，支持场景切换与 YAML 导入导出 |
| 日志与排障 | 结构化 `ACTION` / `HEARTBEAT` 日志进 Loki，支持按角色/单据/运行批次查询，并通过 W3C `baggage` 关联下游日志 |
| 当前阶段 | **仅提交规划文档，暂不实现业务代码** |
