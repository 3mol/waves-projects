# 阶段 3 · 第 2 站：渠道库存与平台可售数量上报技术方案

> 状态：规划中（2026-12-06）
>
> 基准：`main`（`422447d`）
>
> 关联路线图：[`docs/roadmap.md`](roadmap.md)（阶段 3 第 1 站 PR #86–#89 已完成，本站基于已落地的 `waves-base` 多店铺/字典与 `waves-inventory` 仓库区域/店铺规则，打通「多店铺刊登 → 中央库存聚合 → 逻辑库存动态拆分 → 平台可售数量计算与上报」完整闭环）

---

## 1. 背景、目标与核心口径

阶段 3 第 1 站（[`docs/phase3-step1-base-data-plan.md`](phase3-step1-base-data-plan.md)）已正式启用 `waves-base`（`:8084`）承载数据字典与平台多店铺主数据（`Shop`），并在 `waves-inventory`（`:8086`）补齐了仓库的国家/区域属性（`countryCode` / `regionCode`）以及店铺库存与上报规则配置表 `shop_inventory_rule`。

第 2 站的目标是在上述底座之上，真正打通多店铺运营的渠道库存拆分与平台可售数同步闭环：

1. **补齐商品刊登与销售订单的店铺维度**：让同一内部 SKU 支持在同平台多个店铺分别刊登（如 Amazon 美区店 1 / 美区店 2）并独立维护可售库存、独立拉单与履约回溯。
2. **建设三层衍生库存计算引擎（`waves-inventory`）**：从物理可用库存逐层推导出**中央库存**、**逻辑库存**与**可售库存**，在并发、乱序与重复事件场景下严格守住**数学不超卖**不变量。
3. **打通事件驱动防抖重算与平台双向同步闭环（`waves-inventory` → `waves-order-sync`）**：基于既有 Transactional Outbox 与 DLT 归档重放体系，通过防抖合并、增量 Diff 剪枝与单调版本号保证高吞吐下的低风暴与最终一致，同时将 `waves-order-sync` 升级为支持 `in-memory`/`db` 双 Profile 的渠道双向同步服务。

### 1.1 四层库存核心口径定义

| 层级 | 名称 | 归属服务与载体 | 口径与职责 |
|---|---|---|---|
| 第 0 层 | **物理库存（Physical Stock）** | `waves-inventory` · `inventory(warehouse_code, sku_code)` | 唯一事实源，维护 `availableQty` / `lockedQty` / `inTransitQty` / `unavailableQty` 四量；所有跨模块物理变动只经入库单 / 出库单驱动。 |
| 第 1 层 | **中央库存（Central Stock）** | `waves-inventory` · 动态聚合视图 `CentralInventoryService` | 指定启用状态仓库集合 `W`（全仓，或按规则过滤仓库区域 / 白名单）上某内部 SKU 的 `availableQty` 汇总：`CentralQty(W, sku) = SUM(max(0, availableQty))`。 |
| 第 2 层 | **逻辑库存（Logical Stock）** | `waves-inventory` · `logical_inventory` + `logical_inventory_flow` | 在某隔离分池 `scopeKey` 的中央库存之上，按店铺规则与 SKU 级覆写动态分配的渠道可用量，支持三种模式：<br>- `DISABLED`：不开启，不参与池拆分，直通范围中央库存；<br>- `EXCLUSIVE`：店铺独占，按优先级与独占配额优先划拨；<br>- `SHARED_POOL`：共享池按比例分配，随物理可用量、规则或刊登变动触发动态重算。 |
| 第 3 层 | **可售库存（Sellable Stock）** | `waves-inventory` · `sellable_inventory_snapshot` | 按 `(shopCode, platformSku)` 结合 `sellableSource`（`CENTRAL` / `LOGICAL`）与安全库存缓冲 `safetyStock` 计算出的平台实际可售上报数量：`sellableQty = max(0, baseQty - safetyStock)`。 |

### 1.2 全链路架构与单向无环数据流

```mermaid
flowchart TB
    subgraph Base["基础数据域 waves-base :8084"]
        SH["Shop 多店铺主数据 / Dict 数据字典"]
    end

    subgraph Goods["商品域 waves-goods :8081"]
        GD["Goods 刊登 (shopCode, platformSku) -> relatedSkuCode"]
        GOUT["Outbox: GoodsListingChanged"]
        GD -->|同事务写入| GOUT
    end

    subgraph Inventory["库存与渠道计算域 waves-inventory :8086"]
        INV["InventoryService 物理四量写路径"]
        IOUT1["Outbox: InventoryAvailableChanged"]
        RULE["ShopInventoryRule / ShopSkuInventoryRule / Warehouse"]
        QUEUE["sellable_recalc_queue (按 skuCode 防抖合并)"]
        WORKER["ChannelInventoryRecalcWorker<br/>单 SKU 全量重算 + 增量 Diff + 单调 reportVersion"]
        SNAP["logical_inventory / sellable_inventory_snapshot"]
        IOUT2["Outbox: SellableInventoryReportRequested"]

        INV -->|改 availableQty 同事务| IOUT1
        IOUT1 -->|域内 Kafka 消费| QUEUE
        RULE -->|规则或仓库变更直写| QUEUE
        QUEUE --> WORKER
        RULE --> WORKER
        INV -.->|读取物理 availableQty| WORKER
        WORKER --> SNAP
        WORKER -->|同事务增量触发| IOUT2
    end

    subgraph Sync["渠道双向同步域 waves-order-sync :8090"]
        REP_C["SellableInventoryReportConsumer<br/>幂等去重 + 单调 reportVersion 防乱序"]
        ADAPT["InventoryReporter (Mock / Amazon 占位)"]
        STATE["inventory_report_state / inventory_report_record"]
        DLT["SellableInventoryReportRequested-dlt -> /ops/events"]
        PULL["OrderSynchronizer 拉单 (透传 shopCode)"]

        REP_C --> ADAPT --> STATE
        REP_C -.->|失败 3 次进死信| DLT
    end

    subgraph Order["订单履约域 waves-order :8082"]
        SO["SalesOrder (透传 shopCode)"]
    end

    GD -.->|Feign 校验店铺| SH
    RULE -.->|Feign 校验店铺与字典| SH
    GOUT -->|Kafka| QUEUE
    GD -.->|Feign 查询 ON_SALE 刊登| WORKER
    IOUT2 -->|Kafka| REP_C
    PULL -->|Kafka: PlatformOrderReceived| SO
    GD -.->|Feign 解析 shopCode + platformSku| PULL
    GD -.->|Feign 校验并解析 productSku| SO
```

### 1.3 关键架构边界决策

1. **严格单向无环事件流，不回写 `waves-inventory`**：
   - 计算与派发真相归属 `waves-inventory`（`sellable_inventory_snapshot` 记录最新可售数、计算时间与已派发 `reportVersion`）；
   - 平台触达与回执真相归属 `waves-order-sync`（`inventory_report_state` 与 `inventory_report_record`）；
   - **不设计** `waves-order-sync → waves-inventory` 的回执回写事件，避免形成跨服务事件环与双写状态不一致；上报失败通过 Kafka 3 次重试 + `dead_letter_event` 归档 + `/ops/events` 重放兜底，或由 `waves-inventory` 发起人工/定时强制对账（`forceReport = true`）递增新版本号自愈。
2. **`shop_code` 全链路强制非空（`NOT NULL`），历史数据统一回填默认店铺 `WAVESSHOP`（展示名 `WavesShop`）**：
   - **业务不变量**：商品刊登（`Goods`）创建时必须选择店铺，销售订单（`SalesOrder` / `PlatformOrder`）必须归属明确店铺，全链路不留可空悬空分支与无店铺盲猜逻辑；
   - **默认店铺规范**：`waves-base` 通过 `V3__seed_default_shop.sql` 与 `in-memory` 种子器内置系统默认店铺（`shop_code = 'WAVESSHOP'`、`shop_name = 'WavesShop'`、`sales_platform = 'INDEPENDENT'`、`status = 1`）。编码固定存大写 `WAVESSHOP`，与既有 `ShopService` 及 `ShopInventoryRuleService` 的 `.trim().uppercase()` 规范 100% 对齐，避免混写大小写导致 PostgreSQL 精确匹配 404（调用方传入 `"WavesShop"` 亦会自动标准化为 `"WAVESSHOP"`）；
   - **存量迁移策略**：`goods` 与 `sales_order` 的 `V2` 迁移统一采用「新增 `shop_code` → 将存量行回填为 `'WAVESSHOP'` → 设 `NOT NULL`」路径。
3. **基于当前物理可用库存的全量重算（State-based），而非增量 Delta 累加**：
   - 物理库存每次变化仅通知「该 `skuCode` 需要重算」，Worker 读取最新物理可用库存、最新规则与刊登重新计算全量分配结果。即使消息乱序、合并或重投，最终结果天然收敛且绝对不超卖。
