# 阶段 3 · 第 4 站：`waves-stats` 统计中心与首页经营看板技术方案

> 状态：规划定稿待实施（2026-12-19）
>
> 基准：`main`（`4d5991f`）
>
> 关联路线图：[`docs/roadmap.md`](roadmap.md)（阶段 3 第 1 站 PR #86–#89、第 2 站 PR #98–#102/#104 与第 3 站 PR #105–#111 均已合入并通过 Compose 全栈 E2E 验收；本站启用预留端口 `:8089` 建设事件驱动统计中心 `waves-stats` 与前端首页 `/dashboard` 经营看板）

---

## 1. 背景、目标与核心架构决策

前三站完成后，Waves 已打通多店铺主数据、渠道库存与可售上报、以及基于 CQRS 的存货移动加权平均成本（WAC）与多币种往来结算闭环，并沉淀了丰富的跨服务领域事件。目前系统缺乏**跨业务域统一经营视图**：查看销售额、毛利、COGS、物流运费、全仓存货总货值与多店铺业绩时，仍需分散跳转多个模块。

本站目标是建设独立统计与读模型服务 **`waves-stats`（`:8089`）** 及前端首页 **`/dashboard` 经营看板**，同时坚持**严格隔离上游领域事件演化**，避免上游某项字段调整或新增业务域直接冲击统计宽表与查询逻辑。

### 1.1 核心架构决策（4 项）

#### 决策 1：防腐层（ACL）+ 标准化统计事实模型（`StatsFactEvent` + `stats_fact_journal`）

**上游事件绝不直接驱动统计宽表写入。** 在 `waves-stats` 内部引入清晰的两段式投影流水线：

1. **Stage 1 · 反腐翻译层（Anti-Corruption Translators，纯函数、无 DB/Kafka 副作用）**：
   - 按业务域划分为 4 个翻译器：`OrderStatsEventTranslator`、`InventoryCostStatsTranslator`、`SettlementStatsTranslator`、`FulfillmentStatsTranslator`。
   - 将上游 9 类异构 Kafka 主题翻译为领域无关、版本可控的内部 **`StatsFactEvent`**（Kotlin `sealed interface`，带统一信封 `eventId` / `factSeq` / `sourceTopic` / `aggregateId` / `occurredAt` / `statDate` / `schemaVersion`）——收敛为 **6 类标准统计事实**：
     - `SalesOrderFact`：平台、店铺、订单计数、商品明细 `[{ skuKey, qty, amountBase }]`
     - `RevenueRecognizedFact`：来源单号、本位币收入、原币种、税额本位币
     - `CostMovementFact`：仓库、SKU、分类（`COGS | PURCHASE_IN | RETURN_OUT | ADJUSTMENT | OTHER`）、`qtyDelta`、`costDeltaBase`、可选 `InventorySnapshotAfter(onHandQty, totalCostBase, movingAvgUnitCost, ledgerSeq)`
     - `ProcurementFact`：供应商、类型（`INBOUND | RETURN | EXTRA_COST | PRICE_ADJUST`）、本位币金额
     - `FreightExpenseFact`：渠道/物流商编码、本位币运费
     - `FulfillmentMilestoneFact`：类型（`SHIPMENT_COMPLETED | TRANSFER_COMPLETED`）、完成数、头程运费本位币、目的仓
2. **Stage 2 · 标准化事实日志与物化投影（`StatsFactJournal` + `StatsProjectionEngine`）**：
   - **为什么不二次转发内部 Kafka Topic？** `StatsFactEvent` 在 `waves-stats` 进程内完成翻译后，**同事务写入 `stats_fact_journal`（按 `(event_id, fact_seq)` 唯一键幂等去重）并增量更新 4 张预聚合宽表**，避免双倍 Topic 运维成本与额外异步跳数延迟。
   - **可重放隔离能力**：未来新增统计维度、修正汇总口径或上游发生事件结构升级时，只需修改 Translator（或升级 `schemaVersion` 兼容分支），然后调用 `POST /api/stats/admin/rebuild` **直接从 `stats_fact_journal` 按 `(stat_date, id)` 顺序重放重建全部宽表**，无需回扫上游业务库或重放原始 Kafka 分区。

