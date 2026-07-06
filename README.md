# Waves 微服务项目

一个基于 Spring Boot + Kotlin 的电商后台微服务项目，采用 Maven 多模块架构，覆盖产品、库存、采购、订单、物流五大领域。所有服务使用内存存储（`ConcurrentHashMap`）便于快速启动和演示，业务模块之间通过 Feign 客户端协同。

## 📁 项目结构

```
waves/
├── waves-common/              # 共享模块（实体基类、DTO、枚举、异常、错误码、领域事件）
├── waves-bom/                 # 依赖版本 BOM
├── waves-eventing/            # Kafka 领域事件发布基础设施（auto-configuration）
├── waves-goods/               # 产品中心服务（端口 8081）
├── waves-goods-client/        # 产品中心 Feign 契约
├── waves-inventory/           # 库存中心服务（端口 8086）
├── waves-inventory-client/    # 库存中心 Feign 契约
├── waves-purchase/            # 采购服务（端口 8085）
├── waves-order/               # 订单服务（端口 8082，消费 PlatformOrderReceived）
├── waves-order-sync/          # 订单同步服务（端口 8090，外部平台拉单 + Mock）
├── waves-logistics/           # 物流服务（端口 8088）
├── waves-logistics-client/    # 物流 Feign 契约
├── waves-settlement/          # 结算服务（端口 8083，旧模块）
├── waves-base/                # 基础模块（端口 8084，库形式）
├── waves-gateway/             # API 网关（端口 8080）
└── waves-test/                # 集成测试模块（JVM 驱动的 E2E）
```

模块依赖遵循：业务模块依赖其它服务的 `-client` 模块（Feign + DTO 契约），不直接依赖服务实现。

```
waves-goods (产品中心)
      │
      ├──→ waves-inventory (库存) ──→ 出/入库单驱动三量库存
      │         ▲
      │         │ (出库单)
waves-purchase   │
(采购)──→ RO ───┘
      │
waves-order (订单) ──→ 履约单 ──→ 出库单(库存) + 运单(物流)
      │
waves-logistics (物流)
```

## 🏗️ 技术栈

- **Java**: 21
- **Kotlin**: 2.1.20
- **Spring Boot**: 3.4.2
- **Spring Cloud**: 2024.0.0（OpenFeign 用于服务间调用，Gateway 用于统一入口）
- **构建工具**: Maven 3.6+
- **存储**: 进程内 `ConcurrentHashMap`（无数据库依赖）

## 📦 模块说明

| 模块 | 端口 | 应用名 | 职责 |
|------|------|--------|------|
| waves-gateway | 8080 | waves-gateway | 统一入口、路由转发 |
| waves-goods | 8081 | waves-goods | 分类/属性/SPU/SKU/Goods |
| waves-order | 8082 | waves-order | 销售订单/履约单/包裹（消费 PlatformOrderReceived） |
| waves-settlement | 8083 | waves-settlement | 结算（旧模块） |
| waves-base | 8084 | waves-base | 共享基础（库形式） |
| waves-purchase | 8085 | waves-purchase | 供应商/采购单/收货/退货 |
| waves-inventory | 8086 | waves-inventory | 仓库/库存/出入库单 |
| waves-logistics | 8088 | waves-logistics | 渠道/运费模板/运单 |
| waves-order-sync | 8090 | waves-order-sync | 外部平台拉单 + Mock 同步器 |

### 错误码分区

- `1xxx` 产品中心
- `2xxx` 订单
- `3xxx` 结算
- `4xxx` 采购
- `5xxx` 库存
- `6xxx` 物流

详细设计与状态机参见 [`docs/`](docs/) 下各模块设计文档与 [`roadmap.md`](docs/roadmap.md)。

## 🚀 快速开始

### 前置要求

- JDK 21（项目默认 `JAVA_HOME` 指向 Java 21，如本机默认 JDK 不同需手动切换）
- Maven 3.6+（或使用仓库自带的 `./mvnw`）
- 6 个可用端口：8080/8081/8082/8085/8086/8088

### 1. 构建整个项目

```bash
# 切换到 Java 21（如需）
export JAVA_HOME=/path/to/jdk-21
export PATH=$JAVA_HOME/bin:$PATH

# 安装所有模块到本地 Maven 仓库
./mvnw clean install -DskipTests
```

