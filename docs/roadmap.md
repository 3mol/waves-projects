# Waves 产品路线图

## 已完成

### 产品中心（waves-goods, port 8081）
- SPU / 单品SKU / 组合品SKU
- 分类、属性定义、属性组（required 在属性组中定义）
- 平台上架商品（Goods）：关联产品SKU、商品属性 + 平台属性
- 双属性体系：商品属性（三元组）、平台属性（ASIN/FNSKU等）
- API Gateway 路由

---

## 设计已完成

### 库存中心（waves-inventory, port 8086）
- 仓库管理（自有仓/第三方仓/海外仓/退货仓）
- SKU 库存：可用库存 / 待发库存 / 不可用库存（三量模型）
- 入库单 / 出库单（PROCESSING → CONFIRMED / CANCELLED）
- 库存流水（不可变，含变更前后余额）
- 出库单驱动库存变动：SALES_ORDER 类型创建即锁定，确认扣减，取消释放
- 错误码 5001-5010

### 采购模块（waves-purchase, port 8085）
- 供应商管理
- 采购单（DRAFT → SUBMITTED → CONFIRMED → SHIPPED → PARTIAL_RECEIVED → FULLY_RECEIVED → CLOSED）
- 采购发运（SHIPPED 状态，在途由采购单追踪）
- 收货单（支持多采购单，指定仓库，确认时自动创建并确认入库单）
- 采购退货
- 成本分析（按供应商 / 按 SKU / 总览）
- 错误码 4001-4010

### 订单模块（waves-order, port 8082）
- 销售订单（PENDING → CONFIRMED → FULFILLING → SHIPPED → COMPLETED / CANCELLED）
- 履约单（按仓库拆分，创建时在库存模块创建出库单锁定库存）
- 包裹（履约单 1:N 包裹，打包→交接物流）
- 跨模块联动：创建履约单→库存出库单锁定，取消履约单→库存出库单释放，包裹交接→库存出库单确认+物流创建运单
- 错误码 2001-2010

### 物流模块（waves-logistics, port 8088）
- 物流渠道管理（支持物流属性过滤：普货/带电/带磁/危险品）
- 运费模板（首重/续重阶梯计费）
- 运单管理（CREATED → LABEL_PRINTED → PICKED_UP → IN_TRANSIT → CUSTOMS_CLEARED → OUT_FOR_DELIVERY → DELIVERED → COMPLETED / EXCEPTION）
- 物流事件（手动录入轨迹，根据 statusCode 自动更新运单状态）
- 运费计算
- 错误码 6001-6011

---

## 模块依赖关系

```
                     ┌──────────────┐
                     │ waves-goods  │ 产品中心
                     │ (SPU/SKU/    │
                     │  Goods/属性) │
                     └──────┬───────┘
                            │
              ┌─────────────┼─────────────┐
              ▼             ▼             ▼
      ┌──────────┐  ┌──────────┐  ┌──────────┐
      │ purchase │  │inventory │  │  order   │ 销售订单
      │  采购    │  │  库存    │  │ 履约+包裹│
      └─────┬────┘  └────┬─────┘  └─────┬────┘
            │            │              │
            │ 收货→入库单 │ 出库单驱动   │ 创建履约单→出库单
            └───────────►│◄─────────────┘
                         │              │
                    出库单确认           │ 包裹交接物流
                         │              ▼
                         │      ┌──────────┐
                         └─────►│logistics │ 物流
                                │ 渠道+运单 │
                                │ 运费+轨迹 │
                                └──────────┘
```

## 服务与端口

| 模块 | 端口 | 说明 |
|------|------|------|
| waves-gateway | 8080 | API 网关 |
| waves-goods | 8081 | 产品中心 |
| waves-order | 8082 | 销售订单 + 履约 + 包裹 |
| waves-settlement | 8083 | 结算服务（待改造） |
| waves-base | 8084 | 基础服务 |
| waves-purchase | 8085 | 采购服务 |
| waves-inventory | 8086 | 库存服务 |
| waves-logistics | 8088 | 物流服务 |
| waves-stats | 8089 | 统计服务 |

## 关键设计原则