#### 决策 2：COGS 精确直算（零破坏兼容扩展）

在 `waves-common` 的 `InventoryCostChangedPayload` 中兼容追加 2 个带默认值的可选字段：
- `val qtyDelta: Int = 0`
- `val costDeltaBase: BigDecimal = BigDecimal.ZERO`

由 `waves-inventory` 的 `InventoryCostCommandHandler` / `InventoryCostAdjustmentService` 在发布 `InventoryCostChanged` 时一并填充。老消息反序列化自动回落默认值，**零破坏向后兼容**；`waves-stats` 无需同步反查 `waves-inventory` 即可精准累加每日销售出库 COGS 与毛利。

#### 决策 3：端口、错误码、RBAC 与首页路由

- **端口与库**：`:8089`（路线图预留）、独立 PostgreSQL 库 `waves_stats`、默认 `in-memory` / 容器 `db` 双 Profile。
- **错误码分区**：**`9201–9299`**（`8xxx` 已被 `waves-auth` 占用，`91xx` 已被 `waves-base` 占用）。
- **RBAC 枚举**：`StatsPermission`（`stats:dashboard:read`、`stats:admin:write`），全量 Controller 显式标注 `@RequirePermission`。
- **首页路由**：前端新增 `/dashboard` 作为导航首项（需 `stats:dashboard:read`），`/` 沿用 `findFirstPermittedRoute` 自动分流——有权限用户登录后直达 `/dashboard`，其他角色仍落入各自首个业务页，避免 `/` 路由前缀在侧栏高亮判定中冲突。

#### 决策 4：前端零第三方图表库

当前 `waves-frontend` 未安装任何图表依赖（无 Recharts/ECharts）。本站采用**零依赖轻量 React + SVG 组件**，直接复用 B2 `b2-stone-white` 令牌与 `src/index.css` 中的 `--chart-1..5`，规避 React 19 peer-dependency 冲突并保持 Node-only Vitest 轻量快速。

#### 决策 5：写侧微批合并降频 + 读侧复用 `waves-redis` 版本化缓存

针对「增量消息高频到达导致当日统计行（如 `stats_daily_overview` 当天 1 行）频繁 `UPDATE` 引发热点行锁与 MVCC 写放大」以及「首页看板多用户并发刷新」问题，采用读写分离优化：

1. **写侧降频（Kafka Batch Listener + 内存合并 Coalescing）**：
   - Consumer 启用批量拉取（每批最多 200 条或 500ms–1s 窗口）。
   - 批内事件先经 ACL Translator 转为 `StatsFactEvent` → 批量 `ON CONFLICT (event_id, fact_seq) DO NOTHING` 写入 `stats_fact_journal` 过滤重复消息（天然幂等） → **在内存中先按 `statDate` / `(statDate, shop)` / `(statDate, dim, sku)` 合并求和，`(warehouse, sku)` 存货快照仅保留同批最大 `ledgerSeq`** → 同事务对 4 张宽表执行 **1 次批量 UPSERT**。
   - **明确不使用 Redis `HINCRBYFLOAT` 做写累加器**：避免 IEEE 754 浮点漂移破坏 4 位小数财务精度，也避免与 PG 事实日志跨存储事务撕裂。
2. **读侧加速（复用现有 `waves-redis` Redis 7 分层版本化缓存）**：
   - `db` profile 启用缓存，Redis 异常时自动 `try/catch` 降级直查 PostgreSQL；`in-memory` profile 默认关闭。
   - Key 规范：`stats:v{cacheVersion}:{endpoint}:{paramsHash}`。
   - 分时 TTL：**含当日实时区间（`to >= today`）15–30 秒**（准实时、挡住并发刷新）；**纯历史区间（`to < today`）15–30 分钟**（高命中率）。
   - O(1) 逻辑失效：执行 `POST /api/stats/admin/rebuild` 或收到历史日期（`< today`）成本补录/红冲时，仅需 `INCR stats:cache:version` 即可瞬间失效旧缓存，无需扫描 `KEYS *`。

### 1.2 事件驱动统计与防腐层架构图

