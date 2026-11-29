# 阶段 3 · 第 1 站：基础数据底座与多店铺规则配置规划

> 状态：规划中（2026-11-29）
>
> 关联路线图：[`docs/roadmap.md`](roadmap.md)（阶段 0、阶段 1、阶段 2 均已完成；本规划为阶段 3 首站，为第 2 站「多店铺逻辑库存与平台可售数量上报」及后续【财务】成本核算打底）

## 1. 背景与目标

阶段 2 质量与覆盖率门禁（`#71–#75`）及并发幂等补强（`#81`）均已落地，核心底座已具备承接阶段 3 业务增量的条件。为了顺利打通阶段 3 的优先主线——**店铺在销售平台侧的可售数量上报**，以及后续的海外仓调拨与财务成本核算，第 1 站聚焦补齐跨服务共享的基础数据底座：

1. **正式启用 `waves-base`（`:8084`）**：从当前无启动类的占位模块升级为标准 Spring Boot 微服务（双 Profile `in-memory`/`db`、独立库 `waves_base`、RBAC 权限自动上报、可观测与 JaCoCo 覆盖率接入），并提供 `clients/base-client` 跨服务契约。
2. **建设跨服务数据字典能力**：统一管理国家二字码、仓库区域、币种、费用/成本项类型等基础字典，提供面向前端与 `waves-task` 声明式导入/导出框架（`SheetDataType.DICT`）的标准选项查询契约。
3. **建立平台多店铺主数据（`waves-base`）**：在既有 `SalesPlatform` 枚举下建立 1:N 店铺主数据（`shop`），供商品刊登、拉单、销售订单、库存与统计多域共用。
4. **补齐 `waves-inventory` 仓库国家/区域属性与店铺库存上报规则**：为 `Warehouse` 新增 ISO 3166-1 alpha-2 二字国家编码与仓库区域/仓组属性，并在 `waves-inventory` 内承载店铺级逻辑库存策略（**店铺独占 / 按比例分配共享池 / 不开启**）与可售库存上报规则（物理/中央库存 vs 逻辑库存、仓库区域过滤、安全库存缓冲）。

### 架构边界决策：逻辑分层、物理分治

全仓主数据遵循「**逻辑上归属基础数据层，物理上按高内聚子域分治**」原则，避免将全部主数据堆入单一 `waves-base` 形成高耦合的「上帝服务」：

- **`waves-base`（轻量通用基础数据）**：承载跨 2+ 服务共用的数据字典（国家二字码、仓库区域、币种、费用项等）、**平台多店铺主数据（`shop`）**，以及后续扩展的法人公司/标准地址库等轻量全局主数据。
- **`waves-inventory`（仓库与渠道库存策略归属）**：`Warehouse` 暂留原服务内通过 `inventory-client` 暴露；**`shop_inventory_rule`（逻辑库存与可售上报规则）下沉至 `waves-inventory`**——该规则主要由库存域消费（仓库区域聚合、逻辑库存动态重算、安全库存扣减），放在库存域既符合「单域策略归属对应子系统」原则，也避免跨服务高频拉取规则或引入 `waves-inventory → waves-goods` 反向依赖。
- **`waves-goods` / `waves-purchase`**：`waves-goods` 继续作为商品主数据中心（类目/属性/SPU/SKU 及刊登），`Supplier` 暂留 `waves-purchase`，保证阶段 3 聚焦业务增量、不引入无业务收益的大规模搬迁。

## 2. 现状盘点（2026-11-29 `main` 代码实测）