- **单据驱动库存**：所有跨模块库存变动通过入库单/出库单驱动，不直接操作库存
- **单据编码引用**：模块间通过单据编码（purchaseOrderCode、outboundOrderCode 等）关联，不使用数据库 ID
- **在途由采购单追踪**：采购发运后 SHIPPED 状态追踪在途，库存模块不维护在途量
- **履约单驱动出库**：创建履约单时创建出库单锁定库存，包裹交接后确认出库单
- **统一响应格式**：所有 API 返回 ResponseDto\<T\>

## 持久化抽象

业务服务的存储访问通过 `waves-common` 中的 `Repository<T, ID>` 端口抽象，存储方式由 Spring Profile 切换：

- **当前**：`spring.profiles.active=in-memory`，每个业务模块的 `repository/` 包内有 `InMemory{Entity}Repository`（`ConcurrentHashMap` + `AtomicLong`）。
- **未来**：`@Profile("db")` 实现类接入 JPA / R2DBC / MongoDB（选型未定），服务层代码不动。
- **事务型仓储（`InventoryRepository` + `InventoryTransactionRepository`）**：`Inventory` 主表的键是 `(warehouseCode, skuCode)` 复合业务键，不继承通用 `Repository<T, Long>`。`synchronized(inv)` 块保留在 `InventoryService` 内，未来 DB 模式由 `@Version` 乐观锁或 `SELECT ... FOR UPDATE` 替换。
- **聚合子实体**：`ShipmentEvent`、`MultiPackageShipmentBox`、`BoxItem`、`TransferItem` 等子实体通过所属聚合根持久化，不单独建仓储，ID 由服务内的 `AtomicLong` 生成。

完整设计见 `docs/persistence-design.md`。

## 前端模块（waves-frontend）

独立 pnpm 工程（非 Maven 子模块），承载**后台管理系统**，覆盖商品/库存/采购/订单/物流/结算/调拨 7 大业务域。

- **技术栈**：Vite SPA + React 19 + TypeScript strict + TanStack Router/Query/Table + Zustand + RHF + Zod + Remeda + Tailwind v4 + shadcn/ui + Biome
- **FP 强度**：轻量 FP（Remeda + 原生 TS，不引入 fp-ts/Effect）
- **集成方式**：开发期 Vite dev proxy 转发 `/api/*` → gateway `:8080`；生产期 Nginx 反代，前端代码无感知
- **前后端契约**：Zod schemas 在 `src/lib/schemas/` 手写对齐后端 DTO；未来后端接入 springdoc-openapi 后切换自动生成
- **模块映射**：7 个前端路由组（`/goods`、`/inventory`、`/purchase`、`/orders`、`/logistics`、`/settlements`、`/transfers`）按 gateway 路由对应 9 个后端服务
- **部署形态**：静态资源，无 Node 运行时

完整设计见 `docs/frontend-architecture-design.md`。

## 实施优先级

| 优先级 | 模块 | 前置依赖 | 状态 |
|--------|------|----------|------|
| P0 | waves-inventory | waves-goods | 设计完成，待实现 |
| P0 | waves-purchase | waves-goods, waves-inventory | 设计完成，待实现 |
| P1 | waves-order 改造 | waves-goods, waves-inventory | 设计完成，待实现 |
| P2 | waves-logistics | waves-order | 设计完成，待实现 |
| P3 | waves-settlement 改造 | waves-order | 待设计 |
| P1 | waves-test | 所有业务模块 | 设计完成，待实现 |
| P1 | Kafka 消息集成 | 所有业务模块 | 待设计 |
| P2 | waves-stats | waves-order, waves-goods, Kafka | 待设计 |
| P0 | waves-frontend 基础设施 + goods pilot | waves-goods + gateway | 设计完成，待脚手架 |
| P1 | waves-frontend 业务模块全量 | 各业务服务可用 | 设计完成，待实现 |

---

## 测试模块（waves-test）

独立测试模块，对所有业务模块进行集成测试、接口测试、压力测试。

### 测试类型

