# 阶段 3 · 第 6 站：SPU 维度多渠道商品刊登方案（Medusa v2 首发）

> **状态**：设计定稿（待实施）
>
> **前置基线**：基于阶段 3 · 第 5 站「外部渠道集成中枢与 Medusa v2 全闭环」（PR #134 ~ #138，`feat/phase3-step5-step5-frontend-console-and-docs` @ `f232dbd`）
>
> **核心目标**：在不修改 `3mol/medusa-dtc-starter` 源码、且对 Waves 存量表 `spu` / `sku` / `goods` **零改动（零侵入）** 的前提下，打通「**PIM（SPU/SKU）→ SPU 维度反向刊登 → 自动库存热路径直推 → 拉单 → 履约回写跟踪号 → 取消回写**」全链路闭环；前端提供**符合 UX、可实时交互预览、集成参数阻断校验与失败原因/步骤日志清晰可查**的 SPU 刊登工作台。

---

## 1. 背景、定位与已确认架构决策

阶段 3 第 5 站已完成渠道中枢的 5 大核心能力（拉商品、拉订单、推跟踪号、推可售库存、推取消单）及 PG `JSONB` 留存重放、异常订单自动解锁闭环。当前商品流向仍为「外部创建 → Waves 拉取入库」。补齐**反向商品刊登（ERP → 外部渠道）**后，运营即可直接从 Waves 商品中心将内部 SPU 一键发布至独立站与后续多平台。

### 已确认的核心决策

| # | 决策项 | 结论 |
|---|---|---|
| 1 | **首发平台与边界** | 首发对接 **Medusa v2.25.5** Admin REST API，**零修改 Medusa 源码**；通过新增第 6 个 SPI 接口为后续 Shopify / Amazon Listings API 保持统一抽象。 |
| 2 | **刊登聚合粒度** | 以 **SPU × 店铺**（`spu_channel_listing`）作为刊登聚合单元，一次提交多变体（SKU）；发布成功后自动映射到既有 SKU 级 `goods(shop_code, platform_sku)`，100% 兼容订单匹配、库存重算与 `local_goods_listing` 镜像。 |
| 3 | **存量核心表零侵入** | **`spu` / `sku` / `goods` 三张存量表零改动**。所有刊登草稿、渠道特有字段、多变体规格组合、多币种售价及 `external_variant_id` 统一收口到新增表 `spu_channel_listing.variants_json (JSONB)` 与 `spu_publish_log`；仅在远端发布成功回调后复用既有 `GoodsService` 写入 `goods` 既有字段。 |
| 4 | **异步解耦原则** | 延续第 5 站红线：**`waves-order-sync` 与 `waves-goods` 之间保持零 Feign**，刊登指令与结果回传 100% 走 Kafka Transactional Outbox；前端经网关 `:8080` 分别调用 `/api/goods/**` 与 `/api/sync/publish-metadata`。 |
| 5 | **图片上传策略（MVP）** | 采用 **图片 URL 直填 + 前端实时预览与合法性校验**（复用 `Spu.images`，支持拖拽排序与指定 `thumbnail`）；MVP 阶段暂不接入 Medusa `POST /admin/uploads` 本地文件代理上传。 |
| 6 | **多币种定价规则** | 默认按 **`EUR / USD` 两个 Region** 展示定价列，同时支持从目标 Medusa 店铺动态探测实际开通的 Region 币种；**至少填写 1 个已开通币种且 `>= 0` 即可通过校验**，并提供一键按 SKU 原价/汇率批量填价。 |
| 7 | **前置校验与失败诊断** | 提供前后端同构的 **18 条集成参数预校验引擎**（阻断发布并明确告知缺失项与「定位修复 →」）；失败原因采用**中文摘要字段 + 结构化步骤时间线日志 + 脱敏原始报错展开**三层展示。 |

---

## 2. Medusa v2.25.5 外部服务模型参数调研

### 2.1 前置依赖元数据 API（决定商品能否「可见、有价、可结账」）

Medusa v2 采用模块化架构（Product / Pricing / Sales Channel / Fulfillment / Inventory / Region 解耦）。仅传商品基础标题虽能写入数据库，但缺少渠道、运费方案或区域币种售价会导致**前台完全不显示、无价格展示或结账失败**。刊登前由 `waves-order-sync` 暴露只读元数据探测接口（带 60s 短缓存）拉取以下 5 类数据：

| 元数据 | Medusa v2 Admin API | 关键返回字段 | 刊登作用与缺失后果 |
|---|---|---|---|
| **销售渠道** | `GET /admin/sales-channels` | `id`, `name`, `is_disabled` | 绑定 `sales_channels[]`；**缺失或选到停用渠道 → Storefront 前台完全不可见** |
| **运费方案** | `GET /admin/shipping-profiles` | `id`, `name`, `type` (`default`/`custom`) | 绑定 `shipping_profile_id`；**缺失 → 购物车结账阶段无法匹配物流导致下单失败** |
| **区域与币种** | `GET /admin/regions` | `id`, `name`, `currency_code`, `countries[]` | 决定 Storefront 展示哪些币种（默认 `eur`, `usd`）；**变体未覆盖任意已开通币种 → 前台无售价、不可加购** |
| **库存地点** | `GET /admin/stock-locations` | `id`, `name` | 用于刊登成功后立即初始化 `external_product_sku_index.location_id`（衔接库存上报热路径） |
| **商品类目** | `GET /admin/product-categories` | `id`, `name`, `handle`, `is_active`, `parent_category_id` | 可选映射 `categories[]`，便于 Storefront 分类检索 |