如果只改了单个模块，可以按依赖顺序重新安装：

```bash
./mvnw -pl waves-common install -DskipTests
./mvnw -pl waves-bom install -DskipTests
./mvnw -pl waves-goods-client,waves-inventory-client,waves-logistics-client install -DskipTests
./mvnw -pl waves-goods,waves-inventory,waves-purchase,waves-order,waves-logistics install -DskipTests
```

### 2. 启动服务

服务之间通过 Feign 调用，**必须按依赖顺序启动**：goods → inventory → purchase / order / logistics（这三者彼此独立）→ gateway（可选）。`waves-order-sync` 是辅助服务，按需启动（依赖 Kafka，详见下文「订单同步」一节）。

每个服务用一条独立的终端窗口启动（或将 `&` + `nohup` 放入后台）：

```bash
./mvnw -pl waves-goods      spring-boot:run   # 8081 产品中心
./mvnw -pl waves-inventory  spring-boot:run   # 8086 库存
./mvnw -pl waves-purchase   spring-boot:run   # 8085 采购
./mvnw -pl waves-order      spring-boot:run   # 8082 订单
./mvnw -pl waves-logistics  spring-boot:run   # 8088 物流
./mvnw -pl waves-gateway    spring-boot:run   # 8080 网关（可选）
./mvnw -pl waves-order-sync spring-boot:run   # 8090 订单同步（可选，需先起 Kafka + goods）
```

健康探测：每个业务服务都注册了 Spring Boot Web，可直接访问任意路径判断是否启动完成，例如：

```bash
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8081/api/category   # 200 即可
```

### 3. 通过网关访问

启动网关后，所有服务统一走 `http://localhost:8080`：

| 网关路径 | 转发到 |
|----------|--------|
| `/api/goods/**`, `/api/category/**`, `/api/spu/**`, `/api/sku/**`, `/api/attr-def/**`, `/api/attr-group/**` | 商品 8081 |
| `/api/sales-order/**`, `/api/fulfillment-order/**`, `/api/package/**` | 订单 8082 |
| `/api/supplier/**`, `/api/purchase-order/**`, `/api/receive-order/**`, `/api/purchase-return/**`, `/api/purchase-analysis/**` | 采购 8085 |
| `/api/warehouse/**`, `/api/inventory/**`, `/api/inbound-order/**`, `/api/outbound-order/**` | 库存 8086 |
| `/api/logistics-channel/**`, `/api/freight-template/**`, `/api/freight/**`, `/api/shipment/**` | 物流 8088 |
| `/api/sync/**` | 订单同步 8090（status 查询 / 手动触发） |

查看网关路由：

```bash
curl http://localhost:8080/actuator/gateway/routes
```

### 4. 示例业务流程（curl）

```bash
# 1. 创建分类 → SPU → 单品 SKU
curl -X POST http://localhost:8081/api/category \
  -H "Content-Type: application/json" \
  -d '{"code":"CAT-A","name":"测试分类"}'

curl -X POST http://localhost:8081/api/spu \
  -H "Content-Type: application/json" \
  -d '{"spuCode":"SPU-1","name":"测试SPU","categoryCode":"CAT-A","brand":"BrandX"}'

curl -X POST http://localhost:8081/api/sku/single \
  -H "Content-Type: application/json" \
  -d '{"spuCode":"SPU-1","skuCode":"SKU-1","name":"测试SKU","price":100,"attributes":[]}'

# 2. 创建仓库 → 入库单确认（产生可用库存）
curl -X POST http://localhost:8086/api/warehouse \
  -H "Content-Type: application/json" \
  -d '{"code":"WH-1","name":"主仓","address":"深圳","type":"SELF_OWNED"}'

curl -X POST http://localhost:8086/api/inbound-order \
  -H "Content-Type: application/json" \
  -d '{"inboundOrderCode":"IB-1","warehouseCode":"WH-1","sourceType":"MANUAL","sourceCode":"SEED-1","items":[{"skuCode":"SKU-1","quantity":100}]}'

curl -X PUT http://localhost:8086/api/inbound-order/code/IB-1/confirm

# 3. 创建销售订单 → 确认 → 创建履约单（会自动在库存服务创建出库单锁库存）
curl -X POST http://localhost:8082/api/sales-order \
  -H "Content-Type: application/json" \
  -d '{"salesOrderCode":"SO-1","platformOrderNo":"PO-1","salesPlatform":"INDEPENDENT","items":[{"skuCode":"SKU-1","quantity":2,"unitPrice":100}]}'

curl -X PUT http://localhost:8082/api/sales-order/code/SO-1/confirm

curl -X POST http://localhost:8082/api/fulfillment-order \
  -H "Content-Type: application/json" \
  -d '{"fulfillmentOrderCode":"FO-1","salesOrderCode":"SO-1","warehouseCode":"WH-1","items":[{"skuCode":"SKU-1","quantity":2}]}'
```

