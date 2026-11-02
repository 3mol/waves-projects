# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

**Waves** is a Spring Boot + Kotlin microservices project using Maven multi-module architecture. It's an e-commerce system with 5 core services (including API gateway) and 1 common module.

### Technology Stack
- **Java**: 21
- **Kotlin**: 2.1.20
- **Spring Boot**: 3.4.2
- **Spring Cloud**: 2024.0.0
- **Build Tool**: Maven 3.6+

## Architecture

### Module Structure
```
waves (parent POM)
├── waves-common      # Shared module - entities, enums, DTOs, exceptions
├── waves-gateway     # API Gateway (port 8080) - Spring Cloud Gateway
├── waves-goods       # Goods service (port 8081) - product management
├── waves-order       # Order service (port 8082) - order management
├── waves-settlement  # Settlement service (port 8083) - settlement management
└── waves-base        # Base service (port 8084) - monitoring & config
```

### Module Dependencies
```
waves-common (shared by all modules)
    ↓
waves-gateway, waves-goods, waves-order, waves-settlement, waves-base
    ↓
waves-order → waves-goods (REST API call)
    ↓
waves-settlement → waves-order (REST API call)
    ↓
waves-gateway → all services (routing)
```

### Frontend Module (waves-frontend)

`waves-frontend/` is a **separate pnpm project**, NOT a Maven submodule — it is excluded from the parent `pom.xml` reactor. Stack: Vite + React 19 + TypeScript + TanStack Router/Query/Table + Zustand + RHF + Zod + Remeda + Tailwind v4 + shadcn/ui + Biome.

- **Build tool**: pnpm (independent of `./mvnw`)
- **Dev server**: `pnpm dev`（`:5173`，dev proxy 转发 `/api/*` → `http://localhost:8080` gateway）
- **Build**: `pnpm build`（产出 `dist/` 静态资源，Nginx 托管 + 反代 `/api/` 到 gateway）
- **Front ↔ Backend contract**: Zod schemas in `src/lib/schemas/`（手写对齐后端 DTO，未来切 OpenAPI 自动生成）
- **设计文档**: `docs/frontend-architecture-design.md`

### Key Design Patterns
1. **Unified Response Format** - All APIs return `ResponseDto<T>` with code, message, data
2. **Business Exception Handling** - Custom `BusinessException` with error codes (1001-3001)
3. **Parameter Validation** - Using `@Valid` and Jakarta Validation annotations
4. **Thread-Safe Storage** - `ConcurrentHashMap` + `AtomicLong` for in-memory storage
5. **Service-to-Service Communication** - REST API using `RestTemplate`
6. **SOLID** - Base on SOLID principles
7. **Testing** - Test the pyramid, Must be highly covered by unit tests, middle integration tests, few system tests

## Common Development Commands

### Docker 容器化构建与运行（默认方式）

后续测试默认在容器中跑。所有服务都有多阶段 Dockerfile,时区统一 Asia/Shanghai。

**关键文件**:
- `Dockerfile.base` — 共享构建镜像,把 7 个共享模块(waves-bom / waves-common / waves-eventing / clients 下 4 个 client)install 到 `/root/.m2`。按模块分层(每模块 COPY + RUN 独立成层);Docker 层链会重跑被改模块及其后续模块,把变更频繁的 client 放后面可减少重建范围。
- `waves-{service}/Dockerfile` — 各服务镜像,均 `FROM waves-base:local AS build`,build context 是 repo 根(`.`)
- `waves-frontend/Dockerfile` + `waves-frontend/nginx.conf` — pnpm build + nginx 托管,`/api/` 反代到 gateway,build context 是 `waves-frontend/` 子目录
- `docker-compose.yml` — 全系统编排(kafka + 10 后端 + 前端),跨服务 URL 通过 env 覆盖(如 `GOODS_SERVICE_URL=http://waves-goods:8081`)
- `docker-compose.kafka.yml` — 仅 Kafka(混合调试模式:服务跑宿主机,连 `localhost:9092`)
- `docker/maven-settings.xml` — 内部 nexus 镜像加速(gitignored,不入库)
- `scripts/docker-build.sh` — 智能构建入口