### 2.2 创建商品 API：`POST /admin/products` 参数矩阵

> [!IMPORTANT]
> **Medusa v2 价格单位防坑**：与 Medusa v1（以最小货币单位/分存储，例如 `2500` 代表 `$25.00`）不同，**Medusa v2 的 `prices[].amount` 使用主货币单位（Major Units）**，即 `29.5` 直接代表 `USD 29.50`（已在第 5 站 Step 2 `MedusaProductPuller` 中实测验证）。

#### A. 商品主层级（Waves `SpuChannelListing` → Medusa `Product`）

| 参数名 | 类型 | 级别 | 约束与格式说明 | Waves 来源 / 映射策略 |
|---|---|---|---|---|
| `title` | `string` | **协议必填** | 非空，建议 ≤ 200 字符 | 默认预填 `Spu.name`，允许渠道级覆写 |
| `handle` | `string` | **运营必配** | URL Slug（`^[a-z0-9]+(?:-[a-z0-9]+)*$`），**店铺内全局唯一** | 默认生成 `waves-<shop>-<spu>`，支持手动编辑；兼作幂等查重键 |
| `subtitle` | `string` | 可选 | 副标题，Storefront 详情页标题下方展示 | 可选填（默认可带出 `Spu.brand`） |
| `description` | `string` | 推荐必填 | 商品详细描述（支持多行纯文本） | 默认预填 `Spu.description`，允许渠道覆写 |
| `status` | `enum` | **运营必配** | `draft` / `proposed` / `published` / `rejected` | 默认 `published`（也支持先推为远端 `draft`） |
| `thumbnail` | `string` | 推荐必填 | 单张主图 URL（`http(s)://...`） | 默认取图集首张图，支持点击切换主图 |
| `images` | `Array<{url}>` | 推荐必填 | 图集数组 `[{"url": "https://..."}]` | 解析自 `Spu.images`（支持增删与排序） |
| `shipping_profile_id` | `string` | **运营必配** | 必须为 `GET /admin/shipping-profiles` 返回的有效 ID | 下拉必选，默认预选 `type=default` |
| `sales_channels` | `Array<{id}>` | **运营必配** | 至少 1 个未停用的渠道：`[{"id": "sc_..."}]` | 多选必选，默认预选 `Default Sales Channel` |
| `categories` | `Array<{id}>` | 可选 | `[{"id": "pcat_..."}]` | 可选多选（来自远端类目列表） |
| `discountable` | `boolean` | 可选 | 默认 `true` | 高级选项，默认 `true` |
| `weight` / `length` / `width` / `height` | `number` | 可选 | 物理尺寸与重量（非负数值） | 高级选项可选填 |
| `origin_country` / `hs_code` / `material` | `string` | 可选 | 报关与材质信息（`origin_country` 为 ISO-2 如 `CN`） | 高级选项可选填 |
| `metadata` | `object` | **系统必填** | 写入 `{"waves_spu_code", "waves_shop_code", "waves_listing_id"}` | 系统自动注入，用于幂等反查与双向追踪 |
| `options` | `Array<{title, values}>` | **多变体必填** | 每个规格维度 `title` 唯一、`values[]` 去重非空；单 SKU 自动兜底 `[{"title":"Default","values":["Default"]}]` | 自动从勾选 SKU 的 `Sku.attributes` 推导，允许微调 |
| `variants` | `Array<Variant>` | **运营必配** | 至少 1 个可售变体 | 对应 `spu_channel_listing.variants_json` 中勾选的 SKU |

#### B. 变体层级（`variants_json[]` → Medusa `variants[]`）

| 参数名 | 类型 | 级别 | 约束与格式说明 | Waves 来源 / 映射策略 |
|---|---|---|---|---|
| `title` | `string` | **协议必填** | 变体展示名（如 `"Black / L"`） | 默认按规格值拼接或取 `Sku.name`，可编辑 |
| `sku` | `string` | **运营必配** | **Medusa 店铺内全局唯一** | 默认取 `Sku.skuCode`，允许自定义 `platformSku` |
| `options` | `Record<string, string>` | **协议必填** | 键须严格覆盖根级 `options[].title`，值须属于对应 `values[]`；**同商品内任意两变体组合不可重复** | 由 SKU 属性映射生成，预校验引擎强制检查完整性与唯一性 |
| `prices` | `Array<{amount, currency_code}>` | **运营必配** | `currency_code` 小写 ISO-3（如 `"eur"`, `"usd"`）；`amount` 为主货币单位数值 `>= 0`；**至少覆盖 1 个已开通 Region 币种** | 默认带出 `Sku.price`，矩阵默认展示 `EUR / USD` 两列，支持一键批量填价 |
| `manage_inventory` | `boolean` | **系统必填** | 为 `true` 时 Medusa 自动创建关联的 `inventory_item`，后续才能接收可售库存上报 | 固定 `true` |
| `allow_backorder` | `boolean` | 可选 | 默认 `false`（防止超卖） | 高级选项，默认 `false` |
| `barcode` / `ean` / `upc` | `string` | 可选 | 条码信息 | 高级选项可选填 |
| `metadata` | `object` | **系统必填** | `{"waves_sku_code", "waves_spu_code"}` | 系统自动注入 |

### 2.3 更新与下架 API 差异（防坑要点）