| 模块 / 组件 | 当前现状 | 本站需补齐的内容 |
|---|---|---|
| `waves-base` | 仅有基础 `pom.xml` 与 `application.properties`（`server.port=8084`），无启动类、无业务代码、无 JPA/Flyway、无 Dockerfile、未入 compose | 升级为完整可运行服务：启动类、JPA/InMemory 双实现、Flyway 迁移、`BasePermission`、Dockerfile、JaCoCo、测试与 Compose 接入 |
| `waves-gateway` | `application.yml` 与 `application-docker.yml` 均已预留 `/api/base/**` 路由，但 `application-docker.yml` 仍指向 `localhost`（注释注明无容器） | `application-docker.yml` 将 `/api/base/**` 上游切换为 `http://waves-base:8084` |
| `clients/` | 已有 `goods-client`、`inventory-client`、`logistics-client`、`settlement-client` 4 个 Feign 契约模块 | 新增 `clients/base-client`（含 `ResponseDto.unwrapOrThrow` 契约测试），同步登记至 `Dockerfile.base` 与 `.github/scripts/affected-modules.py` |
| `db/init/` | `01-create-databases.sql` 与 `02-create-users.sql` 已覆盖 9 个持久化服务库，尚无 `waves_base` | 追加 `waves_base` 数据库与受限应用账号；新增 `db/migration/waves-base/` 迁移目录 |
| `waves-common` | 已有 `SalesPlatform` 枚举（`AMAZON` / `SHOPIFY` / `EBAY` / `WALMART` / `INDEPENDENT`），无店铺及逻辑库存枚举 | 按需补充共享枚举（如 `LogicalStockMode`、`SellableStockSource`），保持前后端与跨服务口径一致 |
| `waves-inventory` | `Warehouse` 仅有 `code` / `name` / `address` / `type` / `status`；Flyway 迁移最新为 `V2__outbound_order_version.sql` | 新增 `countryCode`（`CHAR(2)`）与 `regionCode`（`VARCHAR(32)`）（`V3`）、店铺库存与上报规则 `shop_inventory_rule`（`V4`）、DTO/API 及 `base-client` 店铺/字典校验 |
| `waves-task` | `@SheetField(dataType = SheetDataType.DICT, dataSource = "/api/.../options")` 已支持远程字典选项校验与导出反解 | `waves-base` 提供兼容的 `/api/base/dicts/{typeCode}/options` 接口，实现即插即用 |

## 3. 核心领域模型与表结构设计

### 3.1 数据字典（`waves-base`）

采用经典的「字典类型 + 字典项」两表模型，统一使用业务编码引用（不暴露数据库自增 ID 作为跨服务关联键）：

#### `dict_type`（字典类型表）

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键（`BaseEntity`） |
| `code` | `VARCHAR(64)` | `UNIQUE NOT NULL` | 字典类型编码，如 `COUNTRY_CODE`、`WAREHOUSE_REGION` |
| `name` | `VARCHAR(128)` | `NOT NULL` | 字典类型名称 |
| `description` | `VARCHAR(255)` | `NOT NULL DEFAULT ''` | 用途说明 |
| `built_in` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | 是否系统内置（内置类型禁止删除） |
| `status` | `INT` | `NOT NULL DEFAULT 1` | `1` 启用 / `0` 停用 |
| `created_at` / `updated_at` | `TIMESTAMP` | `NOT NULL` | 审计时间戳 |

#### `dict_item`（字典项表）

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键 |
| `dict_type_code` | `VARCHAR(64)` | `NOT NULL` | 所属字典类型编码 |
| `item_code` | `VARCHAR(64)` | `NOT NULL` | 字典项编码，如 `US`、`NA`、`USD` |
| `item_label` | `VARCHAR(128)` | `NOT NULL` | 展示名称，如 `美国`、`北美区` |
| `sort_order` | `INT` | `NOT NULL DEFAULT 0` | 排序权重 |
| `extra_json` | `TEXT` | `NULL` | 可选扩展属性 JSON（如国家默认币种/所属大区） |
| `status` | `INT` | `NOT NULL DEFAULT 1` | `1` 启用 / `0` 停用 |
| 唯一约束 | `UNIQUE (dict_type_code, item_code)` | — | 同类型下字典项编码唯一 |

#### 首批内置种子字典（`V2__seed_builtin_dicts.sql`）

- **`COUNTRY_CODE`**：ISO 3166-1 alpha-2 常用跨境国家二字码（`CN`、`US`、`GB`、`DE`、`FR`、`CA`、`AU`、`JP`、`SG` 等）。
- **`WAREHOUSE_REGION`**：仓库区域/仓组（`CN`、`NA`、`EU`、`APAC` 等），用于店铺可售库存按区域聚合。
- **`CURRENCY`**：常用结算与采购币种（`USD`、`EUR`、`GBP`、`CNY`、`JPY`、`CAD`、`AUD`）。
- **`COST_ITEM_TYPE`**：采购与物流费用项类型（`GOODS_COST`、`FREIGHT`、`CUSTOMS_DUTY`、`INSURANCE`、`OTHER`），为阶段 3 财务成本核算预留。

### 3.2 平台多店铺主数据（`waves-base`）