4. **按规范化 `scopeKey` 分池独立核算逻辑库存**：
   - 同一物理仓范围指纹 `scopeKey` 下的店铺组成一个逻辑库存分配池，池内严格守恒（所有独占 + 共享池分配总量 ≤ 该池中央库存）；
   - 若运营故意将不同店铺配置了有交集的仓库范围（例如店铺 A 限定 `WH-US-1`，店铺 B 限定 `REGION:NA` 包含 `WH-US-1` 与 `WH-US-2`），属于跨池共享，系统在各自 `scopeKey` 内独立核算，并在规则管理页与渠道监控页显式标出「跨池物理仓重叠提示」，不引入复杂多目标线性规划黑盒。
5. **`waves-order-sync` 升级双 Profile（`in-memory` / `db`）**：
   - 保留服务端口 `:8090` 与网关前缀 `/api/sync/**`；新增独立库 `waves_order_sync`、Flyway 迁移、JPA 仓储与 DLT 归档（`SellableInventoryReportRequested-dlt`），使上报水位版本、回执流水与死信运维可在容器重启后持久保留。
6. **组合品（`SkuType.BUNDLE`）可售数量计算口径**：
   - 核实 `waves-order` 现行 `FulfillmentOrderService` 按 `SalesOrderItem.productSku` 直接建出库单锁库（尚未拆解 `Sku.bundleComponents`）。因此第 2 站保持与履约扣减一致口径：直接按 `Goods.relatedSkuCode` 对应库存记录计算可售数，防止误按子件 BOM 折算造成有货算成 0；同时在 `SellableQtyCalculator` 中封装策略扩展点，待后续开启组合品拆单履约时再切换为 `min_c floor(baseQty(c) / qty(c))`。
7. **刊登下架（`OFF_SALE` / `SUSPENDED`）默认策略**：
   - 当 `Goods` 从 `ON_SALE` 变为 `OFF_SALE` / `SUSPENDED` 时，默认停止自动上报（不自动推 `0` 覆盖平台侧可能的手工停售或促销库存设置），仅从自动调度集合移除；同时通过配置项 `waves.inventory.channel.zero-on-off-sale=false` 预留按需开启「下架自动推 0」的开关，运营也可手动触发指定刊登的强制上报。

---

## 2. 现状盘点（2026-12-06 `main` `422447d` 实测）

| 模块 / 组件 | 当前代码现状 | 本站需补齐与改造的内容 |
|---|---|---|
| `waves-base` & `clients/base-client` | 已完成字典与 `Shop` CRUD（含 4 组种子字典）；`BaseShopFeignClient` 已提供 `getByShopCode` 与 `listActiveShops` | 新增 `V3__seed_default_shop.sql` 与 `in-memory` 种子器，内置默认店铺 `WAVESSHOP`（展示名 `WavesShop`）；供 `waves-goods`、`waves-inventory` 校验店铺存在性与活跃态（`waves-inventory` 加短 TTL 活跃店铺缓存） |
| `waves-goods` | `Goods` 唯一约束为全局 `platform_sku`；无 `shop_code`；无 `waves-base-client` 与 `waves-eventing` 依赖；`deploy/docker-compose.yml` 已配置 `depends_on: kafka` | 新增**非空** `shop_code`（历史数据回填 `WAVESSHOP`）与标准联合唯一索引 `uk_goods_shop_platform_sku(shop_code, platform_sku)`（`V2`）；建品强制必选店铺，接入 `base-client` 校验店铺及平台一致性；接入 `waves-eventing` 与 `Outbox` 发布 `GoodsListingChanged`；新增按店查询/变更店铺接口 |
| `clients/goods-client` | `GoodsClientResponse` 仅有 `platformSku` / `salesPlatform` / `salesStatus` / `relatedSkuCode`；`GoodsFeignClient` 无按 `skuCode` / `shopCode` 查询接口 | `GoodsClientResponse` 追加非空 `shopCode: String = ""`；新增 `listGoodsBySkuCode`、`listGoodsByShop`、`getGoodsByShopAndPlatformSku` 并补齐契约测试 |
| `waves-order` | `SalesOrder`、`CreateSalesOrderRequest`、`SalesOrderResponse`、`PlatformOrderConsumer` 均无 `shopCode`；`resolvePlatformSkus` 仅按 `platformSku` 匹配 | 新增**非空** `sales_order.shop_code`（历史数据回填 `WAVESSHOP`，`V2`）；请求/响应/消费端强制透传非空 `shopCode`；按 `(shopCode, platformSku)` 精确解析；支持 `?shopCode=` 筛选 |
| `waves-inventory` | 已有 `Warehouse(countryCode, regionCode)`、`ShopInventoryRule(V4)`、`V1–V5` 迁移；已启用 DLT（`ShipmentCompleted-dlt`），**尚未启用 Outbox**；`InventoryService` 含 10 个核心变动方法（8 条改 `availableQty` 入口，3 条不改） | `InventoryService` 改 `availableQty` 的 8 条路径同事务发 `InventoryAvailableChanged`（开启 Outbox）；新增 `V6` 迁移（5 张表）；实现中央库存、SKU 级覆写、逻辑库存分配引擎、防抖队列 Worker 与 `SellableInventoryReportRequested` 发布及对账接口 |
| `waves-order-sync` | 当前纯 `in-memory`（无 JPA / Flyway / PostgreSQL / DLT）；仅单向拉单 `OrderSynchronizer`（`Mock` + `Amazon` 占位），`PlatformOrder` 无 `shopCode` | 升级双 Profile（`in-memory` / `db`）与 `waves_order_sync` 库；拉单强制透传非空 `shopCode`；抽象 `InventoryReporter`（`Mock` + `Amazon` 占位）；消费 `SellableInventoryReportRequested` 并落状态机、流水台账与 DLT |
| `waves-gateway` & `ops` | 当前共 41 条路由，缺 `ops-goods-service` 与 `ops-order-sync-service`；`waves-frontend/src/lib/schemas/ops.ts` 静态列表未含 `goods`/`inventory` Outbox 与 `order-sync` DLT | 网关补充 `/api/ops/waves-goods/**` 与 `/api/ops/waves-order-sync/**`（41 → 43 条）；前端 `ops.ts` 同步更新静态 Outbox/DLT 服务清单 |
| `waves-test` | `SmokeConfig.EXPECTED_DATABASES` 目前仅列 9 库（尚漏第 1 站新增的 `waves_base`）；`DatabaseFlywaySmokeTest` 仅校验 4 Outbox / 4 DLT 库 | `EXPECTED_DATABASES` 补齐 `waves_base` 与 `waves_order_sync`（11 库），同步更新 Outbox（6 库）/ DLT（5 库）校验；同步更新既有集成/冒烟测试（建品与下单显式传入 `shopCode`，如默认 `WAVESSHOP` 或测试店铺），并新增 `ChannelInventoryE2ETest` |

---

## 3. 店铺维度补齐设计（`waves-base`、`waves-goods`、`waves-order-sync`、`waves-order`）

### 3.1 `waves-base`：内置默认店铺 `WAVESSHOP`（`WavesShop`）

为保证全系统存量商品、存量销售订单以及不指定自定义店铺的基础测试都有确定、合法的店铺归属，`waves-base` 预置系统默认店铺：

- **默认店铺定义**：`shop_code = 'WAVESSHOP'`、`shop_name = 'WavesShop'`、`sales_platform = 'INDEPENDENT'`、`status = 1`。
- **大小写规范说明**：`waves-base` 的 `ShopService` 与 `waves-inventory` 的 `ShopInventoryRuleService` 均对 `shopCode` 执行 `.trim().uppercase()` 标准化；因此数据库与内存主键统一存储全大写 `'WAVESSHOP'`（展示名 `shop_name` 保留 `'WavesShop'`），调用方即使传入 `"WavesShop"` 也会自动归一化为 `"WAVESSHOP"`，杜绝 PostgreSQL 精确匹配 404。
- **双 Profile 种子实现**：
  - `db` profile（`db/migration/waves-base/V3__seed_default_shop.sql`）：
    ```sql
    INSERT INTO shop (shop_code, shop_name, sales_platform, status)
    VALUES ('WAVESSHOP', 'WavesShop', 'INDEPENDENT', 1)
    ON CONFLICT (shop_code) DO NOTHING;
    ```
  - `in-memory` profile：在启动种子器（扩展 `BuiltinDictSeeder` 或新增同包 `BuiltinShopSeeder`）中幂等写入同款 `WAVESSHOP` 记录，保证 `in-memory` 与 `db` 行为完全一致。

### 3.2 `waves-goods`：商品刊登强制 `shopCode` 非空与联合唯一约束

#### 数据模型与 Flyway 迁移（`db/migration/waves-goods/V2__goods_shop_code.sql`）