**构建镜像**:
```bash
./scripts/docker-build.sh                  # TUI 多选(fzf,Tab 多选 + 模糊搜索)
./scripts/docker-build.sh waves-goods      # 直接指定服务
./scripts/docker-build.sh --all            # 全部 11 个服务
./scripts/docker-build.sh --backend        # 10 个后端服务
./scripts/docker-build.sh --frontend       # 仅前端
./scripts/docker-build.sh --no-base waves-goods  # 跳过 base 构建(罕见,只为省 ~0.1s)
```

脚本自动先 `docker build Dockerfile.base`(Docker 分层缓存命中 <1s),再 `docker compose build <选中服务>`。改单个共享模块(如 `clients/goods-client`)时,Docker 自动重跑 base 中该模块及其后续层的 COPY+RUN,再重建受影响的服务,不需要手动判断。

**启动系统**:
```bash
docker compose up -d                              # 全容器化模式
docker compose -f docker-compose.kafka.yml up -d  # 仅 Kafka,服务跑宿主机做混合调试
```

**缓存性能基线**(参考):
| 场景 | 耗时 |
|---|---|
| base 全缓存命中 | ~0.1s |
| 单后端服务冷构建(`--no-cache`) | ~28s |
| 前端冷构建 | ~38s |
| 单服务缓存命中 | ~0.25s |
| 全部 11 服务缓存命中(串行) | ~1-3 min |

**注意事项**:
- 不要用 `docker compose build --parallel`,全缓存命中时反而更慢(Docker daemon 锁竞争)
- `waves-base:local` 只是本地构建缓存,不要 push 到 registry
- 首次构建前确保 `docker/maven-settings.xml` 存在(从宿主 `~/.m2/settings.xml` 复制,含内部 nexus 配置)
- 业务服务间互相调用走容器网络(`http://waves-{service}:{port}`),宿主访问走 `localhost:{port}` 或经 gateway `http://localhost:8080/api/...`
- **重建后端容器后无需重启前端** — nginx.conf 已配置 `resolver 127.0.0.11 valid=5s` + `set $upstream` 动态解析,会定期重解析容器 IP,gateway 容器换 IP 后最多 5s 自动恢复。Spring Cloud Gateway 仍会缓存后端 IP,如果重建了被 gateway 直连的后端服务(goods/order 等),需 `docker compose restart waves-gateway` 刷新
- **测试间需重启业务服务清空 in-memory 数据** — 当前 `spring.profiles.active=in-memory`,数据存在 JVM 堆里,`docker compose restart` 业务服务即可清空。连续两次跑 `happy-path.sh` 中间不重启的话,第二次会因 "编码已存在" 失败
- **所有服务暴露 `/actuator/health`** — `spring-boot-starter-actuator` 已加到 `waves-common`,所有业务服务传递继承,健康检查: `curl http://localhost:{port}/actuator/health` → `{"status":"UP"}`

### Build
```bash
# Build entire project
./mvnw clean install

# Build specific module (e.g., waves-common first)
./mvnw clean install -pl waves-common -am

# Skip tests
./mvnw clean install -DskipTests
```

### Run Services (in order)
```bash
# 1. Start goods service (port 8081)
./mvnw -pl waves-goods spring-boot:run

# 2. Start order service (port 8082)
./mvnw -pl waves-order spring-boot:run

# 3. Start settlement service (port 8083)
./mvnw -pl waves-settlement spring-boot:run

# 4. Start API gateway (port 8080) - recommended for unified access
./mvnw -pl waves-gateway spring-boot:run
```

**Gateway Access**:
- Gateway URL: `http://localhost:8080`
- Goods service: `http://localhost:8080/api/goods/**`
- Order service: `http://localhost:8080/api/orders/**`
- Settlement service: `http://localhost:8080/api/settlements/**`
- Base service: `http://localhost:8080/api/base/**`

**View Gateway Routes**:
```bash
curl http://localhost:8080/actuator/gateway/routes
```

### Testing
```bash
# 完整 happy path 端到端测试（采购 → 入库 → 销售订单 → 履约单 → 出库）
./scripts/happy-path.sh

# 旧版简化测试（goods → order → settlement 三服务链路）
./test-api.sh
```