## 🧪 测试

集成测试位于 `waves-test` 模块，使用 JUnit 5 `@Tag("integration")` 标记，通过 HTTP 真实调用各服务，属于 E2E 测试。默认配置（`pom.xml` 的 `<excludedGroups>integration</excludedGroups>`）让 `mvn test` 跳过这些测试——它们需要真实运行的服务。

### 测试矩阵

| 测试类 | 覆盖范围 |
|--------|----------|
| `InventoryOperationsE2ETest` | 仓库、入库单、出库单、三量库存流转 |
| `PurchaseToInventoryE2ETest` | 采购单 → 发运 → 收货 → 库存联动 |
| `OrderE2ETest` | 销售订单、履约单、包裹、取消级联、库存锁定/释放 |
| `LogisticsE2ETest` | 渠道、运费模板/计算、运单生命周期、事件轨迹 |

### 运行集成测试

前置：按上面「启动服务」一节启动 goods / inventory / purchase / order / logistics 五个服务（无需启动网关）。

```bash
./mvnw -pl waves-test test -DexcludedGroups= -Dgroups=integration
```

关键参数：
- `-DexcludedGroups=` 清空排除组（取消默认排除 `integration`）
- `-Dgroups=integration` 只跑 `integration` 标签的测试
- 也可以用 `-Dgoods.url=...`、`-Dinventory.url=...` 等覆盖服务地址（默认为 `localhost:8081` 等）

预期输出：35 个测试全部通过（库存 6 + 采购 5 + 订单 10 + 物流 14）。

### 单元测试

目前模块内尚无单独的单元测试，业务校验逻辑主要通过集成测试覆盖。

## 🎯 核心设计

### 1. 统一响应格式

所有 API 返回 `ResponseDto<T>`：

```json
{ "code": 200, "message": "success", "data": {...} }
```

业务错误时 `code` 为对应错误码（如 `5004` 库存不足），`data` 为 `null`。

### 2. 业务异常 + 错误码分区

`BusinessException` 携带分区错误码，`GlobalExceptionHandler` 在每个业务模块统一捕获并转成 `ResponseDto`。服务间 Feign 调用会把上游业务码透传，避免错误语义丢失（例如订单创建履约单时库存不足会原样抛出 `5004`）。

### 3. 单据驱动的库存变动

库存模块只通过入库单/出库单变更库存，不做直接增删：
- 销售履约单创建 → 生成 `SALES_ORDER` 类型出库单（`PROCESSING`）→ 锁定库存（`availableQty` ↓，`lockedQty` ↑）
- 履约单打包完成交接 → 确认出库单 → 扣减库存（`lockedQty` ↓）
- 履约单取消 → 取消出库单 → 释放锁定（`lockedQty` ↓，`availableQty` ↑）

### 4. xxx-client 模块模式

每个需要被调用的服务都有一个 `waves-xxx-client` 模块，仅包含 Feign 接口和 DTO。调用方依赖 client 模块，不依赖服务实现，避免循环依赖。

### 5. 测试金字塔

遵守测试金字塔：少量 E2E（`waves-test` 中的 `integration`）覆盖跨模块主流程，后续应在各业务模块内补充单元测试和集成测试。

## 📥 订单同步（waves-order-sync）

独立运行的辅助服务（端口 8090），从外部平台拉单后通过 Kafka 投递给 `waves-order`，让订单创建走异步消息驱动。完整设计见 [`docs/order-sync-design.md`](docs/order-sync-design.md)。

### 架构与流程