现有 `goods` 表对 `platform_sku` 建有全局唯一索引 `uk_goods_platform_sku`。为支持「同一外部平台 SKU 编码在不同店铺各自刊登」且强制商品归属明确店铺，直接升级为**非空 `shop_code` + 标准联合唯一索引**，存量历史记录统一归属默认店铺 `WAVESSHOP`：

1. `ALTER TABLE goods ADD COLUMN shop_code VARCHAR(64);`
2. `UPDATE goods SET shop_code = 'WAVESSHOP' WHERE shop_code IS NULL;`
3. `ALTER TABLE goods ALTER COLUMN shop_code SET NOT NULL;`
4. `DROP INDEX uk_goods_platform_sku;`
5. `CREATE UNIQUE INDEX uk_goods_shop_platform_sku ON goods (shop_code, platform_sku);`（同店铺内 `platform_sku` 唯一，不同店铺允许同名 `platform_sku`）
6. 辅助索引：`idx_goods_shop_code (shop_code)`、`idx_goods_shop_status (shop_code, sales_status)`。

`InMemoryGoodsRepository` 同步收口为单一联合唯一性判定 `existsByShopCodeAndPlatformSku(shopCode, platformSku)` 及按 `(shopCode, platformSku)` 精确查询方法，确保 `in-memory` 与 `db` 行为零差异。

#### 校验规则与接口演进

- **创建商品刊登（`POST /api/goods`）**：
  - `CreateGoodsRequest` 新增**必填**字段 `@field:NotBlank(message = "店铺编码不能为空") val shopCode: String`（服务端自动执行 `.trim().uppercase()`）；
  - 通过 `clients/base-client` 的 `BaseShopFeignClient.getByShopCode` 校验店铺存在（受 `waves.base.validation.enabled` 开关控制，隔离局部单测）：
    - 若请求未显式传 `salesPlatform` 或传空，自动取 `shop.salesPlatform.name`；
    - 若同时传入 `salesPlatform` 与 `shopCode`，必须校验 `salesPlatform.equals(shop.salesPlatform.name, ignoreCase = true)`，不一致抛出 `BusinessException.GOODS_SHOP_PLATFORM_MISMATCH (1020)`。
- **变更刊登归属店铺（`PUT /api/goods/{id}/bind-shop`）**：
  - 用于变更刊登所属店铺（例如将历史迁移归属 `WAVESSHOP` 的存量商品改绑至正式业务店铺）；
  - 校验目标店铺存在且平台与 `goods.salesPlatform` 一致，通过后更新 `shopCode` 并检测 `(shopCode, platformSku)` 冲突（冲突抛 `PLATFORM_SKU_DUPLICATE (1002)`）。
- **查询接口扩展**：
  - `GET /api/goods`：新增可选筛选参数 `shopCode`、`salesPlatform`、`salesStatus`（不传保持全量分页向后兼容）；
  - `GET /api/goods/by-shop/{shopCode}`（支持可选 `?salesStatus=ON_SALE`）；
  - `GET /api/goods/by-shop/{shopCode}/platform-sku/{platformSku}`；
  - 保留既有 `GET /api/goods/by-platform-sku/{platformSku}` 仅作兼容快捷查询：当全库仅命中 1 条记录时正常返回；当跨多店铺命中 ≥ 2 条记录时抛出 `BusinessException.GOODS_PLATFORM_SKU_AMBIGUOUS (1021)`，提示调用方改用按 `(shopCode, platformSku)` 查询。

#### 刊登变更领域事件（`GoodsListingChanged`）

`waves-goods` 接入 `waves-eventing`（在 `application-db.properties` 开启 `waves.eventing.outbox.enabled=true`），在以下 4 个写操作同事务内通过 `EventPublisher` 发布 `GoodsListingChanged`：
- `createGoods`（仅当创建时 `salesStatus == ON_SALE` 或 `relatedSkuCode != null`）；
- `updateStatus`（状态进入或离开 `ON_SALE`）；
- `linkSku`（换绑或首次绑定 `relatedSkuCode`）；
- `bindShop`（变更归属 `shopCode`）。

> 事件 `aggregateId`（Kafka key）取 `relatedSkuCode ?: previousRelatedSkuCode ?: platformSku`，确保同一内部 SKU 的刊登变更保序投递；若 `linkSku` 发生改绑 SKU，分别以新旧 `relatedSkuCode` 触发通知，确保旧 SKU 也能同步清理/重算。

### 3.3 `clients/goods-client` 契约扩展

- `GoodsClientResponse` 追加非空 `val shopCode: String = ""`（带默认值仅用于旧单测构造兼容；`waves-goods` 服务端返回保证非空）。
- `GoodsFeignClient` 新增 3 个只读查询方法（统一返回 `ResponseDto<...>`，调用方使用 `ResponseDto.unwrapOrThrow`）：
  - `GET /api/goods/by-sku/{skuCode}` → `listGoodsBySkuCode(@PathVariable skuCode: String): ResponseDto<List<GoodsClientResponse>>`
  - `GET /api/goods/by-shop/{shopCode}` → `listGoodsByShop(@PathVariable shopCode: String, @RequestParam(required = false) salesStatus: SalesStatus? = null): ResponseDto<List<GoodsClientResponse>>`
  - `GET /api/goods/by-shop/{shopCode}/platform-sku/{platformSku}` → `getGoodsByShopAndPlatformSku(@PathVariable shopCode: String, @PathVariable platformSku: String): ResponseDto<GoodsClientResponse>`

### 3.4 `waves-order-sync` 拉单与 `waves-order` 销售订单透传非空 `shopCode`

1. **拉单模型与事件透传**：
   - `PlatformOrder` 新增非空字段 `val shopCode: String`；`PlatformOrderPayload`（`waves-common`）新增非空字段 `val shopCode: String = "WAVESSHOP"`（仅保留反序列化默认值以平滑兼容滚动更新瞬间的在途消息）；
   - `PlatformSkuPoolLoader` 将原 `List<String>` 缓存升级为 `List<ListingEntry(platformSku, shopCode, salesPlatform)>`；
   - `MockOrderFactory` 生成随机订单时直接按 `shopCode` 分组抽取在售刊登集合，保证单笔订单内所有明细同属一个非空 `shopCode` 与对应的 `salesPlatform`，并透传至 `PlatformOrderReceived`。
2. **`waves-order` 订单落地非空 `shopCode` 与精确解析**：
   - 新增迁移 `db/migration/waves-order/V2__sales_order_shop_code.sql`：
     1. `ALTER TABLE sales_order ADD COLUMN shop_code VARCHAR(64);`
     2. `UPDATE sales_order SET shop_code = 'WAVESSHOP' WHERE shop_code IS NULL;`
     3. `ALTER TABLE sales_order ALTER COLUMN shop_code SET NOT NULL;`
     4. `CREATE INDEX idx_sales_order_shop_code ON sales_order (shop_code);`
   - `CreateSalesOrderRequest` 新增必填 `@field:NotBlank(message = "店铺编码不能为空") val shopCode: String`（服务端统一 `.trim().uppercase()`）；`SalesOrderResponse` 与 `PlatformOrderConsumer` 透传非空 `shopCode`；`GET /api/sales-order` 新增可选 `?shopCode=` 筛选；
   - **`SalesOrderService.resolvePlatformSkus(shopCode, platformSkus, salesPlatform)` 简化为单一确定路径**：
     - 直接调用 `goodsFeignClient.listGoodsByShop(shopCode, SalesStatus.ON_SALE)` 一次加载该店铺在售刊登（或单 SKU 时调用 `getGoodsByShopAndPlatformSku(shopCode, platformSku)`），校验刊登处于 `ON_SALE`、刊登 `shopCode` 与订单 `shopCode` 一致（否则抛 `SALES_ORDER_SHOP_MISMATCH (2013)`）、平台一致且 `relatedSkuCode` 非空，彻底移除跨店同名模糊匹配分支。

---

## 4. 中央库存、逻辑库存与可售库存计算引擎（`waves-inventory`）

### 4.1 仓库范围过滤与 `scopeKey` 分池规则

针对每条店铺规则 `ShopInventoryRule`，仓库参与范围严格按以下优先级确定（**且仅纳入启用仓库 `warehouse.status == 1`**）：

1. 若 `warehouseCodes` 非空 → 仅纳入白名单内处于启用态的仓库，分池标识 `scopeKey = "WH:" + warehouseCodes.sorted().joinToString(",")`；
2. 否则若 `warehouseRegions` 非空 → 纳入 `warehouse.regionCode` 命中任一指定区域的启用态仓库，分池标识 `scopeKey = "REGION:" + warehouseRegions.sorted().joinToString(",")`；
3. 否则（均为空）→ 纳入全仓所有启用态仓库，分池标识 `scopeKey = "GLOBAL"`。