`happy-path.sh` 通过 gateway 调用,验证完整业务链路:基础数据(category/warehouse/supplier/SPU/SKU/logistics-channel) → 采购单(建/提交/确认/发货) → 收货单确认(库存 +100) → 销售订单确认 → 履约单(自动锁定 10 + 拣货) → 包裹(打包/交接,自动建运单 + 扣减 locked) → 验证运单生成。脚本同时检查 HTTP 200 和业务 `code=200`,并打印每步库存状态。**运行前确保业务服务已重启清空 in-memory 数据。**

### Manual API Testing
```bash
# Create product (via gateway)
curl -X POST http://localhost:8080/api/goods \
  -H "Content-Type: application/json" \
  -d '{"name":"Test Product","description":"Test","price":100,"stock":10}'

# Create order (via gateway)
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"goodsId":1,"quantity":2}'

# Complete order (via gateway)
curl -X POST http://localhost:8080/api/orders/1/complete

# Create settlement (via gateway)
curl -X POST http://localhost:8080/api/settlements \
  -H "Content-Type: application/json" \
  -d '{"orderId":1}'

# Complete settlement (via gateway)
curl -X POST http://localhost:8080/api/settlements/1/settle
```

## Service Details

### waves-common (Shared Module)
**Package**: `cc.miaooo.waves.common`

**Key Components**:
- `BaseEntity.kt` - JPA entity base class (id, createdAt, updatedAt)
- `OrderStatus.kt` - Enum: PENDING, PAID, COMPLETED, CANCELLED
- `SettlementStatus.kt` - Enum: PENDING, SETTLED, FAILED
- `ResponseDto.kt` - Unified API response format
- `BusinessException.kt` - Custom business exceptions

**Error Codes**:
- `1001` - Goods not found
- `1002` - Insufficient stock
- `2001` - Order not found
- `2002` - Invalid order status
- `3001` - Settlement not found

### waves-gateway (Port 8080)
**Package**: `cc.miaooo.waves.gateway`

**Technology**: Spring Cloud Gateway (WebFlux-based)

**Purpose**: Unified API entry point for all microservices

**Route Configuration**:
- `/api/goods/**` → `http://localhost:8081` (Goods Service)
- `/api/orders/**` → `http://localhost:8082` (Order Service)
- `/api/settlements/**` → `http://localhost:8083` (Settlement Service)
- `/api/base/**` → `http://localhost:8084` (Base Service)

**Features**:
- Path rewriting (removes `/api/{service}` prefix)
- Health monitoring via Actuator (`/actuator/gateway/routes`)
- Reactive programming model

### waves-goods (Port 8081)
**Package**: `cc.miaooo.waves.goods`

**API Endpoints**:
- `POST /api/goods` - Create product
- `GET /api/goods/{id}` - Get product details
- `GET /api/goods` - List all products
- `POST /api/goods/reduce-stock` - Reduce stock
- `POST /api/goods/add-stock` - Add stock

**Storage**: In-memory `ConcurrentHashMap<Long, Goods>` with `AtomicLong` ID generator

### waves-order (Port 8082)
**Package**: `cc.miaooo.waves.order`

**API Endpoints**:
- `POST /api/orders` - Create order (calls goods service for product info & stock)
- `GET /api/orders/{id}` - Get order
- `GET /api/orders/{id}/detail` - Get order details
- `GET /api/orders` - List all orders
- `POST /api/orders/{id}/complete` - Complete order

**Configuration**: `goods.service.url=http://localhost:8081`

### waves-settlement (Port 8083)
**Package**: `cc.miaooo.waves.settlement`

**API Endpoints**:
- `POST /api/settlements` - Create settlement (validates order is COMPLETED)
- `GET /api/settlements/{id}` - Get settlement
- `GET /api/settlements/{id}/detail` - Get settlement details
- `GET /api/settlements` - List all settlements
- `POST /api/settlements/{id}/settle` - Complete settlement

**Configuration**: `order.service.url=http://localhost:8082`

### waves-base (Port 8084)
**Package**: `cc.miaooo.waves.base`

**Purpose**: Base service with monitoring and configuration (library module, not standalone app)

**Note**: Configured as a library module without a main application class

## Business Flow