| 类型 | 说明 | 工具/方式 |
|------|------|-----------|
| 接口测试 | 验证各模块 API 的正确性（正常流 + 异常流） | 测试脚本，校验 ResponseDto code |
| 集成测试 | 验证跨模块联动流程（采购→库存、订单→库存→物流等） | 按业务场景编排完整链路 |
| 压力测试 | 验证并发场景下的性能和正确性（库存超卖、订单并发等） | 并发请求，校验数据一致性 |

### 集成测试场景

| 场景 | 涉及模块 | 流程 |
|------|----------|------|
| 采购入库 | goods → purchase → inventory | 创建SKU → 创建供应商 → 采购单提交/确认/发运 → 收货确认 → 验证库存增加+流水 |
| 销售履约 | goods → order → inventory → logistics | 创建SKU → 创建订单 → 创建履约单 → 创建包裹 → 打包 → 交接物流 → 验证库存扣减+运单 |
| 订单取消 | order → inventory | 创建订单 → 创建履约单（锁定库存）→ 取消履约单 → 验证库存释放 |
| 采购退货 | purchase → inventory | 采购收货 → 创建退货单 → 验证出库单+库存扣减 |
| 库存质检 | inventory | 质检冻结 → 质检释放 → 验证库存类型转换+流水 |
| 库存盘点 | inventory | 盘点调整 → 验证余额变化+流水记录 |

### 压力测试场景

| 场景 | 并发点 | 校验 |
|------|--------|------|
| 库存锁定并发 | 多个履约单同时锁定同一 SKU | 可用库存不超扣 |
| 订单创建并发 | 同一 SKU 大量并发订单 | 库存锁定总量 = 订单总量 |
| 入库确认并发 | 多个入库单同时确认 | 库存增加总量正确 |
| 单据编码唯一性 | 并发创建同类单据 | 编码无重复 |

### 文件结构

```
waves-test/
├── pom.xml
└── src/
    ├── kotlin/cc/miaooo/waves/test/
    │   ├── api/                          # 接口测试
    │   │   ├── GoodsApiTest.kt
    │   │   ├── InventoryApiTest.kt
    │   │   ├── PurchaseApiTest.kt
    │   │   ├── OrderApiTest.kt
    │   │   └── LogisticsApiTest.kt
    │   ├── integration/                  # 集成测试
    │   │   ├── PurchaseToInventoryTest.kt
    │   │   ├── OrderToInventoryTest.kt
    │   │   ├── OrderToLogisticsTest.kt
    │   │   └── FullFlowTest.kt           # 采购→库存→订单→物流全链路
    │   ├── stress/                       # 压力测试
    │   │   ├── InventoryLockStressTest.kt
    │   │   ├── OrderCreateStressTest.kt
    │   │   └── InboundConcurrentTest.kt
    │   └── common/
    │       ├── TestClient.kt             # HTTP 请求封装
    │       └── TestData.kt               # 测试数据工厂
    └── resources/
        └── application.properties        # 各服务地址配置
```

---

## Kafka 消息集成

引入 Kafka 消息队列，实现领域之间的解耦隔离。将当前模块间的同步 REST 调用逐步改造为异步消息驱动。

### 当前架构（同步 REST 调用）

```
purchase ──REST──► inventory ──REST──► logistics
   │                  ▲                  ▲
   │                  │                  │
order ────REST────────┘──────────────────┘
```

**问题**：模块间强耦合，调用链路长，任一服务不可用会阻塞整个流程。

### 目标架构（消息驱动）

```
purchase ──► Kafka ──► inventory ──► Kafka ──► logistics
   │                       ▲                       ▲
   │                       │                       │
order ────► Kafka ─────────┘───────────────────────┘
```

**收益**：模块解耦、异步处理、削峰填谷、可靠投递。

### 消息 Topic 规划

| Topic | 生产者 | 消费者 | 说明 |
|-------|--------|--------|------|
| purchase.shipped | purchase | inventory | 采购已发运，通知库存模块 |
| purchase.received | purchase | inventory | 采购已收货，创建入库单 |
| purchase.returned | purchase | inventory | 采购已退货，创建出库单 |
| order.confirmed | order | inventory | 订单已确认，准备履约 |
| order.cancelled | order | inventory | 订单已取消，释放库存 |
| fulfillment.created | order | inventory | 履约单已创建，锁定库存 |
| fulfillment.cancelled | order | inventory | 履约单已取消，释放库存 |
| package.handed-over | order | inventory, logistics | 包裹已交接，出库 + 创建运单 |
| shipment.delivered | logistics | order | 运单已签收，更新订单状态 |
| shipment.exception | logistics | order | 运单异常，通知订单模块 |