- **范围中央库存**：`CentralQty(W, skuCode) = SUM_{w in W} max(0, inventory[w, skuCode].availableQty)`。`CentralInventoryService` 同时提供全局视图与指定 `regionCodes` / `warehouseCodes` 的实时聚合查询接口。
- **跨池重叠检测**：后台提供诊断方法检测「启用逻辑库存（`EXCLUSIVE` / `SHARED_POOL`）的店铺间，不同 `scopeKey` 所覆盖物理仓集合是否存在交集」；若存在交集，在店铺规则配置页与渠道监控页高亮提醒运营人员避免无意识重复超卖。

### 4.2 SKU 级渠道库存策略覆写（`shop_sku_inventory_rule`）

第 1 站在 `ShopInventoryRule` 维护了店铺级默认规则（`logicalStockMode`、`shareRatio`、`safetyStock`、`reportEnabled`）。在多品运营中，常出现「全店按共享池 40% 分配，但爆款 SKU-A 由旗舰店独占 200 件」的需求，因此第 2 站新增 `shop_sku_inventory_rule` 承载 `(shopCode, skuCode)` 级精调覆写：

| 字段 | 类型 | 说明与默认合并逻辑 |
|---|---|---|
| `shop_code` | `VARCHAR(64) NOT NULL` | 店铺编码 |
| `sku_code` | `VARCHAR(64) NOT NULL` | 内部产品 SKU 编码（与 `shop_code` 构成唯一键） |
| `mode_override` | `VARCHAR(32) NULL` | 可空；非空时覆盖店铺默认 `logical_stock_mode`（`DISABLED` / `EXCLUSIVE` / `SHARED_POOL`） |
| `exclusive_quota` | `INT NULL` | `EXCLUSIVE` 模式下的最大独占配额（≥ 0）；为空时按 `0` 处理 |
| `exclusive_priority` | `INT NOT NULL DEFAULT 100` | 独占抢占优先级（数值越小优先级越高，相同按 `shopCode` 字典序） |
| `share_ratio_override` | `NUMERIC(5,4) NULL` | 可空；`SHARED_POOL` 模式下非空时覆盖店铺默认 `share_ratio` |
| `safety_stock_override` | `INT NULL` | 可空；非空时覆盖店铺默认 `safety_stock` |
| `report_enabled_override` | `BOOLEAN NULL` | 可空；非空时覆盖店铺默认 `report_enabled` |
| `version` | `BIGINT NOT NULL` | `@Version` 乐观锁 |

**配置合并与降级不变量**：
- 仓库筛选范围（`warehouseRegions` / `warehouseCodes`）与 `sellableSource` 保留在店铺规则层，保持分池模型简洁可控；
- 若某 SKU 的 `mode_override == SHARED_POOL`，必须确保生效分配比例在 `(0, 1]`（否则保存校验拦截 `SHOP_SKU_RULE_INVALID (5041)`）；
- 若店铺默认 `sellableSource == LOGICAL`，但某 SKU 覆写为 `mode_override == DISABLED`，运行时**自动安全降级**为取范围中央库存（并在可售快照中记录 `effectiveSellableSource = CENTRAL`），避免悬空出错。

### 4.3 逻辑库存核心分配算法（`LogicalInventoryAllocator`）

对同一 `scopeKey` 分池下的单个 `skuCode`，设启用态店铺规则合并后的有效配置集合为 $P$，该池中央可用库存总量 $C \ge 0$。分配过程为纯函数（无副作用，便于完备单元测试）：

1. **Step 1 · `EXCLUSIVE` 店铺独占优先扣减**：
   - 取所有 `effectiveMode == EXCLUSIVE` 且店铺状态启用的记录，按 `(exclusivePriority ASC, shopCode ASC)` 稳定排序；
   - 初始化池剩余可用量 $R \leftarrow C$；
   - 对每家独占店铺 $i$：
     - 期望独占配额 $q_i = \max(0, \text{exclusiveQuota}_i \text{ or } 0)$；
     - 实得逻辑库存 $\text{alloc}_i = \min(q_i, R)$；
     - 更新 $R \leftarrow R - \text{alloc}_i$。
   - *说明*：若运营希望某店铺独占某批物理仓全部库存而无上限封顶，只需配置该店独享一个仓库白名单并设为 `DISABLED` + `CENTRAL` 直通，逻辑清晰零歧义。
2. **Step 2 · `SHARED_POOL` 共享池按比例分配**：
   - 取所有 `effectiveMode == SHARED_POOL` 且店铺状态启用的记录集合 $J$，记各店生效比例为 $r_j \in (0, 1]$，比例总和 $S = \sum_{j \in J} r_j$：
   - **情形 A（$R == 0$ 或 $J$ 为空）**：全部共享店 $\text{alloc}_j = 0$。
   - **情形 B（$S < 1$，未满额分配）**：按原始比例 $\text{raw}_j = R \times r_j$ 直接向下取整 $\text{alloc}_j = \lfloor \text{raw}_j \rfloor$，**不分配小数余数**（严格保留 $1 - S$ 的公共缓冲余量，符合部分分配语义）。
   - **情形 C（$S == 1$，满额分配）**：$\text{raw}_j = R \times r_j$，先取基准量 $\text{base}_j = \lfloor \text{raw}_j \rfloor$，计算剩余整数余数 $\text{rem} = R - \sum_{j \in J} \text{base}_j$。使用 **最大余数法（Hamilton / Largest Remainder）**，按 `(小数部分 raw_j - base_j 降序, r_j 降序, shopCode 升序)` 依次给前 $\text{rem}$ 家店铺各 `+1`，既保证 $\sum \text{alloc}_j = R$（避免 `R = 1` 出现永远分不出去的死库存），又绝对不超过 $R$。
   - **情形 D（$S > 1$，配置比例超 100% 保护）**：自动按权重归一化 $w_j = r_j / S$（在响应与快照中标记 `ratioNormalized = true` 并在页面告警），再对 $w_j$ 执行与情形 C 相同的向下取整 + 最大余数法，在配置失误时死守**不超卖底线**。
3. **Step 3 · `DISABLED` 模式**：不参与池内扣减或比例瓜分，直接跳过（取可售库存时直读该店对应仓库范围的中央库存）。

#### 数学不变量与典型场景演算表

分配算法必须满足四大不变量：
- $\forall i, \text{alloc}_i \ge 0$（非负）；
- $\sum_{i \in \text{EXCLUSIVE}} \text{alloc}_i + \sum_{j \in \text{SHARED\_POOL}} \text{alloc}_j \le C$（同池严格不超卖）；
- 同等输入下输出确定且幂等（与触发顺序无关）；
- 当 $S \ge 1$ 且 $J \ne \emptyset$ 时，$\sum_{i \in \text{EXCLUSIVE}} \text{alloc}_i + \sum_{j \in \text{SHARED\_POOL}} \text{alloc}_j = \min(C, \sum q_i + R) = C$（满额无死库存）。

| 演算场景 | 池中央库存 $C$ | 店铺生效规则配置 | 分配计算过程 | 最终分配结果 | 说明 |
|---|---:|---|---|---|---|
| **1. 满额分配含余数** ($S = 1$) | `10` | ShopA: `SHARED 0.5`<br/>ShopB: `SHARED 0.3`<br/>ShopC: `SHARED 0.2` | raw = `(5.0, 3.0, 2.0)` -> base = `(5, 3, 2)`，rem = `0`；若 $C = 1$：raw = `(0.5, 0.3, 0.2)` -> base = `0`, rem = `1` -> 最大小数 `0.5` 给 ShopA | $C=10$: `(5, 3, 2)`<br/>$C=1$: `(1, 0, 0)` | 消除 `1` 件低库存死锁，总和恒等于 $C$ |
| **2. 留白缓冲** ($S < 1$) | `10` | ShopA: `SHARED 0.4`<br/>ShopB: `SHARED 0.4` | $S = 0.8 < 1$ -> raw = `(4.0, 4.0)` -> 直接 `floor` | ShopA=`4`, ShopB=`4`（余 `2` 留池） | 若 $C=3$，raw=`(1.2, 1.2)` -> 各得 `1`，余 `1` 不硬分 |
| **3. 比例超限保护** ($S > 1$) | `10` | ShopA: `SHARED 0.8`<br/>ShopB: `SHARED 0.8` | $S = 1.6 > 1$ -> 触发归一化 $w=(0.5, 0.5)$，标记 `ratioNormalized=true` | ShopA=`5`, ShopB=`5` | 配置越界不超卖，前端提示修正比例 |
| **4. 独占竞争 + 共享兜底** | `15` | ShopX: `EXCLUSIVE`（配额 `10`，优先级 `10`）<br/>ShopY: `EXCLUSIVE`（配额 `8`，优先级 `20`）<br/>ShopZ: `SHARED 1.0` | ShopX 先扣 `min(10, 15)=10`，剩 `5`；ShopY 扣 `min(8, 5)=5`，剩 `0`；ShopZ 得 `0` | ShopX=`10`, ShopY=`5`, ShopZ=`0` | 高优独占优先满足；若 $C=25$ 则结果 `(10, 8, 7)` |

### 4.4 可售库存计算口径