```mermaid
flowchart LR
    subgraph Upstream["上游业务域 Kafka 主题（异构载荷）"]
        U1["PlatformOrderReceived\n(order-sync)"]
        U2["SalesOrderReceivableRequested\n(order)"]
        U3["InventoryCostChanged\n(inventory · 含 qtyDelta/costDeltaBase)"]
        U4["PurchaseInbound / Return /\nSettlementAdjustmentRequested (purchase)"]
        U5["ShipmentFreightSettlementRequested\n(logistics)"]
        U6["ShipmentCompleted (logistics)\nTransferCompleted (transfer)"]
        U7["PurchaseCostAdjusted\n(purchase · 跳过防双计)"]
    end

    subgraph ACL["waves-stats :8089 · ACL 防腐翻译层（纯函数）"]
        T1["OrderStatsEventTranslator"]
        T2["InventoryCostStatsTranslator"]
        T3["SettlementStatsTranslator"]
        T4["FulfillmentStatsTranslator"]
    end

    subgraph Facts["标准统计事实层（领域无关）"]
        F["StatsFactEvent\n(sealed interface · v1)"]
        J[("stats_fact_journal\n(event_id, fact_seq) 唯一\n可重放事实源")]
    end

    subgraph Proj["预聚合读模型（4 张物化宽表）"]
        P1[("stats_daily_overview")]
        P2[("stats_daily_shop_sales")]
        P3[("stats_daily_sku_sales")]
        P4[("stats_inventory_valuation_snapshot")]
    end

    subgraph Out["查询接口与 B2 看板"]
        API["/api/stats/**\n(6 查询 + 1 重建)"]
        UI["waves-frontend\n/dashboard 经营看板"]
    end

    DLT[("dead_letter_event\n按 group=waves-stats 隔离")]

    U1 & U2 --> T1
    U3 --> T2
    U4 & U5 --> T3
    U6 --> T4
    U7 -. "不计入 COGS\n由 InventoryCostChanged 统一入账" .-> T2
    T1 & T2 & T3 & T4 --> F
    F -- "同事务幂等落库" --> J
    F -- "同事务增量更新" --> P1 & P2 & P3 & P4
    J -. "POST /api/stats/admin/rebuild\n全量/区间重放" .-> P1 & P2 & P3 & P4
    P1 & P2 & P3 & P4 --> API --> UI
    Upstream -. "重试耗尽" .-> DLT
```

---

## 2. 上游事件到标准统计事实的映射矩阵

> **统一本位币折算规则**：所有来自 `SettlementItemPayload` 的金额均按 `amountBase ?: (amount * exchangeRate).setScale(4, HALF_UP)` 归口为本位币 CNY。
>
> **日期归口规则**：`statDate` 统一按 `Asia/Shanghai` 时区从业务发生时间（如 `placedAt` 或 `occurredAt`）截断至 `LocalDate`。