### 实施策略

采用渐进式改造，不一次性替换所有 REST 调用：

**阶段一：基础设施搭建**
- 引入 Kafka 依赖（spring-kafka）
- waves-common 定义消息基类（MessagePayload）
- 各模块配置 Kafka 生产者/消费者

**阶段二：核心链路改造**
- 采购收货 → 入库（purchase.received）
- 履约单创建 → 锁库存（fulfillment.created）
- 包裹交接 → 出库 + 创建运单（package.handed-over）
- 运单签收 → 更新订单（shipment.delivered）

**阶段三：全量改造**
- 采购发运、采购退货、订单取消、运单异常等所有跨模块调用
- 消息幂等性保障（消费端去重）
- 消息重试与死信队列

---

## 统计服务（waves-stats）

独立统计服务（port 8089），消费 Kafka 消息，对 SKU 销量和平台业绩做近实时统计。

### 数据来源

通过 Kafka 消费各业务模块的事件消息，聚合计算统计指标：

| 数据源 Topic | 来源模块 | 统计用途 |
|-------------|----------|----------|
| order.confirmed | order | 订单量、销售额 |
| fulfillment.created | order | 履约效率 |
| package.handed-over | order | 发货量 |
| shipment.delivered | logistics | 签收量、物流时效 |
| shipment.exception | logistics | 异常率 |
| purchase.received | purchase | 采购入库量 |

### 统计维度

#### SKU 销量统计

| 指标 | 说明 | 粒度 |
|------|------|------|
| salesCount | 销售数量 | 按 SKU + 时间（时/日/月） |
| salesAmount | 销售金额 | 按 SKU + 时间 |
| orderCount | 关联订单数 | 按 SKU + 时间 |
| refundCount | 退货数量 | 按 SKU + 时间 |
| refundRate | 退货率 | 按 SKU + 时间 |

#### 平台业绩统计

| 指标 | 说明 | 粒度 |
|------|------|------|
| platformOrderCount | 平台订单量 | 按 salesPlatform + 时间 |
| platformSalesAmount | 平台销售额 | 按 salesPlatform + 时间 |
| platformAvgOrderValue | 平台客单价 | 按 salesPlatform + 时间 |
| fulfillmentRate | 履约率 | 按 salesPlatform + 时间 |
| deliveryRate | 签收率 | 按 salesPlatform + 时间 |
| avgDeliveryDays | 平均物流时效（天） | 按 salesPlatform + 时间 |

### API 设计

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/stats/sku-sales` | SKU 销量查询（支持 ?skuCode=&startDate=&endDate=） |
| GET | `/api/stats/sku-sales/ranking` | SKU 销量排行榜（支持 ?top=N&period=） |
| GET | `/api/stats/platform-performance` | 平台业绩查询（支持 ?platform=&startDate=&endDate=） |
| GET | `/api/stats/overview` | 全局总览（今日订单数、销售额、履约率、签收率） |

### 文件结构

```
waves-stats/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/stats/
    │   ├── WavesStatsApplication.kt
    │   ├── entity/
    │   │   ├── SkuSalesStats.kt            # SKU 销量统计（按小时粒度）
    │   │   └── PlatformStats.kt            # 平台业绩统计（按天粒度）
    │   ├── dto/
    │   │   └── StatsDto.kt
    │   ├── consumer/
    │   │   └── StatsEventConsumer.kt       # Kafka 消息消费 + 聚合
    │   ├── service/
    │   │   ├── SkuSalesStatsService.kt
    │   │   └── PlatformStatsService.kt
    │   └── controller/
    │       └── StatsController.kt
    └── resources/
        └── application.properties
```

### 配置

```properties
server.port=8089
spring.application.name=waves-stats
spring.kafka.bootstrap-servers=localhost:9092
spring.kafka.consumer.group-id=waves-stats
```