| 操作 | Medusa v2 Admin API | 关键语义与防坑说明 |
|---|---|---|
| **更新主信息** | `POST /admin/products/{id}` | 更新 `title`、`subtitle`、`handle`、`description`、`status`、`thumbnail`、`images`、`sales_channels`、`categories`、`shipping_profile_id`、`metadata`。<br/>**严禁在更新主信息时裸传不带 `id` 的全量 `variants` 数组**：Medusa v2 收到 `variants` 时会按全量替换语义删除未列出的旧 Variant，导致历史订单与 `inventory_item_id` 关联丢失。 |
| **增量同步规格维度** | `POST /admin/products/{id}/options` / `POST /admin/products/{id}/options/{optionId}` | 先比对远端已有 `options`，仅新增缺失维度或补充新 `values`，避免破坏已有变体绑定。 |
| **增量同步变体** | `POST /admin/products/{id}/variants/batch`（`create` / `update`） | **已记录 `externalVariantId` 的变体走 `update`（保留原 `variant_id` 与 `inventory_item_id`），新增 SKU 走 `create`**；取消勾选的旧 SKU 不硬删，仅通过库存清零保护历史订单引用。 |
| **下架商品** | `POST /admin/products/{id}`（`{"status": "draft"}`） | 仅切换状态为 `draft`，不物理删除商品。 |
| **回查库存元数据** | `GET /admin/products/{id}?fields=id,title,status,updated_at,*variants,*variants.prices,*variants.inventory_items,*variants.inventory_items.inventory,*variants.inventory_items.inventory.location_levels` | 创建/更新完成后立即回查一次完整快照，同事务落盘 `external_product_document`（JSONB + hash，防拉取器重复处理）和 `external_product_sku_index`（`inventory_item_id`、`location_id`）。 |

---

## 3. 总体架构与端到端全闭环

### 3.1 服务职责与解耦架构图

```mermaid
flowchart TB
    subgraph FE["waves-frontend (React 19)"]
        UI["SPU 刊登工作台\n(左编辑 + 右实时预览 / 校验 / 失败日志)"]
    end

    subgraph GOODS["waves-goods (刊登源头 + PIM)"]
        GAPI["SpuPublishController\n(草稿 / 预校验 / 发布 / 下架 / 日志)"]
        GSVC["SpuPublishService\n+ SpuPublishPrecheckService"]
        GCON["GoodsPublishCompletedConsumer"]
        GEXIST["GoodsService (既有 · 表零改动)"]
        GDB[("waves_goods DB\nspu_channel_listing\nspu_publish_log\n(存量 spu/sku/goods 零改动)")]
    end

    subgraph SYNC["waves-order-sync (渠道中枢 · 零 Feign)"]
        META["PublishMetadataController\n(渠道元数据探测 · 60s 缓存)"]
        PUBSVC["ProductPublishService\n(回写台账 + 索引初始化)"]
        SPI["PlatformProductPusher (SPI #6)"]
        MED["MedusaProductPusher\n+ MedusaErrorTranslator"]
        SDB[("waves_order_sync DB\nproduct_publish_record\nexternal_product_document\nexternal_product_sku_index")]
    end

    subgraph INV["waves-inventory"]
        INVC["GoodsListingChangedConsumer\n(自动重算可售库存)"]
    end

    EXT["Medusa v2.25.5 Admin API"]

    UI -->|"REST /api/goods/spu-listings/**"| GAPI
    UI -->|"REST /api/sync/publish-metadata"| META
    GAPI --> GSVC
    GSVC --> GDB
    GSVC -->|"Kafka Outbox: GoodsPublishRequested"| PUBSVC
    PUBSVC --> SPI
    SPI --> MED
    META --> MED
    MED <-->|"Admin REST"| EXT
    PUBSVC --> SDB
    PUBSVC -->|"Kafka Outbox: GoodsPublishCompleted"| GCON
    GCON --> GSVC
    GSVC -->|"成功回调后幂等 Upsert"| GEXIST
    GEXIST -->|"GoodsListingChanged"| INVC
    INVC -.->|"SellableInventoryReportRequested\n(热路径零 GET 直推库存)"| SYNC
```

### 3.2 端到端时序图（预校验 → 刊登 → 自动库存上报 → 失败诊断）

```mermaid
sequenceDiagram
    actor Op as 运营人员
    participant UI as SPU 刊登工作台
    participant Goods as waves-goods
    participant Sync as waves-order-sync
    participant Medusa as Medusa v2 Admin
    participant Inv as waves-inventory

    Op->>UI: 从 SPU 详情页进入「刊登到渠道」，选择店铺 MEDUSA
    par 并行加载本地主数据与远端元数据
        UI->>Goods: GET /api/goods/spu-listings/prepare?spuCode=X&shopCode=MEDUSA
        UI->>Sync: GET /api/sync/publish-metadata?shopCode=MEDUSA
        Sync->>Medusa: GET sales-channels / shipping-profiles / regions / categories
        Medusa-->>Sync: 元数据响应（缓存 60s）
        Sync-->>UI: 销售渠道、运费方案、Region 币种(EUR/USD)、连通性
    end

    Op->>UI: 编辑标题/图集/规格/多币种定价（右栏实时交互式预览）
    UI->>Goods: POST /api/goods/spu-listings/{id}/precheck
    Goods-->>UI: PublishPrecheckResponse（明确列出阻断项/警告项与定位锚点）

    alt 存在 ERROR 级阻断项
        UI-->>Op: 禁用发布按钮，高亮缺失项并支持「定位修复」
    else 校验通过
        Op->>UI: 点击「发布到 Medusa」
        UI->>Goods: POST /api/goods/spu-listings/{id}/publish
        Goods->>Goods: 写 spu_channel_listing=PUBLISHING + spu_publish_log
        Goods-->>Sync: Outbox 发布 GoodsPublishRequested
        Goods-->>UI: 返回 200（publishRequestId, PUBLISHING）

        Sync->>Medusa: 按 externalProductId 或 handle 幂等 Create / Batch Update
        alt 发布成功
            Sync->>Medusa: GET /admin/products/{id}?fields=...*inventory_items...
            Sync->>Sync: 同事务写 product_publish_record + external_product_document + external_product_sku_index
            Sync-->>Goods: Outbox 发布 GoodsPublishCompleted(SUCCESS)
            Goods->>Goods: 回填 externalProductId / variants_json.externalVariantId，置 PUBLISHED
            Goods->>Goods: 复用 GoodsService 幂等 Upsert goods（ON_SALE + salesId）
            Goods-->>Inv: Outbox 发布 GoodsListingChanged
            Inv-->>Sync: SellableInventoryReportRequested（命中索引零 GET 直推库存）
        else 4xx 永久失败 / 5xx 重试耗尽
            Sync->>Sync: 翻译中文根因 + 保存 step_logs_json + product_publish_record(FAILED)
            Sync-->>Goods: Outbox 发布 GoodsPublishCompleted(FAILED, errorCode, errorSummary, stepLogs)
            Goods->>Goods: 置 PUBLISH_FAILED + 更新 last_error_message 与 spu_publish_log
        end
        UI-->>Op: 展示成功链接 或 失败原因摘要 + 步骤日志时间线
    end
```