```
1. Create Product (Goods Service)
   ↓
2. Create Order (Order Service)
   ├─→ Calls Goods Service to get product info
   ├─→ Calls Goods Service to reduce stock
   └─→ Creates order with status PENDING
   ↓
3. Complete Order (Order Service)
   └─→ Changes status to COMPLETED
   ↓
4. Create Settlement (Settlement Service)
   ├─→ Calls Order Service to get order info
   ├─→ Validates order status is COMPLETED
   └─→ Creates settlement with status PENDING
   ↓
5. Complete Settlement (Settlement Service)
   └─→ Changes status to SETTLED
```

## Event Publishing (Domain Events + Kafka)

The project ships a domain-event abstraction in `waves-common` and a Kafka-based adapter in `waves-eventing`. **No business service currently publishes or consumes events** — the scaffolding is in place for future event-driven flows.

### Abstraction (`waves-common`)
- `cc.miaooo.waves.common.event.DomainEvent<A, P>` — abstract base extending `BaseEntity`. Auto-populates `eventId` (UUID) and `occurredAt` (now) at construction time; subclasses must override `aggregateId: A` and `payload: P`.
- `cc.miaooo.waves.common.event.EventPublisher` — single-method port: `fun publish(event: DomainEvent<*, *>)`.

### Kafka adapter (`waves-eventing`)
- `cc.miaooo.waves.eventing.KafkaEventPublisher` implements `EventPublisher`. Topic = `event::class.simpleName` (e.g. `OrderCreatedEvent`); message key = `aggregateId.toString()`; value = the event serialized as JSON.
- Registered as a Spring Boot auto-configuration via `EventingAutoConfiguration` + `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`. Protected by `@ConditionalOnClass(EventPublisher, KafkaTemplate)`, `@ConditionalOnBean(KafkaTemplate)`, and `@ConditionalOnMissingBean(EventPublisher)` — business services can override by declaring their own `EventPublisher` bean.

### Local Kafka
A single-node Kafka in KRaft mode is provided via `docker-compose.yml` at the repo root:
```bash
docker compose up -d
docker compose ps
docker exec -it waves-kafka kafka-topics --bootstrap-server localhost:9092 --list
```

### Service opt-in (not yet applied to any service)
To publish events from a business service:
1. Add `waves-eventing` dependency to the service's `pom.xml`;
2. Configure `application.properties`:
   ```properties
   spring.kafka.bootstrap-servers=localhost:9092
   spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer
   spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer
   ```
3. Inject `EventPublisher` (do **not** inject `KafkaTemplate` directly) and call `publisher.publish(event)`.

**No `@ComponentScan` or `@Import` needed** — the auto-configuration is registered via `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` and loads automatically when the module is on the classpath.

## Repository Pattern (Persistence Abstraction)

The project uses a port-adapter pattern for persistence, parallel to `EventPublisher`. Business services depend on `Repository<T, Long>` interfaces; concrete storage is selected via Spring Profiles. Currently only the `in-memory` profile is implemented; `db` is reserved for when a database is chosen.

### Abstraction (`waves-common`)
- `cc.miaooo.waves.common.repository.Repository<T, ID>` — port: `save`, `findById`, `findAll`, `deleteById`. Bound `<T : BaseEntity>`.
- `cc.miaooo.waves.common.repository.InMemoryRepository<T>` — abstract base: `ConcurrentHashMap<Long, T>` + `AtomicLong` id generator. Subclasses override domain-specific queries.

### Per-module conventions
- Each business module has a `repository/` package with `{Entity}Repository` (interface extending `Repository<T, Long>`) + `InMemory{Entity}Repository` (`@Repository @Profile("in-memory")`).
- Service constructors take repository interfaces — services contain no `ConcurrentHashMap` or `AtomicLong` for aggregate roots.
- Each module's `application.properties` sets `spring.profiles.active=in-memory`.