#### `shop`（店铺主表）

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键 |
| `shop_code` | `VARCHAR(64)` | `UNIQUE NOT NULL` | 全局唯一店铺编码，如 `AMZ-US-01`、`SHOP-EU-01` |
| `shop_name` | `VARCHAR(128)` | `NOT NULL` | 店铺名称 |
| `sales_platform` | `VARCHAR(32)` | `NOT NULL` | 所属销售平台（`SalesPlatform` 枚举） |
| `country_code` | `VARCHAR(2)` | `NULL` | 站点国家二字码（关联 `COUNTRY_CODE` 字典） |
| `status` | `INT` | `NOT NULL DEFAULT 1` | `1` 启用 / `0` 停用 |
| `platform_config_json` | `TEXT` | `NULL` | 平台对接扩展配置占位（站点 ID / 店铺外部 ID 等，不含明文密钥） |

### 3.3 仓库国家/区域属性与店铺库存上报规则（`waves-inventory`）

#### 仓库实体扩展（`V3__warehouse_country_and_region.sql`）

- **实体扩展**：`Warehouse` 新增：
  - `countryCode: String?`（数据库列 `country_code CHAR(2)`，存储 ISO 3166-1 alpha-2 二字码，自动转大写）
  - `regionCode: String?`（数据库列 `region_code VARCHAR(32)`，存储仓库区域编码）
- **Flyway 迁移**：新增 `db/migration/waves-inventory/V3__warehouse_country_and_region.sql`，采用可空列兼容存量仓库记录，并建立 `idx_warehouse_region_code` 索引支撑第 2 站按区域聚合中央库存。
- **契约与查询扩展**：`CreateWarehouseRequest` / `UpdateWarehouseRequest` / `WarehouseResponse` 补齐 `countryCode`、`regionCode`；`GET /api/warehouse` 新增可选筛选参数 `countryCode`、`regionCode`；创建/更新仓库时通过 `clients/base-client` 校验非空 `countryCode` / `regionCode`（可通过配置开关隔离局部单测）。

#### `shop_inventory_rule`（店铺库存与可售数上报规则表，`V4__shop_inventory_rule.sql`）