| 上游 Kafka Topic | 生产者 | 负责 Translator | 输出 `StatsFactEvent`（`fact_type`） | 核心映射与防重/防双计规则 |
|---|---|---|---|---|
| `PlatformOrderReceived` | `waves-order-sync` | `OrderStatsEventTranslator` | `SalesOrderFact`（`SALES_ORDER`） | 按 `items` 映射 `platformSku`（`dimension_type=PLATFORM_SKU`）、数量与估算金额；累加订单数（`+1`）至 `overview` 与 `daily_shop_sales`；**不直接记营收**（以应收确认事件为准，防止未确认/重复订单虚增） |
| `SalesOrderReceivableRequested` | `waves-order` | `OrderStatsEventTranslator` | `RevenueRecognizedFact`（`REVENUE_RECOGNIZED`） | 按 `SettlementItemPayload` 本位币折算累加 `receivableBase`；同 `eventId` 去重 |
| `InventoryCostChanged` | `waves-inventory` | `InventoryCostStatsTranslator` | `CostMovementFact`（`COST_MOVEMENT`） | 根据 `entryType` 归一化分类：`SALES_OUTBOUND` → `COGS`（取 `costDeltaBase.abs()` 计入日 COGS 与 `dimension_type=SKU` 成本）、`PURCHASE_INBOUND` → `PURCHASE_IN`、`PURCHASE_RETURN_OUT` → `RETURN_OUT`、`RED_REVERSAL / BLUE_DEDUCTION / BLUE_SUPPLEMENT / MANUAL_REVALUATION` → `ADJUSTMENT`；同时携带 `InventorySnapshotAfter`，仅当 `ledgerSeq > existing.lastLedgerSeq` 时更新 `stats_inventory_valuation_snapshot`（**严格防乱序回退**） |
| `PurchaseCostAdjusted` | `waves-purchase` | —（**显式不消费**） | 无 | 采购价差调账会由 `waves-inventory` 消费并产生 `InventoryCostChanged`；`waves-stats` 不重复消费该事件，**杜绝成本双计** |
| `PurchaseInboundSettlementRequested` | `waves-purchase` | `SettlementStatsTranslator` | `ProcurementFact`（`PROCUREMENT`，type=`INBOUND`） | 累加 `purchaseInBase` |
| `PurchaseReturnSettlementRequested` | `waves-purchase` | `SettlementStatsTranslator` | `ProcurementFact`（`PROCUREMENT`，type=`RETURN`） | 累加 `purchaseReturnBase`（取绝对值展示） |
| `SettlementAdjustmentRequested` | `waves-purchase` | `SettlementStatsTranslator` | `ProcurementFact`（`PROCUREMENT`，type=`EXTRA_COST` / `PRICE_ADJUST`） | 按 `sourceType` 区分附加费与价差调账，分别归入 `extraCostBase` / `priceAdjustBase` |
| `ShipmentFreightSettlementRequested` | `waves-logistics` | `SettlementStatsTranslator` | `FreightExpenseFact`（`FREIGHT_EXPENSE`） | 累加 `freightBase`（物流运费本位币支出） |
| `ShipmentCompleted` | `waves-logistics` | `FulfillmentStatsTranslator` | `FulfillmentMilestoneFact`（`FULFILLMENT_MILESTONE`，type=`SHIPMENT_COMPLETED`） | 累加 `shipmentsCompletedCount`（`+1`）；记录头程运费（不重复叠加到 `freightBase`，运费结算以 `ShipmentFreightSettlementRequested` 为准） |
| `TransferCompleted` | `waves-transfer` | `FulfillmentStatsTranslator` | `FulfillmentMilestoneFact`（`FULFILLMENT_MILESTONE`，type=`TRANSFER_COMPLETED`） | 累加 `transfersCompletedCount`（`+1`）与 `transferItemsQty` |

> **关键防混键约定**：`PlatformOrderReceived` 仅携带 `platformSku`（平台刊登 SKU），`InventoryCostChanged` 仅携带 `skuCode`（内部主 SKU）。`stats_daily_sku_sales` 显式引入 `dimension_type`（`PLATFORM_SKU` / `SKU`），绝不将两类编码混入同一行主键。

---

## 3. 数据库表结构（`db/migration/waves-stats/V1__init_schema.sql`）与双 Profile

遵循 `ddl-auto=validate` 与 Flyway 唯一 Schema 真相原则，设计 5 张表：