### Special case: `InventoryService`
Transactional logic stays in the service layer. The repository is pure data access:
- `InventoryRepository` — keyed by `(warehouseCode, skuCode)`, does NOT extend `Repository<T, Long>` (semantic key isn't a Long id). Methods: `findByKey`, `save`, `listByWarehouse`, `listBySku`, `findAll`.
- `InventoryTransactionRepository` — append-only ledger. Methods: `save`, `listByWarehouseAndSku`.
- `synchronized(inv)` blocks stay in the service. `getOrCreate` uses double-checked locking on the service to preserve the "one Inventory per key" invariant (critical: subsequent `synchronized(inv)` only works if all threads share the same reference).
- For future DB mode: replace `synchronized` with `@Version` optimistic lock or `SELECT ... FOR UPDATE`. **Service code does not change.**

### Aggregate children without their own repository
Some entities are owned by an aggregate root and persisted through it — they have no `*Repository`. Examples: `ShipmentEvent` (under `Shipment`), `MultiPackageShipmentBox`/`BoxItem` (under `MultiPackageShipment`), `BoxItem`/`TransferItem` (under `TransferOrder`). IDs are assigned by service-local `AtomicLong` generators.

See `docs/persistence-design.md` for the full design and the DB-mode seam.

## Configuration Files

### Maven Configuration
- **Parent POM**: `pom.xml` - Manages dependencies and plugins
- **Module POMs**: Each service has its own `pom.xml`
- **Key Configuration**: `sourceDirectory` set to `src/main/kotlin` for Kotlin compilation

### Application Properties
- `waves-gateway/src/main/resources/application.properties` - Port 8080, gateway routes
- `waves-goods/src/main/resources/application.properties` - Port 8081
- `waves-order/src/main/resources/application.properties` - Port 8082, `goods.service.url`
- `waves-settlement/src/main/resources/application.properties` - Port 8083, `order.service.url`
- `waves-base/src/main/resources/application.properties` - Port 8084

## Important Notes

### Current State
- **Development/testing phase** - Persistence abstracted behind `Repository` ports; current profile is `in-memory` (`ConcurrentHashMap` inside `InMemory*Repository`)
- **No database** - Storage is in-memory; `db` profile reserved for future DB integration (see "Repository Pattern" section above)
- **Tests** - Unit tests per module (e.g. `waves-transfer`, `waves-settlement`); end-to-end tests in `waves-test`; manual API smoke tests via `test-api.sh`
- **Kafka available via docker-compose** - `docker compose up -d` from repo root; see "Event Publishing" section below

### Service Startup Order
Due to inter-service dependencies, start services in this order:
1. waves-goods (port 8081)
2. waves-order (port 8082)
3. waves-settlement (port 8083)
4. waves-gateway (port 8080) - optional, for unified access

### waves-base Module
The `waves-base` module is configured as a library module (not a standalone Spring Boot application). It contains shared configuration and utilities but does not have a main application class. Port 8084.

### waves-gateway Module
The `waves-gateway` module uses Spring Cloud Gateway (WebFlux-based) for routing. It provides a unified API entry point for all microservices. Routes are configured in `application.properties` with path rewriting.

## File Structure Reference

```
waves-common/src/main/kotlin/cc/miaooo/waves/common/
├── entity/BaseEntity.kt
├── enum/OrderStatus.kt
├── enum/SettlementStatus.kt
├── dto/ResponseDto.kt
└── exception/BusinessException.kt

waves-gateway/src/main/kotlin/cc/miaooo/waves/gateway/
├── WavesGatewayApplication.kt
└── resources/application.properties (routes config)

waves-goods/src/main/kotlin/cc/miaooo/waves/goods/
├── WavesGoodsApplication.kt
├── entity/Goods.kt
├── dto/GoodsDto.kt, StockRequest.kt
├── service/GoodsService.kt
└── controller/GoodsController.kt

waves-order/src/main/kotlin/cc/miaooo/waves/order/
├── WavesOrderApplication.kt
├── entity/Order.kt
├── dto/OrderDto.kt
├── service/OrderService.kt
└── controller/OrderController.kt

waves-settlement/src/main/kotlin/cc/miaooo/waves/settlement/
├── WavesSettlementApplication.kt
├── entity/Settlement.kt
├── dto/SettlementDto.kt
├── service/SettlementService.kt
└── controller/SettlementController.kt

waves-base/src/main/kotlin/cc/miaooo/waves/base/
├── (library module - no main class)
└── resources/application.properties
```

## Future Extensions (from documentation)
- ✅ API Gateway - Completed (Spring Cloud Gateway)
- Database integration (MySQL/PostgreSQL + JPA)
- Service discovery (Eureka/Nacos)
- Distributed transactions (Seata)
- Caching (Redis)
- Message queues (RabbitMQ/Kafka)
- Monitoring (Prometheus + Grafana)
- Logging (ELK/EFK)