---

## 4. 零侵入数据模型与 Flyway Schema 设计

### 4.1 为什么 `goods` 表做到零改动？

`goods` 表的核心职责是 **「SKU 级销售关系与上架状态」**（`(shop_code, platform_sku)` → `related_sku_code` + `sales_status` + `sales_id`）。下游 `waves-order` 订单匹配、`waves-inventory` 可售库存重算、`local_goods_listing` 只读镜像**均不依赖** `external_variant_id`、`variant_options_json` 或多币种 `prices_json`。

将 SPU 级渠道信息与所有变体刊登配置全部收口到新增表 `spu_channel_listing.variants_json (JSONB)` 后：
- **草稿/编辑/发布失败期间**：只读写 `spu_channel_listing` 与 `spu_publish_log`，**不污染 `goods` 表**；
- **发布成功回调后**：仅复用既有 `GoodsService` 写入已有字段（`sales_id = external_product_id`、`related_sku_code`、`name`、`sales_status = ON_SALE`），对存量 `spu` / `sku` / `goods` 表、现有 DTO、前端页面与存量单测 **零侵入、零破坏**。

### 4.2 ER 关系图

```mermaid
erDiagram
    spu ||--o{ sku : "has"
    spu ||--o{ spu_channel_listing : "published_as"
    spu_channel_listing ||--o{ spu_publish_log : "has_attempts"
    sku ||--o{ goods : "related_sku_code"

    spu_channel_listing {
        bigint id PK
        varchar spu_code UK
        varchar shop_code UK
        varchar publish_status
        varchar external_product_id
        jsonb channel_config_json
        jsonb variants_json
    }

    spu_publish_log {
        bigint id PK
        bigint listing_id FK
        varchar publish_request_id UK
        varchar status
        varchar error_code
        jsonb step_logs_json
    }

    goods {
        bigint id PK
        varchar shop_code UK
        varchar platform_sku UK
        varchar related_sku_code
        varchar sales_id
        varchar sales_status
    }
```

### 4.3 `waves-goods` Flyway 迁移（`db/migration/waves-goods/V*.sql`）

```sql
-- 1. SPU × 店铺级渠道刊登单（存量 spu / sku / goods 表零改动）
CREATE TABLE IF NOT EXISTS spu_channel_listing (
    id                      BIGSERIAL PRIMARY KEY,
    spu_code                VARCHAR(128)  NOT NULL,
    shop_code               VARCHAR(64)   NOT NULL,
    sales_platform          VARCHAR(32)   NOT NULL,
    publish_status          VARCHAR(32)   NOT NULL DEFAULT 'DRAFT',
    target_status           VARCHAR(32)   NOT NULL DEFAULT 'published',
    title                   VARCHAR(255)  NOT NULL,
    subtitle                VARCHAR(255),
    handle                  VARCHAR(255)  NOT NULL,
    description             TEXT          NOT NULL DEFAULT '',
    thumbnail_url           TEXT,
    images_json             JSONB         NOT NULL DEFAULT '[]'::jsonb,
    options_json            JSONB         NOT NULL DEFAULT '[]'::jsonb,
    channel_config_json     JSONB         NOT NULL DEFAULT '{}'::jsonb,
    variants_json           JSONB         NOT NULL DEFAULT '[]'::jsonb,
    external_product_id     VARCHAR(128),
    last_publish_request_id VARCHAR(128),
    last_error_code         VARCHAR(64),
    last_error_message      TEXT,
    last_published_at       TIMESTAMP,
    created_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_spu_channel_listing_spu_shop UNIQUE (spu_code, shop_code)
);

CREATE INDEX IF NOT EXISTS idx_spu_channel_listing_status
    ON spu_channel_listing (shop_code, publish_status, updated_at DESC);

-- 2. SPU 刊登尝试与结构化步骤日志表
CREATE TABLE IF NOT EXISTS spu_publish_log (
    id                    BIGSERIAL PRIMARY KEY,
    listing_id            BIGINT        NOT NULL REFERENCES spu_channel_listing (id) ON DELETE CASCADE,
    publish_request_id    VARCHAR(128)  NOT NULL,
    action                VARCHAR(32)   NOT NULL,
    status                VARCHAR(32)   NOT NULL,
    error_code            VARCHAR(64),
    error_summary         TEXT,
    step_logs_json        JSONB         NOT NULL DEFAULT '[]'::jsonb,
    request_snapshot_json JSONB         NOT NULL DEFAULT '{}'::jsonb,
    operator_name         VARCHAR(128),
    started_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    finished_at           TIMESTAMP,
    created_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_spu_publish_log_request_id UNIQUE (publish_request_id)
);

CREATE INDEX IF NOT EXISTS idx_spu_publish_log_listing
    ON spu_publish_log (listing_id, started_at DESC);
```