```sql
-- 1. 标准化统计事实日志（ACL 输出的唯一不可变事实源 + 幂等去重 + 重放依据）
CREATE TABLE stats_fact_journal (
    id                BIGSERIAL    PRIMARY KEY,
    event_id          VARCHAR(128) NOT NULL,
    fact_seq          INT          NOT NULL DEFAULT 0,
    fact_type         VARCHAR(32)  NOT NULL,
    schema_version    INT          NOT NULL DEFAULT 1,
    source_topic      VARCHAR(64)  NOT NULL,
    aggregate_id      VARCHAR(128) NOT NULL,
    stat_date         DATE         NOT NULL,
    occurred_at       TIMESTAMP    NOT NULL,
    fact_payload_json TEXT         NOT NULL,
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_fact_event_seq UNIQUE (event_id, fact_seq)
);
CREATE INDEX idx_stats_fact_date_type ON stats_fact_journal (stat_date, fact_type);

-- 2. 日度经营总览宽表
CREATE TABLE stats_daily_overview (
    stat_date                 DATE           PRIMARY KEY,
    order_count               INT            NOT NULL DEFAULT 0,
    order_units               INT            NOT NULL DEFAULT 0,
    gmv_estimate_base         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    receivable_base           NUMERIC(19, 4) NOT NULL DEFAULT 0,
    cogs_base                 NUMERIC(19, 4) NOT NULL DEFAULT 0,
    freight_base              NUMERIC(19, 4) NOT NULL DEFAULT 0,
    purchase_in_base          NUMERIC(19, 4) NOT NULL DEFAULT 0,
    purchase_return_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    extra_cost_base           NUMERIC(19, 4) NOT NULL DEFAULT 0,
    price_adjust_base         NUMERIC(19, 4) NOT NULL DEFAULT 0,
    cost_adjust_base          NUMERIC(19, 4) NOT NULL DEFAULT 0,
    shipments_completed_count INT            NOT NULL DEFAULT 0,
    transfers_completed_count INT            NOT NULL DEFAULT 0,
    transfer_items_qty        INT            NOT NULL DEFAULT 0,
    updated_at                TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 3. 日度平台/店铺销售宽表
CREATE TABLE stats_daily_shop_sales (
    id                BIGSERIAL      PRIMARY KEY,
    stat_date         DATE           NOT NULL,
    sales_platform    VARCHAR(32)    NOT NULL,
    shop_code         VARCHAR(64)    NOT NULL,
    order_count       INT            NOT NULL DEFAULT 0,
    order_units       INT            NOT NULL DEFAULT 0,
    gmv_estimate_base NUMERIC(19, 4) NOT NULL DEFAULT 0,
    updated_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_shop_date UNIQUE (stat_date, sales_platform, shop_code)
);
CREATE INDEX idx_stats_shop_range ON stats_daily_shop_sales (stat_date, sales_platform);

-- 4. 日度 SKU 销量与成本宽表（显式区分 PLATFORM_SKU 与 SKU）
CREATE TABLE stats_daily_sku_sales (
    id             BIGSERIAL      PRIMARY KEY,
    stat_date      DATE           NOT NULL,
    dimension_type VARCHAR(16)    NOT NULL, -- PLATFORM_SKU | SKU
    sku_key        VARCHAR(128)   NOT NULL,
    sales_qty      INT            NOT NULL DEFAULT 0,
    revenue_base   NUMERIC(19, 4) NOT NULL DEFAULT 0,
    cogs_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    adjust_base    NUMERIC(19, 4) NOT NULL DEFAULT 0,
    updated_at     TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_sku_date UNIQUE (stat_date, dimension_type, sku_key)
);
CREATE INDEX idx_stats_sku_dim_date ON stats_daily_sku_sales (dimension_type, stat_date);

-- 5. 全仓存货货值最新物化快照（last_ledger_seq 严格防乱序回退）
CREATE TABLE stats_inventory_valuation_snapshot (
    id                   BIGSERIAL      PRIMARY KEY,
    warehouse_code       VARCHAR(64)    NOT NULL,
    sku_code             VARCHAR(64)    NOT NULL,
    on_hand_qty          INT            NOT NULL DEFAULT 0,
    total_cost_base      NUMERIC(19, 4) NOT NULL DEFAULT 0,
    moving_avg_unit_cost NUMERIC(19, 6) NOT NULL DEFAULT 0,
    last_ledger_seq      BIGINT         NOT NULL DEFAULT 0,
    projection_epoch     BIGINT         NOT NULL DEFAULT 1,
    snapshot_version     BIGINT         NOT NULL DEFAULT 0,
    last_event_at        TIMESTAMP      NOT NULL,
    updated_at           TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_stats_inv_val_wh_sku UNIQUE (warehouse_code, sku_code)
);
```

- **双 Profile 实现**：`in-memory` 使用 `ConcurrentHashMap`（`application-in-memory.properties` 排除 DataSource/JPA/Flyway 自动配置）；`db` 使用 Spring Data JPA 适配器，复用 `waves-eventing` 自动执行的 `classpath:db/migration/waves-eventing/dlt` 迁移生成 `dead_letter_event` 表。
- **单向顺序与重放保障**：`StatsProjectionEngine.apply(fact)` 在数据库事务内执行——先尝试插入 `stats_fact_journal`（命中唯一约束即幂等跳过），再增量更新对应宽表；`rebuild(fromDate, toDate)` 在单事务内清空区间宽表后按 `ORDER BY stat_date, id` 顺序重放 `stats_fact_journal`。