针对 `waves-goods` 中处于 `salesStatus == ON_SALE` 的每条商品刊登记录 `(shopCode, platformSku, relatedSkuCode)`（全量具备非空 `shopCode`）：

1. 查询店铺级规则与 SKU 级覆写，合并得到 `effectiveMode`、`effectiveSafetyStock`、`effectiveReportEnabled`；
2. 确定基础可用量 `baseQty`：
   - 若 `rule.sellableSource == LOGICAL` 且 `effectiveMode != DISABLED`：取本次算出的该店铺该 SKU 逻辑库存 `allocatedQty`；
   - 否则：取该店铺仓库范围对应的范围中央库存 `scopedCentralQty`；
3. 计算最终平台可售上报数：`sellableQty = max(0, baseQty - effectiveSafetyStock)`；
4. 若刊登处于下架/暂停、所属店铺停用，或 `effectiveReportEnabled == false`：默认不生成自动上报消息（详见 §1.3 第 7 点）。

### 4.5 全量触发源矩阵（8 类触发源）

| 触发源 | 所属服务 | 触发机制与范围 |
|---|---|---|
| **1. 物理可用库存变动** | `waves-inventory` | `InventoryService` 中实际修改 `availableQty` 的 **8 条写入路径**：`inbound`、`lock`、`unlock`、`outboundFromAvailable`、`inboundFromInTransit`、`qualityHold`、`qualityRelease`、`adjust(qtyType == AVAILABLE)`——同事务写入 Outbox 发布 `InventoryAvailableChanged(skuCode)`，域内消费入防抖队列。<br>*不触发路径*：`outboundFromLocked`（仅扣 `lockedQty`，`availableQty` 已在锁库时扣减）、`inTransit`（仅增 `inTransitQty`）、`adjust` 操作非 `AVAILABLE` 桶。 |
| **2. 商品刊登变更** | `waves-goods` | 建品/上架/下架/关联 SKU/绑定店铺同事务经 Outbox 发布 `GoodsListingChanged`，`waves-inventory` 消费后按 `skuCode` 入防抖队列。 |
| **3. 店铺库存规则变更** | `waves-inventory` | `ShopInventoryRuleService.upsert` 变更逻辑模式、比例、仓库范围、安全库存或 `reportEnabled` 后，使受影响范围及同 `scopeKey` 池下的关联 SKU 入防抖队列。 |
| **4. SKU 级覆写规则变更** | `waves-inventory` | `ShopSkuInventoryRuleService` 创建/修改/删除 `(shopCode, skuCode)` 覆写后，将该 `skuCode` 立即入防抖队列。 |
| **5. 仓库区域或启停状态变更** | `waves-inventory` | `WarehouseService.updateByCode` 修改 `regionCode` 或 `status`（启停）时，找出该仓有库存记录（或全量活跃）的 `skuCode` 入队列。 |
| **6. 店铺主数据状态变更** | `waves-base` → `waves-inventory` | 保持模块简洁，`waves-base` 暂不新增 Kafka Producer；`waves-inventory` 使用 30s 短 TTL 缓存 `BaseShopFeignClient.listActiveShops()`，结合定时对账兜底感知店铺启停。 |
| **7. 人工触发强制对账** | `waves-inventory` | 调用 `POST /api/inventory/channel/reconcile`（支持指定 `skuCode` / `shopCode` / 全量与 `forceReport=true`），绕过防抖与 Diff 立即派发新版本上报。 |
| **8. 定时对账兜底调度** | `waves-inventory` | 后台定时任务（`waves.inventory.channel.reconcile.enabled`，默认开启或间隔 `30m`）核对「最新物理计算值 vs 上次已派发快照」，发现漂移即自动补推自愈。 |

### 4.6 防抖合并、并发锁与防乱序重算架构

为避免高频批处理出入库（例如一次确认 100 行明细或秒级并发下单锁库）产生上报风暴，且杜绝「重算窗口内并发修改导致漏更新」，采用 **`sellable_recalc_queue` 合并队列 + 条件版本号完结** 机制：

1. **事件合并入队（Coalescing Upsert）**：
   `ChannelInventoryEventConsumer` 消费 `InventoryAvailableChanged` / `GoodsListingChanged` 后，按 `sku_code` 执行原子 `UPSERT`（`INSERT ... ON CONFLICT (sku_code) DO UPDATE`）：
   - 首次入队：`earliest_at = NOW()`，`due_at = NOW() + debounceMs`，`status = 'PENDING'`，`version = 1`；
   - 已在排队（合并窗口内再次触发）：保持 `earliest_at` 不变，更新 `due_at = LEAST(earliest_at + maxWaitMs, NOW() + debounceMs)`，`version = version + 1`，`status = 'PENDING'`；
   - 默认参数：`debounceMs = 2000`（2 秒防抖窗口），`maxWaitMs = 10000`（10 秒最大饥饿上限，连续高频变动最多 10 秒必刷一次）；集成/单元测试可配置为 `0ms` 即时执行。
2. **Worker 拉取与单 SKU 串行重算**：
   `ChannelInventoryRecalcWorker` 每 `500ms` 轮询到期任务（或入队后轻唤醒），在 PostgreSQL 下使用 `SELECT ... FOR UPDATE SKIP LOCKED` 批取 `status = 'PENDING' AND due_at <= NOW()`，保证多实例部署下同一 `skuCode` 不并发撞车。
   - **快照队列版本号**：读取当前 `queueVersion = queueRow.version`；
   - **全量重算与增量 Diff 剪枝**：
     1. 从 `inventory` 读取该 `skuCode` 所有启用仓库最新 `availableQty`；
     2. 查询 `goodsFeignClient.listGoodsBySkuCode(skuCode)` 拿到所有关联刊登（含 `ON_SALE` 及 `shopCode`）；
     3. 结合 `ShopInventoryRule`、`ShopSkuInventoryRule` 与活跃店铺集合，按 `scopeKey` 分池执行 `LogicalInventoryAllocator`；
     4. 若某 `(shopCode, skuCode)` 逻辑库存较 `logical_inventory` 当前值有变化，更新 `logical_inventory` 并写一条 append-only 的 `logical_inventory_flow` 变更流水；
     5. 计算每个在售刊登的 `sellableQty`，更新 `sellable_inventory_snapshot`；
     6. 对比 `sellableQty != snapshot.lastDispatchedQty || forceReport`：仅在数值变化或强制对账时，递增 `reportVersion = snapshot.reportVersion + 1`，更新 `lastDispatchedQty = sellableQty`，并在**同一事务**内通过 `EventPublisher`（Outbox）发布 `SellableInventoryReportRequested`；若无变化则跳过发送（记 `waves_channel_recalc_coalesced` 指标）。
3. **条件版本号完结（防漏更新关键一步）**：
   - 重算提交前执行条件更新：
     `UPDATE sellable_recalc_queue SET status = 'DONE', updated_at = NOW() WHERE sku_code = :skuCode AND version = :queueVersion`
   - 若在本次重算执行期间又有新入库/锁库把 `queue.version` 推高为 `queueVersion + 1`，上述 SQL 影响行数为 0，记录保持 `PENDING`，下一轮立即用更新后的物理库存重算，彻底消灭并发窗口漏算竞态。

---

## 5. 平台侧可售数量上报闭环（`waves-order-sync` 双向扩展）

### 5.1 服务双 Profile 持久化升级

目前 `waves-order-sync` 仅跑 `in-memory`，无数据库与 DLT 归档。为持久化保存各平台店铺的可售库存上报水位状态与完整流水台账，并纳入 `/ops/events` 死信重放体系，本站将其升级为完整的双 Profile（`in-memory` / `db`）服务：

- 新增 `spring-boot-starter-data-jpa`、`flyway-core`、`flyway-database-postgresql`、`postgresql` 依赖；
- `db/init/01-create-databases.sql` 与 `02-create-users.sql` 新增 `waves_order_sync` 库与 `waves_order_sync_app` 账号；
- 新增 `waves-order-sync/src/main/resources/application-db.properties`：启用 `ddl-auto=validate`、Flyway（`filesystem:/app/db/migration/waves-order-sync`）与 `waves.eventing.dlt.archive.enabled=true`（`waves.eventing.dlt.archive.topics=SellableInventoryReportRequested-dlt`）；
- `waves-order-sync/Dockerfile` 补充 `COPY db/migration/waves-order-sync /app/db/migration/waves-order-sync`；
- `waves-order-sync/src/main/resources/application.properties` 补充 Kafka Consumer 配置（`group-id=waves-order-sync`、`waves.eventing.consumer.enabled=true`、`spring.json.trusted.packages=cc.miaooo.waves.common.*`）。

### 5.2 `InventoryReporter` 端口与适配器体系

参照现有拉单端口 `OrderSynchronizer` 的设计哲学，抽象出平台库存上报端口：