`variants_json` 单元素结构示例（收口全部变体刊登属性，不污染 `goods` 表）：

```json
[
  {
    "skuCode": "TEE-BLK-M",
    "platformSku": "TEE-BLK-M",
    "variantTitle": "Black / M",
    "selected": true,
    "options": { "Color": "Black", "Size": "M" },
    "prices": [
      { "currencyCode": "usd", "amount": 29.50 },
      { "currencyCode": "eur", "amount": 27.00 }
    ],
    "allowBackorder": false,
    "barcode": "",
    "externalVariantId": "variant_01J..."
  }
]
```

### 4.4 `waves-order-sync` Flyway 迁移（`db/migration/waves-order-sync/V6__product_publish_records.sql`）

```sql
CREATE TABLE IF NOT EXISTS product_publish_record (
    id                    BIGSERIAL PRIMARY KEY,
    publish_request_id    VARCHAR(128)  NOT NULL,
    listing_id            BIGINT        NOT NULL,
    spu_code              VARCHAR(128)  NOT NULL,
    shop_code             VARCHAR(64)   NOT NULL,
    sales_platform        VARCHAR(32)   NOT NULL,
    action                VARCHAR(32)   NOT NULL,
    status                VARCHAR(32)   NOT NULL,
    adapter_name          VARCHAR(64)   NOT NULL,
    external_product_id   VARCHAR(128),
    error_code            VARCHAR(64),
    last_error            TEXT,
    step_logs_json        JSONB         NOT NULL DEFAULT '[]'::jsonb,
    request_snapshot_json JSONB         NOT NULL DEFAULT '{}'::jsonb,
    retry_count           INT           NOT NULL DEFAULT 0,
    last_attempted_at     TIMESTAMP,
    created_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_product_publish_req_id UNIQUE (publish_request_id)
);

CREATE INDEX IF NOT EXISTS idx_product_publish_status
    ON product_publish_record (status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_product_publish_spu_shop
    ON product_publish_record (shop_code, spu_code);
```

---

## 5. 契约与 SPI 扩展设计

### 5.1 `waves-common` 新增枚举与 Kafka 事件

1. **`SpuPublishStatus`**：`DRAFT`、`PUBLISHING`、`PUBLISHED`、`PUBLISH_FAILED`、`UNPUBLISHED`。
2. **`PublishAction`**：`CREATE_OR_UPDATE`、`UNPUBLISH`。
3. **`PublishStepLog`**：`step`、`label`、`status`（`SUCCESS` / `FAILED` / `SKIPPED`）、`durationMs`、`httpStatus?`、`detail`、`rawError?`。
4. **`GoodsPublishRequested`**（Topic = `GoodsPublishRequested`，Key = `$shopCode:$spuCode`）：
   - 由 `waves-goods` 经 Transactional Outbox 发布，`waves-order-sync` 消费。
   - Payload 包含：`publishRequestId`、`listingId`、`spuCode`、`shopCode`、`salesPlatform`、`action`、`targetStatus`、`existingExternalProductId?`、`title`、`subtitle?`、`handle`、`description`、`thumbnailUrl?`、`imageUrls`、`options`、`channelConfig`（`salesChannelIds`、`shippingProfileId`、`categoryIds`、`discountable`、尺寸/重量/报关）、`variants`（`skuCode`、`platformSku`、`variantTitle`、`options`、`prices`、`allowBackorder`、`barcode?`、`existingExternalVariantId?`）。
5. **`GoodsPublishCompleted`**（Topic = `GoodsPublishCompleted`，Key = `$shopCode:$spuCode`）：
   - 由 `waves-order-sync` 经 Transactional Outbox 发布，`waves-goods` 消费。
   - Payload 包含：`publishRequestId`、`listingId`、`spuCode`、`shopCode`、`action`、`success`、`externalProductId?`、`variantResults`（`skuCode`、`platformSku`、`externalVariantId`、`title`、`status`）、`errorCode?`、`errorSummary?`、`retryable`、`stepLogs`、`finishedAt`。

### 5.2 `waves-order-sync/sync-spi` 新增第 6 个能力接口：`PlatformProductPusher`

- `PlatformCapability` 新增 `PUSH_PRODUCTS`。
- 新增接口 `PlatformProductPusher : PlatformAdapterPort`：
  - `fetchPublishMetadata(shopCode: String): ChannelPublishMetadata`（返回连通性、销售渠道、运费方案、Region 币种列表、库存地点、类目列表）
  - `pushProduct(command: PushProductCommand): ProductPushReceipt`（幂等创建/增量更新，返回 `externalProductId`、变体 ID 映射、`rawProductJson`、`inventoryMetaBySku`、`stepLogs`）
  - `unpublishProduct(command: UnpublishProductCommand): ProductPushReceipt`
- 仍强制实现 `supports(platform: SalesPlatform, shopCode: String)` 双维度路由隔离。

### 5.3 REST API 清单（全部复用网关既有 `/api/goods/**` 与 `/api/sync/**`）