---

## 4. REST API 契约与权限设计（`/api/stats/**`）

### 4.1 权限与错误码

- **`StatsPermission`（实现 `BasePermission`）**：
  - `DASHBOARD_READ("stats:dashboard:read", "查看经营看板")`
  - `ADMIN_WRITE("stats:admin:write", "重放重建统计宽表")`
- **错误码分区（`BusinessException.kt`，`9201–9299`）**：
  - `9201` `STATS_INVALID_DATE_RANGE`（起止日期倒挂或跨度超过 366 天）
  - `9202` `STATS_REBUILD_IN_PROGRESS`（正在执行投影重放，拒绝并发触发）
  - `9203` `STATS_UNSUPPORTED_DIMENSION`（非法维度或排序参数）
  - `9204` `STATS_FACT_TRANSLATION_FAILED`（上游事件载荷不符合预期，触发 DLT 归档）

### 4.2 核心接口清单

| 方法与路径 | 权限 | 说明 |
|---|---|---|
| `GET /api/stats/overview?from=&to=` | `stats:dashboard:read` | 返回区间总览 KPI：`receivableBase`、`gmvEstimateBase`、`cogsBase`、`freightBase`、`grossProfitBase`（`= receivableBase - cogsBase - freightBase`）、`grossMarginRate`、`orderCount`、`orderUnits`、`purchaseInBase`、`purchaseReturnBase`、`extraCostBase`、`priceAdjustBase`、`inventoryTotalValueBase` 及环比前周期对比 `previous` |
| `GET /api/stats/trends?from=&to=` | `stats:dashboard:read` | 返回按日序列数组（缺失日期自动补 0），供多序列 SVG 折线图直接渲染 |
| `GET /api/stats/shops?from=&to=&salesPlatform=` | `stats:dashboard:read` | 返回按平台与店铺聚合的订单数、件数、GMV、客单价及占比 |
| `GET /api/stats/skus/top?from=&to=&dimension=PLATFORM_SKU\|SKU&sort=revenue\|qty\|cogs&limit=20` | `stats:dashboard:read` | 返回 Top SKU 排行；`dimension=PLATFORM_SKU` 展示订单销量与金额，`dimension=SKU` 展示 WAC 出库 COGS 与调账额 |
| `GET /api/stats/inventory-valuation?warehouseCode=` | `stats:dashboard:read` | 返回全仓及分仓的在库总量、存货总货值、SKU 数汇总与可选分页明细 |
| `GET /api/stats/fulfillment?from=&to=` | `stats:dashboard:read` | 返回区间内完成多包裹货件数、完成调拨单数、调拨件数、采购入库与退货净额 |
| `POST /api/stats/admin/rebuild` | `stats:admin:write` | Body `{ fromDate?, toDate? }`：从 `stats_fact_journal` 全量或按区间重放重建 4 张物化宽表，返回重放事实数与耗时 |

---

## 5. 全仓微服务接线清单

严格对齐 `waves-order-sync` / `waves-base` 接入规范：

1. **PostgreSQL 初始化与迁移**：
   - `db/init/01-create-databases.sql`：追加 `CREATE DATABASE waves_stats;`
   - `db/init/02-create-users.sql`：新建 `waves_stats_app`（密码 `waves_stats_pwd`）并授权 `waves_stats` 库 `public` Schema
   - `db/migration/waves-stats/V1__init_schema.sql`：5 张表 DDL