```kotlin
interface InventoryReporter {
    val platform: SalesPlatform
    val enabled: Boolean
    fun report(command: InventoryReportCommand): InventoryReportReceipt
}
```

- **`MockInventoryReporter`**：受 `waves.sync.inventory-report.mock.enabled` 控制（Compose 默认开启，E2E 可独立控制）。支持 `SalesPlatform` 泛用或按配置覆写模拟平台：
  - 上报成功时生成确定性外部请求号 `MOCK-REP-{UUID}`，并将模拟平台侧当前收到的库存快照保存至内存/表结构（供测试断言与前端展示）；
  - **可编程故障注入**：支持按配置 `waves.sync.inventory-report.mock.fail-platform-skus` 模拟瞬时异常/平台拒绝，便于在 E2E 中直接验证 3 次重试 → DLT 归档 → 修复配置 → `/ops/events` 一键重放链路。
- **`AmazonInventoryReporter`**：占位适配器（`waves.sync.inventory-report.amazon.enabled=false`），明确记录「当前为占位未启用，接入真实 Amazon SP-API 时替换 `report()` 为 Listings/Feeds Inventory Update 调用」。

### 5.3 `SellableInventoryReportConsumer` 消费状态机（防重 + 防乱序 + DLT）

消费 `SellableInventoryReportRequested`（Kafka key 为 `"$shopCode:$platformSku"`，同一店铺商品路由到同分区保序）：

1. **请求级幂等去重**：以 `reportRequestId`（UUID）查询 `inventory_report_record`；若已存在终态记录（`SUCCESS` / `SKIPPED_STALE` / `SKIPPED_UNSUPPORTED`），直接 ACK 跳过。
2. **单调版本号防乱序与防过期 DLT 覆盖**：
   - 查询或初始化 `inventory_report_state(shop_code, platform_sku)`；
   - 若 `!event.payload.forceReport && event.payload.reportVersion <= state.lastAppliedVersion`：
     - 说明平台已应用过更新版本（或这是一条延迟/滞后的 DLT 重放消息），写入 `status = SKIPPED_STALE` 的台账流水并直接 ACK 跳过，**严禁用旧库存覆盖平台最新库存**！
3. **适配器路由与状态推进**：
   - 按 `salesPlatform` 匹配启用的 `InventoryReporter`（若同时存在通用 Mock 兜底适配器按优先级选择）；
   - **无启用适配器（如真实平台占位未接入）**：写入 `status = SKIPPED_UNSUPPORTED` 流水并正常 ACK，不制造无意义 DLT 死信；
   - **适配器调用成功**：写入 `status = SUCCESS` 流水（含 `externalRequestId`、回执摘要），在同一事务内推进 `inventory_report_state`（`lastAppliedVersion = max(lastAppliedVersion, reportVersion)`、`lastReportedQty`、`lastReportedAt`）；
   - **适配器抛出异常（网络超时/限流/业务拒收）**：记录告警日志与失败计数器，将异常上抛给 `EventingConsumerAutoConfiguration` 的 `DefaultErrorHandler`（默认 3 次退避重试后自动投递至 `SellableInventoryReportRequested-dlt` 并持久化到 `dead_letter_event`）。

### 5.4 人工对账与定时自愈闭环

- **单点/全量人工对账重推**：`waves-inventory` 提供 `POST /api/inventory/channel/reconcile`，入参支持 `{ skuCode?, shopCode?, forceReport: Boolean }`。当 `forceReport = true` 时，跳过 Diff 比较直接生成递增的 `reportVersion` 与 `forceReport = true` 的事件推入 Outbox。
- **后台定时对账任务**：在 `waves-inventory` 按配置间隔执行（默认 `30m`），扫描 `sellable_inventory_snapshot` 与即时计算不一致的 SKU 补齐重算；若此前因 DLT 忽略或长时间停服产生水位偏差，可通过界面点击「强制对账」一键校准。

---

## 6. 数据模型、领域事件、错误码与 API 契约汇总

### 6.1 数据库迁移与核心表结构（Flyway 唯一真相）

#### A. `db/migration/waves-base/V3__seed_default_shop.sql`

- 幂等预置系统默认店铺：`INSERT INTO shop (shop_code, shop_name, sales_platform, status) VALUES ('WAVESSHOP', 'WavesShop', 'INDEPENDENT', 1) ON CONFLICT (shop_code) DO NOTHING;`。

#### B. `db/migration/waves-goods/V2__goods_shop_code.sql`

- `goods` 新增 `shop_code VARCHAR(64)`，将存量行统一回填 `'WAVESSHOP'` 后执行 `ALTER COLUMN shop_code SET NOT NULL`；
- 移除旧 `uk_goods_platform_sku`，改建标准联合唯一索引 `uk_goods_shop_platform_sku (shop_code, platform_sku)`；
- 新增索引 `idx_goods_shop_code`、`idx_goods_shop_status`。

#### C. `db/migration/waves-order/V2__sales_order_shop_code.sql`

- `sales_order` 新增 `shop_code VARCHAR(64)`，将存量行统一回填 `'WAVESSHOP'` 后执行 `ALTER COLUMN shop_code SET NOT NULL`；
- 新增索引 `idx_sales_order_shop_code`。

#### D. `db/migration/waves-inventory/V6__channel_inventory_tables.sql`（5 张表）

1. **`shop_sku_inventory_rule`**（SKU 级渠道规则覆写）
   - `id BIGSERIAL PK`, `shop_code VARCHAR(64) NOT NULL`, `sku_code VARCHAR(64) NOT NULL`, `mode_override VARCHAR(32) NULL`, `exclusive_quota INT NULL`, `exclusive_priority INT NOT NULL DEFAULT 100`, `share_ratio_override NUMERIC(5,4) NULL`, `safety_stock_override INT NULL`, `report_enabled_override BOOLEAN NULL`, `version BIGINT NOT NULL DEFAULT 0`, `created_at`, `updated_at`
   - 唯一约束：`UNIQUE (shop_code, sku_code)`
2. **`logical_inventory`**（逻辑库存当前台账）
   - `id BIGSERIAL PK`, `shop_code VARCHAR(64) NOT NULL`, `sku_code VARCHAR(64) NOT NULL`, `scope_key VARCHAR(255) NOT NULL`, `logical_mode VARCHAR(32) NOT NULL`, `central_qty INT NOT NULL DEFAULT 0`, `allocated_qty INT NOT NULL DEFAULT 0`, `ratio_normalized BOOLEAN NOT NULL DEFAULT FALSE`, `calc_version BIGINT NOT NULL DEFAULT 0`, `created_at`, `updated_at`
   - 唯一约束：`UNIQUE (shop_code, sku_code)`；索引：`idx_logical_inv_sku (sku_code)`
3. **`logical_inventory_flow`**（逻辑库存 append-only 变动流水）
   - `id BIGSERIAL PK`, `shop_code VARCHAR(64) NOT NULL`, `sku_code VARCHAR(64) NOT NULL`, `scope_key VARCHAR(255) NOT NULL`, `logical_mode VARCHAR(32) NOT NULL`, `qty_before INT NOT NULL`, `qty_after INT NOT NULL`, `delta INT NOT NULL`, `central_qty INT NOT NULL`, `trigger_reason VARCHAR(64) NOT NULL`, `reference_code VARCHAR(128) NULL`, `created_at`, `updated_at`
   - 索引：`idx_logical_flow_shop_sku (shop_code, sku_code, created_at DESC)`
4. **`sellable_inventory_snapshot`**（平台可售数快照与派发版本号水位）
   - `id BIGSERIAL PK`, `shop_code VARCHAR(64) NOT NULL`, `platform_sku VARCHAR(255) NOT NULL`, `sku_code VARCHAR(64) NOT NULL`, `sales_platform VARCHAR(32) NOT NULL`, `sellable_source VARCHAR(32) NOT NULL`, `scope_key VARCHAR(255) NOT NULL`, `base_qty INT NOT NULL`, `safety_stock INT NOT NULL`, `sellable_qty INT NOT NULL`, `last_dispatched_qty INT NULL`, `report_version BIGINT NOT NULL DEFAULT 0`, `last_calculated_at TIMESTAMP NOT NULL`, `last_dispatched_at TIMESTAMP NULL`, `created_at`, `updated_at`
   - 唯一约束：`UNIQUE (shop_code, platform_sku)`；索引：`idx_sellable_snap_sku (sku_code)`
5. **`sellable_recalc_queue`**（SKU 维度防抖合并队列）
   - `sku_code VARCHAR(64) PRIMARY KEY`, `status VARCHAR(16) NOT NULL`（`PENDING` / `DONE`）, `reason VARCHAR(64) NOT NULL`, `reference_code VARCHAR(128) NULL`, `force_report BOOLEAN NOT NULL DEFAULT FALSE`, `earliest_at TIMESTAMP NOT NULL`, `due_at TIMESTAMP NOT NULL`, `version BIGINT NOT NULL DEFAULT 1`, `created_at TIMESTAMP NOT NULL`, `updated_at TIMESTAMP NOT NULL`
   - 索引：`idx_recalc_queue_pending (status, due_at)`