| 服务 | 方法与路径 | 说明 |
|---|---|---|
| `waves-goods` | `GET /api/goods/spu-listings` | 按 `shopCode`、`spuCode`、`publishStatus` 分页查询刊登单列表 |
| `waves-goods` | `GET /api/goods/spu-listings/prepare?spuCode=&shopCode=` | 读取已有草稿/刊登单；不存在则按 `Spu`/`Sku` 自动生成预填草稿 |
| `waves-goods` | `PUT /api/goods/spu-listings/{id}` | 保存刊登草稿（允许存在未补全参数） |
| `waves-goods` | `POST /api/goods/spu-listings/{id}/precheck` | 执行 18 条集成参数预校验（可附带前端拉取的远端元数据快照） |
| `waves-goods` | `POST /api/goods/spu-listings/{id}/publish` | 校验通过后置 `PUBLISHING` 并发出 `GoodsPublishRequested` |
| `waves-goods` | `POST /api/goods/spu-listings/{id}/unpublish` | 发起下架（`UNPUBLISH` → 远端 `status=draft`） |
| `waves-goods` | `GET /api/goods/spu-listings/{id}/logs` | 查询该刊登单的发布尝试历史与结构化步骤日志 |
| `waves-order-sync` | `GET /api/sync/publish-metadata?shopCode=&refresh=false` | 实时探测目标店铺渠道元数据（默认 60s 缓存） |
| `waves-order-sync` | `GET /api/sync/product-publishes` | 分页查询 `product_publish_record` 刊登回写台账 |
| `waves-order-sync` | `POST /api/sync/product-publishes/{publishRequestId}/retry` | 手动重试失败的刊登记录 |

---

## 6. 集成参数预校验引擎（18 条规则）

采用 **前端实时提示 + 后端权威预检（`POST /api/goods/spu-listings/{id}/precheck`）**，返回结构化 `PublishPrecheckResponse`：

```json
{
  "publishable": false,
  "blockingCount": 2,
  "warningCount": 1,
  "channelReachable": true,
  "issues": [
    {
      "code": "SHIPPING_PROFILE_REQUIRED",
      "severity": "ERROR",
      "scope": "CHANNEL_CONFIG",
      "fieldPath": "channelConfig.shippingProfileId",
      "targetCode": "MEDUSA",
      "title": "未配置 Medusa 运费方案（Shipping Profile）",
      "message": "Medusa 商品必须绑定有效的 shipping_profile_id，否则买家在结账阶段无法匹配物流方式。",
      "fixHint": "请在「基础信息与渠道配置 → 运费方案」下拉框中选择 Default Shipping Profile。",
      "jumpAnchor": "field-shipping-profile"
    },
    {
      "code": "PRICE_CURRENCY_NOT_IN_REGIONS",
      "severity": "ERROR",
      "scope": "VARIANT",
      "fieldPath": "variants[3].prices",
      "targetCode": "TEE-WHT-L",
      "title": "变体 TEE-WHT-L 缺少店铺 Region 对应币种价格",
      "message": "当前 Medusa 店铺开通 [EUR, USD] 区域，该变体未填写任意已开通币种的售价，前台将无法展示价格与加购。",
      "fixHint": "请在变体矩阵为 TEE-WHT-L 填写 USD 或 EUR 售价（或点击「一键按 SKU 原价填 USD」）。",
      "jumpAnchor": "variant-row-TEE-WHT-L"
    }
  ]
}
```

### 完整 18 条校验规则矩阵

| 分类 | 规则码 | 级别 | 触发条件与用户说明 |
|---|---|---|---|
| **渠道连通性** | `CHANNEL_ADAPTER_DISABLED` | `ERROR` | 目标店铺未启用 `PlatformProductPusher` 或未配置 Secret API Key |
| **渠道连通性** | `CHANNEL_UNREACHABLE` | `ERROR` | `publish-metadata` 探测失败或超时 |
| **SPU 基础** | `SPU_DISABLED` | `ERROR` | `Spu.status != 1`，需先启用 SPU |
| **SPU 基础** | `TITLE_REQUIRED` | `ERROR` | `title` 为空或超过 200 字符 |
| **SPU 基础** | `HANDLE_INVALID` | `ERROR` | `handle` 为空或不符合 `^[a-z0-9]+(?:-[a-z0-9]+)*$` |
| **SPU 基础** | `DESCRIPTION_EMPTY` | `WARNING` | `description` 为空（建议补充，不阻断刊登） |
| **图片媒体** | `IMAGES_EMPTY` | `WARNING` | 图集与主图均为空（不阻断，Storefront 将显示占位图） |
| **图片媒体** | `IMAGE_URL_INVALID` | `ERROR` | 任一图片 URL 非合法 `http://` 或 `https://` 地址 |
| **Medusa 集成** | `SALES_CHANNEL_REQUIRED` | `ERROR` | `salesChannelIds` 为空，或所选 ID 不在当前启用的渠道列表中 |
| **Medusa 集成** | `SHIPPING_PROFILE_REQUIRED` | `ERROR` | `shippingProfileId` 为空或无效（结账无法匹配物流） |
| **Medusa 集成** | `CATEGORY_INVALID` | `WARNING` | 所选类目 ID 在远端已删除或停用 |
| **变体选择** | `VARIANTS_EMPTY` | `ERROR` | 未勾选任何 SKU 作为可售变体 |
| **变体选择** | `SKU_DISABLED` | `ERROR` | 勾选了停用状态的内部 SKU |
| **变体编码** | `PLATFORM_SKU_DUPLICATE` | `ERROR` | 本次列表内 `platformSku` 重复，或已被同店铺其他 SPU 的 `goods` 占用 |
| **规格维度** | `OPTION_VALUE_MISSING` | `ERROR` | 启用了规格维度（如 `Color` / `Size`），但某变体缺少对应属性值 |
| **规格维度** | `OPTION_COMBINATION_DUPLICATE` | `ERROR` | 同商品内任意两个变体的规格值组合完全重复（Medusa 拒绝） |
| **定价币种** | `PRICE_INVALID` | `ERROR` | 变体售价非数值或 `< 0` |
| **定价币种** | `PRICE_CURRENCY_NOT_IN_REGIONS` | `ERROR` | 变体价格未覆盖目标店铺任意已开通 Region 币种（默认 `EUR / USD`） |
| **库存提示** | `SELLABLE_STOCK_ZERO` | `WARNING` | 勾选 SKU 当前 Waves 可售库存为 0（不阻断，上架后显示缺货） |