2. **Docker 与可观测性**：
   - `waves-stats/Dockerfile`（`FROM waves-base:local AS build` + 拷贝 `db/migration/waves-stats`）
   - `scripts/docker-build.sh`：`BACKEND_SERVICES` 追加 `waves-stats`
   - `deploy/docker-compose.yml`：注册 `waves-stats`（`:8089`、`db` profile、Kafka/Postgres/**Redis** 健康依赖、`SPRING_DATA_REDIS_HOST: waves-redis`、RBAC、Logstash JSON、OTLP、`mem_limit: 512m`），并在 `waves-gateway.depends_on` 追加 `waves-stats`
   - `deploy/docker-compose.e2e.yml`：追加 `waves-stats`（关闭 OTLP 导出）
   - `deploy/observability/prometheus/prometheus.yml`：追加 `waves-stats:8089` `/actuator/prometheus` 抓取任务
3. **API Gateway 双 YAML（46 → 48 条路由）**：
   - `waves-gateway/src/main/resources/application.yml` 与 `application-docker.yml` 同步新增：
     - `stats-service`：`/api/stats/**` → `:8089`
     - `ops-stats-service`：`/api/ops/waves-stats/**` → `:8089`
4. **CI 与质量门禁目录**：
   - `.github/scripts/affected-modules.py`：`MODULES` 与 `ORDER` 同步注册 `waves-stats`
   - `.ci/pom.xml`：追加 `<module>../waves-stats</module>`
   - `.github/scripts/jacoco-summary.py`：`LINE_THRESHOLD` 增加 `waves-stats` 覆盖率门禁
   - `.github/workflows/e2e.yml`：`E2E_SERVICES` 追加 `waves-stats`
5. **E2E 与冒烟测试（`waves-test`）**：
   - `SmokeConfig.kt`（11 → 12 库）与 `SmokeConfigTest.kt`
   - `DatabaseFlywaySmokeTest.kt`：`dltDbs` 追加 `"waves_stats"`
   - `ServiceUrls.kt`（新增 `STATS` = `:8089`）与 `ServiceUrlsTest.kt`
   - `GatewayRoutingE2ETest.kt`：新增 `/api/stats/overview` 冒烟
   - `ObservabilityEventReliabilityE2ETest.kt`：校验 `/api/ops/waves-stats/dlt` 管理员 RBAC
   - 新增 `StatsDashboardE2ETest.kt`（`@Tag("integration")`）

---

## 6. 前端 B2 经营看板规划（`waves-frontend/`）

1. **路由与导航**：
   - 新增 `src/routes/_authed/dashboard/index.tsx`（路由 `/dashboard`）。
   - `nav-config.ts` 顶部新增「概览 → 经营看板」（`permission: "stats:dashboard:read"`），`routes/index.tsx` 保持 `findFirstPermittedRoute` 自动分流，避免 `/` 前缀高亮冲突；更新 `nav-config.test.ts`。
2. **零依赖轻量图表组件（`src/features/stats/`）**：
   - `StatsTrendChart.tsx`：纯 React + SVG 多序列折线/面积图，支持图例开关序列与悬停 Tooltip，颜色绑定 `--chart-1..5`，最小字号 `12px`。
   - `StatsBarBreakdown.tsx`：响应式横向占比条（平台/店铺业绩、各仓存货货值分布）。
3. **页面 3 区块布局（与原型预览一致）**：
   - 顶部：`B2PageHeader` + 时间范围 Pills（近 7 天 / 近 30 天 / 本季度）+ 平台筛选 Pills（全部 / Amazon / Shopify / WavesShop）。
   - 总览 Tab：6 张 KPI 卡片（营收/GMV、COGS、毛利与毛利率、订单数、运费支出、全仓存货总货值，含环比变化）+ 趋势折线图 + 店铺占比 / 各仓货值双栏。
   - SKU 与排行 Tab：采购入库/采退/多包裹签收/调拨完成 4 卡摘要条 + 可排序 Top SKU 表格（支持切换 `PLATFORM_SKU` 订单销量视图与 `SKU` WAC 成本视图）。
4. **Schema、API 与运维接线**：
   - `src/lib/schemas/stats.ts`（全部响应 `.strict()`）+ `src/lib/api/stats.ts` + `src/lib/queries/use-stats.ts`。
   - `src/lib/schemas/ops.ts`：`DLT_OPS_SERVICES` 注册 `waves-stats`（含其 9 个监听原始主题名）。
   - **Node-only Vitest 单测**：覆盖 `stats.ts` `.strict()` Schema、API 路由拼装、趋势补零/毛利率纯函数与 `ops.ts` / `nav-config.ts`。

---

## 7. 分步实施拆单方案（4 步 PR）与出口验收标准

### 7.1 分步拆单计划

| 步骤 | 建议 PR 范围 | 核心交付物 | 前置依赖 |
|---|---|---|---|
| **第 1 步（1/4）** | `waves-common` 契约 + `waves-inventory` 增量透传 + `waves-stats` 服务底座与全仓接线 | `BusinessException` 新增 `9201–9204`；`InventoryCostChangedPayload` 兼容追加 `qtyDelta`/`costDeltaBase` 并由 `waves-inventory` 透传；`waves-stats` 骨架、`StatsPermission`、`db/init`、Flyway `V1`、Dockerfile、Compose、Prometheus、Gateway 双 YAML（46→48 路由）、CI 目录（`affected-modules.py` / `.ci/pom.xml` / `jacoco-summary.py` / `e2e.yml`） | 无 |
| **第 2 步（2/4）** | `waves-stats` ACL 防腐翻译层、标准化事实日志与预聚合引擎 | `StatsFactEvent` sealed interface；4 个纯函数 Translator（9 主题映射，显式隔离 `PurchaseCostAdjusted` 防双计）；`stats_fact_journal` + 4 张宽表双 Profile 仓储；Kafka Listener + `lastLedgerSeq` 防乱序 + `rebuild` 重放；单测覆盖翻译、幂等、乱序、重放与 JaCoCo 门禁 | 第 1 步 |
| **第 3 步（3/4）** | `waves-stats` 查询 API + 前端 `/dashboard` B2 看板与单测 | 6 个查询接口 + 1 个管理员重建接口；`/dashboard` 经营看板 + 零依赖 SVG 图表组件 + Zod `.strict()` + `ops.ts` + `nav-config.ts`；Node-only Vitest 单测全绿 | 第 2 步 |
| **第 4 步（4/4）** | `waves-test` 12 库 `db-smoke` + `StatsDashboardE2ETest` + 全栈实跑验收 | `SmokeConfig`（12 库）、`DatabaseFlywaySmokeTest`、`GatewayRoutingE2ETest`、`ObservabilityEventReliabilityE2ETest`、`StatsDashboardE2ETest`；Compose `db` 全栈实跑验证（含 `rebuild` 一致性与 DLT 净度）；更新 `docs/roadmap.md` 收口 | 第 3 步 |

### 7.2 出口验收标准

- [ ] **ACL 上游隔离与零双计验证**：上游异构事件全部经纯函数 Translator 转换为 6 类标准 `StatsFactEvent` 后落入 `stats_fact_journal`；`PurchaseCostAdjusted` 不造成 COGS 双计；`PLATFORM_SKU` 与 `SKU` 严格分维度存储不混键。
- [ ] **幂等与乱序安全**：同一 `eventId` 重复投递仅入账一次；`InventoryCostChanged` 低 `ledgerSeq` 迟到事件绝不覆盖高 `ledgerSeq` 的 `stats_inventory_valuation_snapshot`。
- [ ] **重放重建完全一致**：调用 `POST /api/stats/admin/rebuild` 从 `stats_fact_journal` 重放生成的 4 张宽表，与增量实时投影结果逐项完全一致。
- [ ] **毛利与成本口径守恒**：`overview.grossProfitBase == receivableBase - cogsBase - freightBase`，`COGS` 直接来源于 `InventoryCostChanged` 增量字段且与 `waves-inventory` WAC 凭证一致。
- [ ] **前端看板与质量门禁全绿**：`waves-stats` 单测与 JaCoCo 门禁达标；`waves-frontend` `pnpm typecheck && pnpm lint && pnpm test && pnpm build` 全绿，`/dashboard` 在 B2 风格下支持时间/平台筛选、SVG 趋势交互与权限分流。
- [ ] **全栈 E2E 与 12 库 `db-smoke` 全绿**：Compose `db` 栈下 12 库 Flyway、`smoke`、`db-smoke`、全量 `integration`（含 `StatsDashboardE2ETest`）与事后 `KafkaDltSmokeTest` 全部通过，容器 0 异常重启。