```
   ┌───────────────────────┐
   │ AmazonOrderSynchronizer│ ─┐
   ├───────────────────────┤  │     ┌──────────────┐     ┌────────────────────┐
   │ MockOrderSynchronizer │ ─┼────►│SyncScheduler │ ──► │ PlatformOrderReceived│ ──► waves-order
   └───────────────────────┘  │     │ (per impl)   │     │ (Kafka topic)      │     (consumer)
                Other ...     ┘     └──────────────┘     └────────────────────┘
```

- **可插拔端口**：`OrderSynchronizer` 接口对应一个平台实现，注册为 bean 后 `SyncSchedulingConfig` 自动按各自 `intervalMs` 调度——新增平台零改动调度层
- **Kafka 解耦**：同步器不直接调订单服务，统一发 `PlatformOrderReceived` 事件，订单服务消费时按 `salesOrderCode` 幂等创建（`SalesOrderService.createIfAbsent`）
- **失败隔离**：单轮拉取失败 / 单条投递失败都不阻塞下一轮；消费侧不可恢复异常 3 次重试后进 DLT

### 启用 Mock 同步器

需要先启 Kafka（项目根 `docker-compose.yml` 已提供 KRaft 单节点）：

```bash
docker compose up -d                                  # 起 Kafka :9092
./mvnw -pl waves-order-sync spring-boot:run \
  -Dspring-boot.run.arguments="--waves.sync.mock.enabled=true --waves.sync.mock.interval-ms=3000 --waves.sync.mock.batch-size=2"
```

启动后每 3 秒发 2 单到 Kafka，订单服务消费后 `GET /api/sales-order` 应能看到 `MOCK-*` 编码的订单。

### 主要配置项

| 配置 | 默认 | 说明 |
|------|------|------|
| `waves.sync.mock.enabled` | `false` | 是否启用 Mock 同步器（生产默认关） |
| `waves.sync.mock.interval-ms` | `5000` | 拉单间隔 |
| `waves.sync.mock.batch-size` | `1` | 每轮产生订单数 |
| `waves.sync.mock.platforms` | `INDEPENDENT` | 随机抽取的平台列表 |
| `waves.sync.mock.sku-pool` | (空) | 随机 SKU 池，空则从 goods 服务拉取并缓存 |
| `waves.sync.mock.price-min` / `price-max` | `10` / `1000` | 单价随机区间 |
| `waves.sync.mock.items-per-order-min` / `max` | `1` / `3` | 每单 SKU 数量区间 |

完整配置项见 `MockOrderProperties` 或设计文档。

### Admin 端点

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/sync/status` | 各同步器最近一轮统计（pulled / published / failed / elapsedMs） |
| POST | `/api/sync/trigger/{platform}` | 手动触发某平台一轮拉取并投递（开发调试） |

## 🔧 配置说明

各服务的 `application.properties` 自带默认端口和依赖服务 URL。如需覆盖（例如连远程机器），用系统属性：

```bash
./mvnw -pl waves-order spring-boot:run -Dspring-boot.run.jvmArguments="-Dinventory.url=http://inv-host:8086 -Dgoods.url=http://goods-host:8081"
```

## 📝 开发注意事项

1. **服务启动顺序**：goods → inventory → (purchase / order / logistics) → gateway。违反顺序会导致 Feign 调用找不到目标。
2. **改 client 模块要重新 install**：`waves-xxx-client` 的 DTO 变更后，必须先 `mvn install` 才能被业务模块感知。
3. **内存存储无持久化**：重启即丢失。集成测试使用 `System.currentTimeMillis()` + 随机后缀生成业务编码，避免跨次运行撞码。
4. **Java 版本**：Spring Boot 3.4 的 Maven 插件需要 Java 17+，项目目标版本为 Java 21。
5. **循环依赖**：订单模块内 `SalesOrderService` ↔ `FulfillmentOrderService` ↔ `PackageService` 互相调用，通过 `@Lazy` 打破 bean 初始化环。

## 🔄 未来扩展

参见 [`docs/roadmap.md`](docs/roadmap.md)。重点方向：
- 数据库（PostgreSQL + JPA + Flyway）
- 服务注册发现（Nacos/Eureka）
- 分布式事务（Seata）
- 缓存（Redis）
- 真实平台同步器（Amazon SP-API / Shopify Admin API），按 `OrderSynchronizer` 端口扩展
- 监控（Prometheus + Grafana）与日志（ELK）

## 📄 许可证

MIT License