---

## 7. UX 优先且可实时预览的 SPU 刊登工作台设计

- **入口 1**：SPU 详情页（`/goods/spus/$code`）顶部操作栏新增 **「刊登到渠道」** 主按钮，底部增加「各店铺刊登状态」区（展示状态徽标、`externalProductId`、失败一行摘要与快捷跳转）。
- **入口 2**：商品管理侧栏新增 **`/goods/publish`**（渠道刊登中心），支持按店铺、状态筛选与快速定位失败记录。
- **工作台路由**：`/goods/spus/$code/publish?shopCode=MEDUSA`（顶部吸顶状态栏 + 左右双栏分屏）。

### 双栏布局与核心交互

```text
+-----------------------------------------------------------------------------------------------+
| <- 返回 SPU-TEE-001 | 店铺: [ MEDUSA v ]  (o) 已连接 (EUR/USD · Default Sales Channel)        |
| 状态: [发布失败]  校验: [缺失阻断 2 项 · 提示 1 项]  [保存草稿] [重新校验] [发布到Medusa(禁)] |
+-----------------------------------------------------+-----------------------------------------+
| 左栏：结构化刊登表单（各节右上角带校验状态徽标）     | 右栏（吸顶）：[实时商城预览] [校验与日志]|
|                                                     +-----------------------------------------+
| 1. 基础信息与 Medusa 渠道配置            [阻断 1]   | (Tab 1 · 可交互 Storefront 预览)        |
|   商品标题* / 副标题 / Handle*[自动生成] / 描述     |   [桌面 | 移动]   币种切换 [USD | EUR]   |
|   目标状态 (o) published  ( ) draft                 |   [主图 + 缩略图]   Classic Cotton Tee  |
|   销售渠道* [x Default Sales Channel]               |                     USD 29.50           |
|   运费方案* [ 请选择 Shipping Profile v ] <-- 红框  |                     Color: [Blk] [Wht]  |
|   Medusa类目 [ Shirts x ]                           |                     Size:  [S] [M] [L]  |
|                                                     |                     SKU: TEE-BLK-M      |
| 2. 主图与图集（URL直填 · 排序 · 设主图）  [通过]    |                     库存: 现货 42 件    |
|   [主图] [图2] [图3] [+ 添加URL]（自动标记裂图）    |                     [ Add to Cart ]     |
|                                                     +-----------------------------------------+
| 3. 规格维度与变体矩阵（已选 3/4 SKU）    [阻断 1]   | (Tab 2 · 预校验清单 + 失败诊断步骤日志) |
|   [一键按SKU原价填USD]  [一键按汇率填EUR(x0.92)]    |   [阻断] 缺 shipping_profile_id [定位]  |
|   [x] TEE-BLK-S | Black | S | USD 29.50 | 库18      |   [阻断] TEE-WHT-L 缺售价       [定位]  |
|   [x] TEE-BLK-M | Black | M | USD 29.50 | 库42      |   ------------------------------------- |
|   [x] TEE-WHT-L | White | L | [空] <--红| 库0       |   [失败] 20:52 · HTTP 400 · 1.2s        |
|                                                     |   根因: SKU TEE-BLK-S 已存在冲突         |
| 4. 高级选项（重量/尺寸/报关/allow_backorder）       |   [展开步骤日志 (3步)]  [一键原地重试]   |
+-----------------------------------------------------+-----------------------------------------+
```

### 核心 UX 亮点
1. **自动预填**：打开即带出 SPU 标题/描述/图集、SKU 规格与价格，以及 Medusa 默认销售渠道与默认运费方案。
2. **可交互商城预览**：支持桌面/移动切换、币种（`EUR` / `USD`）切换，点击 Color / Size 按钮实时联动变体主图、价格、SKU、库存与加购按钮可用态；图片 URL 裂图实时标红提示。
3. **阻断校验与「定位修复 →」**：存在 `ERROR` 时发布按钮禁用；点击校验清单任意一条「定位修复 →」，左栏自动平滑滚动至对应表单字段或变体行并脉冲高亮。
4. **二次更新 Diff 提示**：对 `PUBLISHED` 商品再次修改时，提示本次将「更新主信息 / 更新 N 个既有变体 / 新增 M 个变体」，防止误操作。

---

## 8. 失败原因展示、步骤日志与错误翻译器

采用**「抬头摘要 + 结构化步骤时间线 + 脱敏原始报文」三层渐进展示**：