| 字段 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGSERIAL` | PK | 主键 |
| `shop_code` | `VARCHAR(64)` | `UNIQUE NOT NULL` | 关联店铺编码 |
| `logical_stock_mode` | `VARCHAR(32)` | `NOT NULL DEFAULT 'DISABLED'` | 逻辑库存模式：`DISABLED`（不开启）/ `EXCLUSIVE`（店铺独占）/ `SHARED_POOL`（按比例分配共享池） |
| `share_ratio` | `NUMERIC(5,4)` | `NOT NULL DEFAULT 0` | 共享池默认分配比例（`0.0000`–`1.0000`，仅 `SHARED_POOL` 模式生效；第 2 站支持按 SKU 级覆写） |
| `sellable_source` | `VARCHAR(32)` | `NOT NULL DEFAULT 'CENTRAL'` | 可售库存上报来源：`CENTRAL`（中央/物理可用库存）/ `LOGICAL`（店铺逻辑库存） |
| `warehouse_regions` | `TEXT` | `NOT NULL DEFAULT '[]'` | 参与计算的仓库区域编码列表 JSON（空数组表示不限区域，取全仓） |
| `warehouse_codes` | `TEXT` | `NOT NULL DEFAULT '[]'` | 可选指定仓库编码白名单 JSON（配置后优先按白名单过滤） |
| `safety_stock` | `INT` | `NOT NULL DEFAULT 0` | 安全库存缓冲量（上报值 `max(0, baseQty - safetyStock)`） |
| `report_enabled` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | 是否开启平台可售数量自动上报（默认关闭，支持按店铺灰度开启） |
| `version` | `BIGINT` | `@Version` | 乐观锁版本，防并发覆盖规则 |

#### 核心业务校验规则

1. 当 `logical_stock_mode = DISABLED` 时，`sellable_source` **禁止**设为 `LOGICAL`（避免配置冲突导致第 2 站计算悬空）。
2. 当 `logical_stock_mode = SHARED_POOL` 时，`share_ratio` 必须满足 `0 < share_ratio <= 1`；非 `SHARED_POOL` 模式自动归零或忽略。
3. 保存规则时通过 `clients/base-client` 校验 `shop_code` 在 `waves-base` 中存在，且 `warehouse_regions` 非空时每一项均在 `WAREHOUSE_REGION` 字典中有效；`warehouse_codes` 非空时直接校验本库 `Warehouse` 存在。
4. `safety_stock >= 0`。

## 4. API 契约、权限与跨服务客户端

### 4.1 权限定义（`BasePermission`）

在 `waves-base` 中定义 `BaseDomainPermission : BasePermission`，启动自动上报 `waves-auth` 动态权限树：

| 权限编码 | 说明 |
|---|---|
| `base:dict:read` | 查看字典类型与字典项（含选项下拉查询） |
| `base:dict:write` | 新增/编辑/启停字典类型与字典项 |
| `base:shop:read` | 查看店铺主数据列表与详情 |
| `base:shop:write` | 新增/编辑/启停店铺主数据 |
| `inventory:shop_rule:read`（`waves-inventory`） | 查看店铺库存与可售上报规则 |
| `inventory:shop_rule:write`（`waves-inventory`） | 维护店铺库存与可售上报规则 |

### 4.2 REST 接口设计（统一前缀 `/api/base/**`）

| 分组 | 方法与路径 | 说明 |
|---|---|---|
| 数据字典 | `GET /api/base/dicts/types` | 分页查询字典类型 |
| 数据字典 | `POST /api/base/dicts/types` / `PUT /api/base/dicts/types/{code}` | 创建/更新字典类型 |
| 数据字典 | `GET /api/base/dicts/{typeCode}/items` | 查询指定类型下的字典项列表 |
| 数据字典 | `POST /api/base/dicts/{typeCode}/items` / `PUT /api/base/dicts/{typeCode}/items/{itemCode}` | 创建/更新字典项 |
| 选项与校验 | `GET /api/base/dicts/{typeCode}/options` | 返回启用态 `{code, label}` 选项列表，直接兼容前端下拉与 `waves-task` `SheetDataType.DICT` |
| 选项与校验 | `GET /api/base/dicts/{typeCode}/validate?codes=US,DE` | 批量校验字典编码有效性（供 `base-client` 与业务服务调用） |
| 店铺管理 | `GET /api/base/shops` | 分页查询店铺（支持 `salesPlatform`、`status`、`keyword` 筛选） |
| 店铺管理 | `POST /api/base/shops` / `PUT /api/base/shops/{shopCode}` / `GET /api/base/shops/{shopCode}` | 店铺主数据 CRUD（支持按 `shopCode` 查询供跨服务校验） |
| 上报规则（`waves-inventory`） | `GET /api/inventory/shop-rules` / `GET /api/inventory/shop-rules/{shopCode}` / `PUT /api/inventory/shop-rules/{shopCode}` | 查询与更新店铺逻辑库存及可售数上报规则（未显式配置时按默认 `DISABLED` + `CENTRAL` 返回） |

### 4.3 `clients/base-client`

- 新建 `clients/base-client` 模块（参照 `clients/goods-client`），封装 `BaseDictClient` 与 `BaseShopClient` Feign 契约，统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义，并补齐契约单元测试。
- 在 `waves-bom`、`clients/pom.xml`、`deploy/docker/Dockerfile.base`（如 #84 已合并，否则 `Dockerfile.base`）及 `.github/scripts/affected-modules.py` 的 `SHARED` 列表同步登记。

## 5. 工程与基础设施接入清单

启用 `waves-base` 涉及全仓统一的模块清单与运行底座，实施时需一次性同步：

1. **数据库初始化**：`db/init/01-create-databases.sql` 与 `02-create-users.sql` 新增 `waves_base` 库与 `waves_base` 应用用户。
2. **容器编排与构建**：
   - 新增 `waves-base/Dockerfile`（`FROM waves-base:local AS build`）；
   - `docker-compose.yml`（或 `deploy/docker-compose.yml`）新增 `waves-base` 服务（`SPRING_PROFILES_ACTIVE=db`、健康检查、`mem_limit`、OpenTelemetry/Loki 日志接入）；
   - `docker-compose.e2e.yml` 与 `.github/workflows/e2e.yml` 的 `E2E_SERVICES` 纳入 `waves-base`；
   - `scripts/docker-build.sh` 的 `BACKEND_SERVICES` 追加 `waves-base`。
3. **网关与 CI 门禁**：
   - `waves-gateway/src/main/resources/application-docker.yml` 将 `/api/base/**` 指向 `http://waves-base:8084`；
   - `.github/scripts/affected-modules.py` 核对 `MODULES` / `ORDER` / `SHARED`（含 `waves-base` 与 `clients/base-client`）；
   - `waves-base/pom.xml` 接入 JaCoCo 插件并纳入 CI 覆盖率门禁（起步 50% 行覆盖）。
4. **前端管理界面（`waves-frontend`）**：
   - 新增 Zod Schema（`src/lib/schemas/base.ts`）、API 封装（`src/lib/api/base.ts`）与对应 Vitest 纯单元测试；
   - 新增「基础数据」二级菜单：**数据字典管理**、**店铺管理**（沿用 B2 页面规范与 `<PermissionGate>`）；
   - 库存域补齐：**仓库表单**新增国家（二字码）与仓库区域下拉（源自 `/api/base/dicts/{typeCode}/options`），并新增**店铺库存上报规则配置**入口（调用 `/api/inventory/shop-rules/**`，可与店铺详情页联动跳转）。

## 6. 分步实施拆单方案（4 步）

建议按以下 4 个独立、可验证的 Issue/PR 依次推进，每步均可独立合入 `main` 且保持 CI 绿灯：

| 步骤 | 建议 Issue 标题 | 核心范围 | 前置依赖 |
|---|---|---|---|
| **第 1 步** | `阶段 3 · 第 1 站（1/4）：启用 waves-base 服务底座、clients/base-client 与工程/CI 接入` | `WavesBaseApplication`、双 Profile 配置、Flyway 基线、`BaseDomainPermission`、`clients/base-client` 骨架、Dockerfile、DB 初始化脚本、网关 docker 路由、Compose、CI 清单与 JaCoCo 接入 | 无 |
| **第 2 步** | `阶段 3 · 第 1 站（2/4）：waves-base 数据字典后端、内置种子字典与前端管理页` | `dict_type` / `dict_item` 实体与双实现 Repository、内置 4 组种子字典（`COUNTRY_CODE` / `WAREHOUSE_REGION` / `CURRENCY` / `COST_ITEM_TYPE`）、`/options` 与 `/validate` 接口、单元测试、前端字典管理页与 Vitest 单测 | 第 1 步 |
| **第 3 步** | `阶段 3 · 第 1 站（3/4）：waves-base 平台多店铺主数据（前后端与 BaseShopClient）` | `shop` 实体与双实现 Repository、`COUNTRY_CODE` 校验、`BaseShopClient` 查询契约、单元测试、前端店铺管理页及 Vitest 单测 | 第 2 步 |
| **第 4 步** | `阶段 3 · 第 1 站（4/4）：waves-inventory 仓库国家/区域属性与店铺库存上报规则配置` | `Warehouse` 新增 `countryCode` / `regionCode`（`V3`）、新增 `shop_inventory_rule`（`V4`）与规则冲突校验/乐观锁、接入 `base-client` 校验、前后端单测、仓库表单与库存规则配置页及 `waves-test` 冒烟验证 | 第 2 步、第 3 步 |

## 7. 出口验收标准

- [ ] `waves-base`（`:8084`）在 `in-memory` 与 `db` 双 Profile 下均可独立及全栈 Compose 健康启动，`/api/base/**` 经网关鉴权与 RBAC 动态权限树闭环生效。
- [ ] 数据字典内置 `COUNTRY_CODE`、`WAREHOUSE_REGION`、`CURRENCY`、`COST_ITEM_TYPE` 4 组种子数据，`/api/base/dicts/{typeCode}/options` 可直接被前端与 `waves-task` `DICT` 列消费。
- [ ] 支持在 `waves-base` 同一 `SalesPlatform` 下维护多个 `Shop`，并在 `waves-inventory` 完整配置逻辑库存模式（`DISABLED` / `EXCLUSIVE` / `SHARED_POOL`）、可售库存来源（`CENTRAL` / `LOGICAL`）、仓库区域过滤与安全库存，非法组合及无效 `shopCode`/字典编码均在服务端被拦截。
- [ ] `waves-inventory` 仓库支持维护与筛选 `countryCode` / `regionCode`，非法编码被 `base-client` 字典校验拦截，且兼容存量无国别/区域仓库数据。
- [ ] 后端 `waves-base` / `waves-inventory` / `clients/base-client` 单元测试与 JaCoCo 覆盖率门禁全绿，前端新增 Schema 与 API 层 Vitest 单测通过，`waves-test` `db-smoke` 覆盖 10 库 Flyway 迁移历史校验。