#### E. `db/migration/waves-order-sync/V1__init_schema.sql`（2 张表）

1. **`inventory_report_state`**（平台端单调状态表）
   - `id BIGSERIAL PK`, `shop_code VARCHAR(64) NOT NULL`, `platform_sku VARCHAR(255) NOT NULL`, `sales_platform VARCHAR(32) NOT NULL`, `sku_code VARCHAR(64) NOT NULL`, `last_applied_version BIGINT NOT NULL DEFAULT 0`, `last_reported_qty INT NULL`, `last_status VARCHAR(32) NOT NULL`, `last_external_request_id VARCHAR(128) NULL`, `last_error TEXT NULL`, `last_reported_at TIMESTAMP NULL`, `version BIGINT NOT NULL DEFAULT 0`, `created_at`, `updated_at`
   - 唯一约束：`UNIQUE (shop_code, platform_sku)`
2. **`inventory_report_record`**（可售库存上报请求与回执流水台账）
   - `id BIGSERIAL PK`, `report_request_id VARCHAR(64) NOT NULL`, `shop_code VARCHAR(64) NOT NULL`, `platform_sku VARCHAR(255) NOT NULL`, `sku_code VARCHAR(64) NOT NULL`, `sales_platform VARCHAR(32) NOT NULL`, `sellable_qty INT NOT NULL`, `report_version BIGINT NOT NULL`, `force_report BOOLEAN NOT NULL DEFAULT FALSE`, `status VARCHAR(32) NOT NULL`, `adapter_name VARCHAR(64) NOT NULL`, `external_request_id VARCHAR(128) NULL`, `response_message TEXT NULL`, `created_at`, `updated_at`
   - 唯一约束：`UNIQUE (report_request_id)`；索引：`idx_report_record_shop_sku (shop_code, platform_sku, created_at DESC)`、`idx_report_record_status (status)`

### 6.2 领域事件清单（3 类新增，统一放 `waves-common/.../event/`）

| 事件类名（= Topic 名） | Producer（Outbox） | Consumer | Kafka Key | Payload 核心字段 |
|---|---|---|---|---|
| `InventoryAvailableChanged` | `waves-inventory` | `waves-inventory` | `skuCode` | `warehouseCode`, `skuCode`, `txType`, `availableBefore`, `availableAfter`, `referenceCode`, `referenceType` |
| `GoodsListingChanged` | `waves-goods` | `waves-inventory` | `relatedSkuCode ?: platformSku` | `goodsId`, `shopCode`, `platformSku`, `salesPlatform`, `salesStatus`, `relatedSkuCode`, `previousRelatedSkuCode`, `changeType` |
| `SellableInventoryReportRequested` | `waves-inventory` | `waves-order-sync` | `` `$shopCode:$platformSku` `` | `reportRequestId`, `shopCode`, `platformSku`, `skuCode`, `salesPlatform`, `sellableQty`, `reportVersion`, `forceReport`, `sellableSource`, `baseQty`, `safetyStock`, `triggerReason` |

### 6.3 共享枚举、错误码与 RBAC 权限

- **共享枚举（`waves-common/.../enum/`）**：
  - `InventoryReportStatus`：`SUCCESS`、`FAILED`、`SKIPPED_STALE`、`SKIPPED_UNSUPPORTED`
  - `ChannelRecalcTriggerReason`：`INVENTORY_CHANGED`、`GOODS_CHANGED`、`SHOP_RULE_CHANGED`、`SKU_RULE_CHANGED`、`WAREHOUSE_CHANGED`、`MANUAL_RECONCILE`、`SCHEDULED_RECONCILE`
- **新增错误码（`BusinessException`）**：
  - 商品域 `1xxx`：`GOODS_SHOP_PLATFORM_MISMATCH = 1020`、`GOODS_PLATFORM_SKU_AMBIGUOUS = 1021`
  - 订单域 `2xxx`：`SALES_ORDER_SHOP_MISMATCH = 2013`（订单 `shopCode` 与刊登不匹配；`shopCode` 必填由 `@NotBlank` 参数校验直接拦截）
  - 库存域 `5xxx`：`SHOP_SKU_RULE_INVALID = 5041`、`SHOP_SKU_RULE_NOT_FOUND = 5042`、`CHANNEL_RECONCILE_IN_PROGRESS = 5043`
- **新增 RBAC 权限（`BasePermission` 自动扫描上报）**：
  - `InventoryPermission`：`CHANNEL_READ("inventory:channel:read", ...)`、`CHANNEL_RECONCILE("inventory:channel:reconcile", ...)`
  - `OrderSyncPermission`：`INVENTORY_REPORT_READ("order:sync:inventory_report:read", ...)`、`INVENTORY_REPORT_WRITE("order:sync:inventory_report:write", ...)`

### 6.4 REST API 端点汇总

| 服务 | 方法与路径 | 说明 |
|---|---|---|
| `waves-goods` | `PUT /api/goods/{id}/bind-shop` | 变更刊登归属店铺（校验目标店铺存在、平台一致与 `(shopCode, platformSku)` 唯一） |
| `waves-goods` | `GET /api/goods/by-shop/{shopCode}` | 查询店铺下刊登列表（支持 `?salesStatus=ON_SALE`） |
| `waves-goods` | `GET /api/goods/by-shop/{shopCode}/platform-sku/{platformSku}` | 精确查询 `(shopCode, platformSku)` 刊登 |
| `waves-goods` | `GET /api/goods` | 扩展可选 `?shopCode=&salesPlatform=&salesStatus=` 筛选 |
| `waves-order` | `GET /api/sales-order` | 扩展可选 `?shopCode=` 筛选 |
| `waves-inventory` | `GET /api/inventory/channel/central` | 中央库存分页/按 SKU/区域/仓库范围查询 |
| `waves-inventory` | `GET /api/inventory/channel/logical` | 逻辑库存现状查询（支持 `shopCode`、`skuCode`、`scopeKey`、`ratioNormalized` 标记） |
| `waves-inventory` | `GET /api/inventory/channel/logical/flows` | 逻辑库存变更流水查询（含 `triggerReason` 与变化前后值） |
| `waves-inventory` | `GET /api/inventory/channel/sellable` | 可售库存计算快照与跨池仓库重叠预警查询 |
| `waves-inventory` | `GET/PUT/DELETE /api/inventory/shop-sku-rules` | `(shopCode, skuCode)` SKU 级策略覆写查询、更新与清除 |
| `waves-inventory` | `POST /api/inventory/channel/reconcile` | 手动触发全量/指定 `skuCode`/指定 `shopCode` 重算与可售库存重推（支持 `forceReport`） |
| `waves-order-sync` | `GET /api/sync/inventory-reports/states` | 查询各店铺平台 SKU 最新上报状态与 `lastAppliedVersion` 水位 |
| `waves-order-sync` | `GET /api/sync/inventory-reports/records` | 分页查询可售库存上报回执流水（支持 `shopCode`、`platformSku`、`status`） |
| `waves-order-sync` | `GET /api/sync/inventory-reports/mock-platform-stock` | 查询 `MockInventoryReporter` 当前记录的模拟平台库存（供演示与 E2E 校验） |

---

## 7. 工程、基础设施、可观测性与前端规划

### 7.1 基础设施与配置清单

1. **数据库与容器配置**：
   - `db/init/01-create-databases.sql` 与 `02-create-users.sql` 新增 `waves_order_sync` 库与 `waves_order_sync_app` 账号；
   - `deploy/docker-compose.yml`：
     - `waves-goods`：补齐 `BASE_SERVICE_URL: http://waves-base:8084`、`WAVES_BASE_VALIDATION_ENABLED: "true"`、`SPRING_KAFKA_BOOTSTRAP_SERVERS: kafka:29092` 与 `depends_on: waves-base: service_healthy`；
     - `waves-inventory`：`depends_on` 补齐 `waves-base: service_healthy`；
     - `waves-order-sync`：切为 `SPRING_PROFILES_ACTIVE: db`，注入 `waves_order_sync` 数据源与 `WAVES_SYNC_INVENTORY_REPORT_MOCK_ENABLED: "true"`，增加 `depends_on: waves-postgres: service_healthy`；
   - `deploy/docker-compose.e2e.yml`：`waves-order-sync` 保持 `WAVES_SYNC_MOCK_ENABLED: "false"`（关闭后台随机拉单），显式保持 `WAVES_SYNC_INVENTORY_REPORT_MOCK_ENABLED: "true"` 支撑可售上报 E2E；修正文件头部注释遗漏 `waves-base` 的说明。