1. **列表页与 SPU 详情页**：红色 `发布失败` 徽标 + 一行中文人话根因摘要（如：`Medusa 拒绝：SKU "TEE-BLK-S" 已被远端商品占用（HTTP 400）`）。
2. **刊登页右栏 / 失败诊断抽屉**：渲染 `spu_publish_log.step_logs_json` 时间线：
   ```json
   [
     { "step": "PRECHECK", "label": "前置集成参数校验", "status": "SUCCESS", "durationMs": 12, "detail": "18 项规则全部通过" },
     { "step": "RESOLVE_PRODUCT", "label": "按 handle 查询远端幂等状态", "status": "SUCCESS", "durationMs": 85, "detail": "未命中已有商品，准备新建" },
     { "step": "CREATE_PRODUCT", "label": "POST /admin/products", "status": "FAILED", "durationMs": 210, "httpStatus": 400, "detail": "Variant SKU 冲突，请调整 platformSku", "rawError": "{\"type\":\"invalid_data\",\"message\":\"Variant with sku: TEE-BLK-S already exists.\"}" }
   ]
   ```
3. **`MedusaErrorTranslator` 中文翻译与行动建议**：
   - `already exists`（handle / sku 重复）→ 提示修改 Handle 或 Platform SKU 后重发（永久性失败，不自动重试）；
   - `shipping_profile` / `sales_channel` 无效 → 提示刷新渠道元数据并重新选择；
   - `401 / 403` → 提示检查 `MEDUSA_SECRET_API_KEY` 配置与权限；
   - `429 / 5xx / timeout` → 标记「远端临时异常（可重试）」，展示 **「一键原地重试」** 按钮直接重放。

---

## 9. 关键防坑清单与 GraalVM Native 双轨合规

1. **更新变体禁止裸传全量 `variants`**：已有 `externalVariantId` 的变体必须走 `POST /admin/products/{id}/variants/batch` 的 `update`，新增走 `create`。
2. **防止与 `MedusaProductPuller` 死循环**：
   - 刊登成功后同事务将完整商品原文写入 `external_product_document`（含 SHA-256 hash）与 `external_product_sku_index`；
   - `waves-goods` 消费 `PlatformProductSynced` 时只做拉取同步，**绝不反向发 `GoodsPublishRequested`**。
3. **单 SKU 与组合 SKU 兜底**：单 SKU 无属性时自动生成 `options: [{"title": "Default", "values": ["Default"]}]`；组合 SKU（`SkuType.BUNDLE`）在 Medusa 侧作为普通可售 Variant（`manage_inventory: true`），由 Waves 统一计算组合可售量后推送。
4. **GraalVM Native 双轨合规**：新增事件、枚举、DTO（`GoodsPublishRequested`、`GoodsPublishCompleted`、`SpuPublishStatus`、`PublishStepLog` 等）同步注册到 `WavesCommonRuntimeHints` / `GoodsNativeConfiguration` / `OrderSyncNativeConfiguration`；渠道适配器禁止使用 `@ConditionalOnProperty`。

---

## 10. 分步实施拆单计划（3 个 PR）与验收出口标准

| PR | 范围 | 核心交付 | 验收标准 |
|---|---|---|---|
| **PR 1** | **契约 + `waves-goods` 刊登领域与校验引擎** | `waves-common` 新增 `GoodsPublishRequested` / `GoodsPublishCompleted` / `SpuPublishStatus` 与 Hints；`waves-goods` Flyway 新增 `spu_channel_listing`、`spu_publish_log`（**存量 `spu`/`sku`/`goods` 零改动**）；实现草稿 CRUD、18 条预校验引擎、发布/下架 API 与 `GoodsPublishCompletedConsumer` | 单测覆盖 18 条阻断/警告规则、成功回调复用 `GoodsService` 触发 `GoodsListingChanged`、失败回调状态与步骤日志落盘，JaCoCo 达标 |
| **PR 2** | **`waves-order-sync` SPI #6 + `MedusaProductPusher` + 元数据探测** | `sync-spi` 新增 `PlatformProductPusher` 与 `PUSH_PRODUCTS`；`sync-platform-medusa` 实现元数据探测（60s 缓存）、幂等 Create / Batch Update / Unpublish 与 `MedusaErrorTranslator`；`sync-app` 新增 `V6` `product_publish_record`、同事务写 `external_product_document` + `external_product_sku_index`、重试 API 与 `GoodsPublishRequested-dlt` | 单测覆盖幂等不重复建商品、增量更新不删旧变体、4xx 翻译与 5xx 重试、同事务回写索引、零 Feign 依赖隔离与 JaCoCo 达标 |
| **PR 3** | **`waves-frontend` 双栏可预览工作台 + 实机验收** | 实现 `/goods/spus/$code/publish` 双栏工作台（自动预填、实时交互式预览、缺失参数清单 + 一键定位修复、失败摘要与步骤日志抽屉）与 `/goods/publish` 列表页；SPU 详情页入口与状态展示；Zod `.strict()` + Vitest；Medusa 实机全链路验收 | `typecheck/lint/test/build` 全绿；实机在 Waves 建 SPU+SKU+入库 → 刊登 Medusa → Storefront 自动展示且库存同步 → 下单拉单履约回写跟踪号一次跑通 |

### 出口验收清单

- [ ] 存量 `spu` / `sku` / `goods` 表结构与现有 API 响应零改动、零破坏。
- [ ] `waves-order-sync` 与 `waves-goods` 之间保持零 Feign、100% Kafka Outbox 解耦。
- [ ] 刊登前缺失任一阻断参数（如 `shipping_profile_id`、`sales_channels`、Region 币种售价、重复规格组合）时页面明确告知原因、禁用发布并支持一键定位修复。
- [ ] 刊登成功后自动初始化 `external_product_sku_index`，紧随其后的首次库存上报直接走热路径零额外 GET。
- [ ] 刊登失败时列表/详情页展示中文根因摘要，刊登页与日志抽屉展示结构化步骤日志与脱敏原始错误，临时故障支持一键原地重试。