2. **网关与 Outbox/DLT 运维接线**：
   - `waves-gateway/src/main/resources/application.yml` 与 `application-docker.yml` 新增 2 条路由：`ops-goods-service`（`/api/ops/waves-goods/**` → `:8081`）与 `ops-order-sync-service`（`/api/ops/waves-order-sync/**` → `:8090`），路由总数由 **41** 条增至 **43** 条；
   - `waves-goods/src/main/resources/application-db.properties`：启用 `waves.eventing.outbox.enabled=true`；
   - `waves-inventory/src/main/resources/application-db.properties`：启用 `waves.eventing.outbox.enabled=true`，`waves.eventing.dlt.archive.topics` 扩展为 `ShipmentCompleted-dlt,InventoryAvailableChanged-dlt,GoodsListingChanged-dlt`；
   - `waves-frontend/src/lib/schemas/ops.ts`：`OUTBOX_OPS_SERVICES` 追加 `waves-goods` 与 `waves-inventory`（含新主题）；`DLT_OPS_SERVICES` 更新 `waves-inventory` 主题并追加 `waves-order-sync`。
3. **测试与校验清单**：
   - `waves-test` 的 `SmokeConfig.EXPECTED_DATABASES` 补齐 `waves_base` 与 `waves_order_sync`（9 → 11 库）；`DatabaseFlywaySmokeTest` 的 `outboxDbs` 扩展为 6 库（追加 `waves_goods`、`waves_inventory`）、`dltDbs` 扩展为 5 库（追加 `waves_order_sync`）。

### 7.2 可观测性指标与告警规则

- `waves-inventory` 注册 Micrometer 指标：
  - `waves_channel_recalc_total{reason,outcome}`
  - `waves_channel_recalc_duration`
  - `waves_channel_recalc_coalesced_total`
- `waves-order-sync` 注册 Micrometer 指标：
  - `waves_inventory_report_total{platform,status}`
  - `waves_inventory_report_duration{platform}`
  - `waves_inventory_report_stale_skipped_total`
- `deploy/observability/prometheus/rules/` 补充「渠道库存重算队列长期积压」与「平台库存上报 DLT 死信增量」告警规则，并同步更新 Grafana 看板。

### 7.3 前端 B2 页面与单测规划（`waves-frontend`）

1. **既有页面补齐店铺维度与规则精细化**：
   - **商品管理（`/goods` & `/goods/$id`）**：建品弹窗 **`shopCode` 为必填下拉框**（选中店铺自动锁定/联动 `salesPlatform`），列表补齐店铺筛选与展示，详情页提供「变更所属店铺」操作；
   - **销售订单（`/orders/sales-orders` & `$code`）**：列表/详情展示 `shopCode` 与筛选条，手工建单 **`shopCode` 为必填下拉框**，选中店铺后自动按店铺过滤可用在售商品；
   - **店铺库存规则（`/inventory/shop-rules`）**：增加「同池共享比例和 > 1 风险提醒」、「跨池物理仓重叠提示」，以及**SKU 级策略覆写（`shop_sku_inventory_rule`）**配置抽屉/子列表。
2. **新增「渠道库存与可售监控」（`/inventory/channel-stock`，库存二级菜单）**：
   - **Tab 1 · 中央库存**：按内部 SKU 与区域/仓库筛选汇总中央可用库存，支持展开分仓明细；
   - **Tab 2 · 逻辑库存与流水**：查看各 `(shopCode, skuCode)` 的分配模式、分池指纹 `scopeKey`、是否发生比例归一化及变更流水；
   - **Tab 3 · 平台可售与对账**：展示 `(shopCode, platformSku)` 当前计算可售数、已派发版本号与最后计算时间，提供按单条/按店铺/全量「强制对账重推」按钮。
3. **升级「平台同步」（`/orders/sync`）为双 Tab 双向控制台**：
   - **Tab 1 · 订单拉取同步**：保留既有平台拉单卡片、状态监控与手动触发记录；
   - **Tab 2 · 可售库存上报**：展示各店铺 SKU 上报最新水位（`inventory_report_state`）、流水台账（`inventory_report_record`）及 Mock 模拟平台库存实时对照视图。
4. **前端纯单元测试**：坚持 Node-only Vitest 轻量纯逻辑路线（无 DOM/Playwright），同步更新或新增 `goods`、`order`、`inventory`、`sync`、`ops` 的 `.strict()` Zod Schema 单元测试与 API 封装单测。

---

## 8. 分步实施拆单方案（5 步）与出口验收标准

### 8.1 分步拆单计划

| 步骤 | 建议 PR 范围 | 核心交付物 | 前置依赖 |
|---|---|---|---|
| **第 1 步（1/5）** | `waves-common` 契约 + `waves-base` 默认店铺 + 商品/订单/拉单强制非空 `shopCode` | `waves-base` `V3` 与 `in-memory` 预置默认店铺 `WAVESSHOP`（`WavesShop`）；`waves-common` 新增 3 类事件 / 枚举 / 错误码；`waves-goods` `V2` 非空迁移与标准联合唯一索引、建品必选店铺校验及 `GoodsListingChanged` Outbox；`clients/goods-client` 契约扩展；`waves-order` `V2` 非空迁移与精确解析；`waves-order-sync` 拉单透传非空 `shopCode`；既有单测 / `waves-test` 用例补传 `shopCode` 及商品/订单前端必填店铺改造 | 无 |
| **第 2 步（2/5）** | `waves-inventory` 中央库存、SKU 覆写与逻辑库存分配引擎 | `V6` 迁移（先落 `shop_sku_inventory_rule` / `logical_inventory` / `logical_inventory_flow` / 快照与队列，或分步合入）；`CentralInventoryService`、`ShopSkuInventoryRuleService`、`LogicalInventoryAllocator`（双实现仓储 + 完备边界单测） | 第 1 步 |
| **第 3 步（3/5）** | `waves-inventory` 事件驱动防抖重算与可售库存派发闭环 | `InventoryService` 8 条 `availableQty` 变动路径发布 `InventoryAvailableChanged`（Outbox）；消费 `InventoryAvailableChanged` 与 `GoodsListingChanged` 入 `sellable_recalc_queue`；`ChannelInventoryRecalcWorker` 单 SKU 防抖重算、增量 Diff、单调 `reportVersion` 与 `SellableInventoryReportRequested` Outbox；对账接口与定时自愈 | 第 2 步 |
| **第 4 步（4/5）** | `waves-order-sync` 升级双 Profile 持久化与双向可售上报闭环 | `waves_order_sync` 库与 `V1` Flyway；`InventoryReporter` 端口、`MockInventoryReporter`（含故障注入与模拟平台库）与 `AmazonInventoryReporter` 占位；`SellableInventoryReportConsumer` 幂等/单调版本号防乱序/DLT 归档；上报台账接口；网关新增 2 条 ops 路由与 Compose/Dockerfile 接入 | 第 1 步、第 3 步 |
| **第 5 步（5/5）** | 前端渠道库存三视图监控、同步上报台账与全链路 E2E 验收 | 前端 `/inventory/channel-stock`、`/inventory/shop-rules` SKU 覆写与跨池提示、`/orders/sync` 上报台账 Tab、`/ops/events` 清单同步与 Vitest 单测；`waves-test` 11 库 `db-smoke` 与 `ChannelInventoryE2ETest` | 第 3 步、第 4 步 |

### 8.2 出口验收标准

- [ ] **数学不超卖不变量**：同 `scopeKey` 分池内无论独占配额与共享池比例如何配置（含 $S < 1$、$S = 1$ 含余数、$S > 1$ 超限归一化、低库存争夺），分配总和恒满足 `0 <= sum <= CentralQty(scopeKey, sku)`，高并发压测与乱序事件下不产生负库存或超分。
- [ ] **商品与订单多店铺隔离**：所有新建商品刊登与销售订单强制绑定非空 `shopCode`（历史存量统一回填默认店铺 `WAVESSHOP`），同平台不同店铺允许存在相同 `platformSku` 并绑定不同或相同内部 SKU，拉单与手工下单均按 `(shopCode, platformSku)` 精确解析落单。
- [ ] **防抖合并与并发防漏更新**：1 秒内对同一 SKU 的多次物理变动在 `sellable_recalc_queue` 合并为单次或极少次重算并过滤无变化上报；重算窗口内到达的新变动不被 `DONE` 吞掉，最终结果严格收敛。
- [ ] **单调版本号与 DLT 故障恢复**：`waves-order-sync` 拒绝旧 `reportVersion` 覆盖已应用高版本（记 `SKIPPED_STALE`）；注入上报故障经 3 次重试自动进入 `SellableInventoryReportRequested-dlt` 并在 `/ops/events` 重放成功后写入 `SUCCESS` 台账与 Mock 平台库存。
- [ ] **全仓质量门禁全绿**：全后端受影响模块单元测试与 JaCoCo 覆盖率门禁全部达标；前端 `pnpm typecheck && pnpm lint && pnpm test && pnpm build` 全绿；`waves-test` 的 11 库 `db-smoke` 与 `ChannelInventoryE2ETest` 在 Compose `db` 栈验证通过。
