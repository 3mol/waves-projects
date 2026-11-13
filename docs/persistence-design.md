# 持久化抽象设计文档（Repository 端口 + 内存/数据库可切换）

> **状态（最后核对：2026-11-13）**：DB 模式**已实现**——`db` profile = PostgreSQL 16 + Spring Data JPA + Flyway，8 个持久化服务的迁移脚本在 `db/migration/<service>/`，实现细节以 [`postgresql-jpa-flyway-design.md`](postgresql-jpa-flyway-design.md) 为准。本文保留端口抽象（`Repository` 端口 + Profile 切换内存/数据库实现）的原始设计，其中「未来 DB 模式接缝」一节为历史记录，所描述的接缝已按该设计落地。

## Context

当前 7 个业务模块（waves-goods / waves-inventory / waves-order / waves-settlement / waves-logistics / waves-transfer / waves-purchase）共 **24 个 Service** 直接在字段里使用 `ConcurrentHashMap` + `AtomicLong` 做内存存储。这种写法把"业务逻辑"和"存储方式"耦合在一起，导致：

- **无法切换持久化方式**：未来想换数据库（MySQL / PostgreSQL / MongoDB 均未定）必须逐个 Service 改造，侵入业务代码。
- **测试受限**：无法用同一个 Service 实现跑内存单测 + DB 集成测试。
- **跨模块模式不一致**：`waves-common` 已有 `EventPublisher` 端口 + `waves-eventing` 的 Kafka 适配器作为"端口-适配器"先例，但持久化层没有同等抽象。

**目标**：把 `ConcurrentHashMap` 抽象为仓储接口（Port），提供内存实现（替换现有内联 Map），为未来 DB 实现预留清晰接缝。**本次不实现 DB 模式，也不做数据库选型**——只把抽象层和内存适配做好，让 DB 模式将来能通过新增 `@Profile("db")` 实现类无缝接入。

---

## 设计决策

| 维度 | 选择 | 说明 |
|---|---|---|
| 端口位置 | `waves-common` 的 `cc.miaooo.waves.common.repository` 包 | 与 `EventPublisher` 并列，作为全局端口 |
| 基础接口 | `interface Repository<T : BaseEntity, ID>` | 复用现有 `BaseEntity`（已有 `id`、`createdAt`、`updatedAt`） |
| 内存实现位置 | 各业务模块 `repository` 包（如 `waves-goods/.../repository/InMemoryGoodsRepository.kt`） | 模块自包含，符合 `-client` 模块自包含风格 |
| 模式切换 | **Spring Profiles**：`@Profile("in-memory")` / 未来 `@Profile("db")` | 启动时 `spring.profiles.active=in-memory` 显式选择 |
| ID 生成 | 内存实现内嵌 `AtomicLong`；DB 实现由数据库自增列承担 | 服务层不再持有 `idGenerator` 字段 |
| `InventoryService` 事务语义 | **保留在服务层**（`synchronized` 块不下沉） | 仓储只做数据访问；未来 DB 模式用 `@Version` 乐观锁或 `SELECT ... FOR UPDATE` 替换 `synchronized`，服务代码不变 |
| 查询方法 | 每个仓储接口显式声明领域查询（如 `findByCode`、`listByWarehouse`） | 不引入通用 Specification/Criteria（YAGNI） |

### 已确认的三个关键决策（2026-06-25）

1. **模式切换**：Spring Profiles（非 AutoConfig 条件）——24 个仓储分别切换更直观，与全局单例的 `EventPublisher` 性质不同。
2. **内存实现位置**：各业务模块的 `repository` 包内（非共享 `waves-persistence-inmemory` 模块）——保持模块边界清晰。
3. **`InventoryService` 抽象方式**：保留服务层 `synchronized`，仓储只做数据访问——避免业务逻辑渗入持久层；DB 模式的并发控制交给 JPA 锁机制。

---

## 设计方案

### 1. 端口定义（waves-common）

与 `EventPublisher`（`waves-common/src/main/kotlin/cc/miaooo/waves/common/event/EventPublisher.kt`）并列。

**新增** `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/Repository.kt`：

```kotlin
package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity

interface Repository<T : BaseEntity, ID> {
    fun save(entity: T): T            // id 为空则分配；非空则更新
    fun findById(id: ID): T?
    fun findAll(): List<T>
    fun deleteById(id: ID): Boolean
}
```

**新增** `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/InMemoryRepository.kt`（抽象基类，封装 `ConcurrentHashMap` + `AtomicLong`）：

```kotlin
package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

abstract class InMemoryRepository<T : BaseEntity> : Repository<T, Long> {
    protected val store = ConcurrentHashMap<Long, T>()
    private val idGen = AtomicLong(1)

    override fun save(entity: T): T {
        if (entity.id == null) {
            entity.id = idGen.getAndIncrement()
        } else {
            entity.updatedAt = LocalDateTime.now()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): T? = store[id]
    override fun findAll(): List<T> = store.values.toList()
    override fun deleteById(id: Long): Boolean = store.remove(id) != null
}
```

### 2. 业务模块的仓储接口与内存实现

每个模块新增两类文件：

```text
waves-{module}/src/main/kotlin/cc/miaooo/waves/{module}/
├── repository/
│   ├── {Entity}Repository.kt          // 接口，继承 Repository<T, Long>，声明领域查询
│   └── InMemory{Entity}Repository.kt  // @Profile("in-memory") @Repository 实现
└── service/
    └── {Entity}Service.kt             // 改造：字段从 ConcurrentHashMap 换成构造注入的 Repository
```

**示例**（以 `GoodsService` 为例）：

```kotlin
// waves-goods/.../repository/GoodsRepository.kt
interface GoodsRepository : Repository<Goods, Long> {
    fun findByPlatformSku(platformSku: String): Goods?
    fun listByRelatedSkuCode(skuCode: String): List<Goods>
}

// waves-goods/.../repository/InMemoryGoodsRepository.kt
@Repository
@Profile("in-memory")
class InMemoryGoodsRepository : InMemoryRepository<Goods>(), GoodsRepository {
    override fun findByPlatformSku(platformSku: String) =
        store.values.firstOrNull { it.platformSku == platformSku }
    override fun listByRelatedSkuCode(skuCode: String) =
        store.values.filter { it.relatedSkuCode == skuCode }.toList()
}

// waves-goods/.../service/GoodsService.kt（改造后）
@Service
class GoodsService(
    private val goodsRepository: GoodsRepository,   // 构造注入
    private val attributeDefService: AttributeDefService,
    private val attributeGroupService: AttributeGroupService,
    private val skuService: SkuService
) {
    // 原字段删除：goodsMap、idGenerator
    fun createGoods(request: CreateGoodsRequest): GoodsResponse {
        // ... 业务校验不变 ...
        val goods = Goods().apply { ... }
        goodsRepository.save(goods)                  // save 内部分配 id
        return toResponse(goods)
    }
    fun listGoodsBySkuCode(skuCode: String) =
        goodsRepository.listByRelatedSkuCode(skuCode).map { toResponse(it) }
}
```

### 3. `InventoryService` 事务型仓储（特殊处理）

`InventoryService` 是唯一的事务型服务（`synchronized` 块 + 流水账）。拆为两个仓储，**接口只做数据访问，事务逻辑留在服务**：

```kotlin
// waves-inventory/.../repository/InventoryRepository.kt
interface InventoryRepository {
    fun findByKey(warehouseCode: String, skuCode: String): Inventory?
    fun save(inventory: Inventory): Inventory
    fun findAll(): List<Inventory>
    fun listByWarehouse(warehouseCode: String): List<Inventory>
    fun listBySku(skuCode: String): List<Inventory>
}

// waves-inventory/.../repository/InventoryTransactionRepository.kt
interface InventoryTransactionRepository {
    fun save(tx: InventoryTransaction): InventoryTransaction   // 追加流水（不可变）
    fun listByWarehouseAndSku(warehouseCode: String?, skuCode: String?): List<InventoryTransaction>
}
```

服务层 `synchronized(inv) { ... }` 块**原样保留**；`recordTransaction` 改为调 `txRepo.save(tx)`；`getOrCreate` 改为 `invRepo.findByKey(...) ?: invRepo.save(Inventory(...))`。

> **关键约束**：`InventoryService` 的 `lock` / `unlock` / `inbound` / `outboundFromLocked` / `adjust` 等业务方法**不下沉到仓储**——这些是业务语义，不是数据访问。未来 DB 模式由 JPA 的 `@Version`（乐观锁）或 `@Lock(PESSIMISTIC_WRITE)`（悲观锁）替换 `synchronized`，服务代码不动。

---

## 实施阶段

参照 `docs/roadmap.md` 的优先级与阶段风格组织。

### 阶段一：基础设施（P0，前置依赖）

**目标**：定义端口，跑通一个 pilot 服务验证抽象。

| 任务 | 文件 |
|------|------|
| 新增 `Repository<T,ID>` 端口 | `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/Repository.kt` |
| 新增 `InMemoryRepository<T>` 抽象基类 | `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/InMemoryRepository.kt` |
| 选 **`waves-goods` 的 `CategoryService`** 作 pilot（字段最少、无跨服务依赖） | `waves-goods/.../repository/{CategoryRepository,InMemoryCategoryRepository}.kt`，改造 `CategoryService.kt` |
| 在 `waves-goods` 的 `application.properties` 加 `spring.profiles.active=in-memory` | `waves-goods/src/main/resources/application.properties` |

**验收**：`./mvnw -pl waves-goods clean install` 通过；`CategoryService` 的增删查行为不变。

### 阶段二：simple-CRUD 服务全量推进（P1）

**目标**：把剩余 22 个简单 CRUD 服务（除 pilot 和 `InventoryService` 外）全部接入仓储。按模块批量推进，每个模块独立提交。

| 优先级 | 模块 | 服务（共 22） |
|--------|------|--------------|
| P1.1 | waves-goods（5 剩余） | SkuService、AttributeDefService、AttributeGroupService、GoodsService、SpuService |
| P1.2 | waves-purchase（4） | SupplierService、PurchaseOrderService、ReceiveOrderService、PurchaseReturnService |
| P1.3 | waves-order（3） | SalesOrderService、FulfillmentOrderService、PackageService |
| P1.4 | waves-settlement（3） | SettlementOrderService、SettlementItemService、PaymentService |
| P1.5 | waves-logistics（4） | ShipmentService、LogisticsChannelService、FreightTemplateService、MultiPackageShipmentService |
| P1.6 | waves-transfer（2） | TransferOrderService、BoxService |

**关键约束**：
- 不改变任何对外 API 行为（DTO、错误码、状态机不变）
- 不改变服务层的业务校验顺序
- ID 生成由仓储的 `save` 承担，服务层不再持有 `AtomicLong`
- 复合字段查询在每个仓储接口上显式声明，不引入通用 Specification

### 阶段三：`InventoryService` 事务型仓储（P1）

**目标**：把唯一的事务型服务拆分为 `InventoryRepository` + `InventoryTransactionRepository`。

| 任务 | 文件 |
|------|------|
| 新增两个仓储接口 | `waves-inventory/.../repository/{InventoryRepository,InventoryTransactionRepository}.kt` |
| 新增两个内存实现（`@Profile("in-memory")`） | `waves-inventory/.../repository/InMemory*.kt` |
| 改造 `InventoryService`：字段换仓储，`synchronized` 块保留，`recordTransaction` 改调 `txRepo.save`，`getOrCreate` 改调 `invRepo.findByKey ?: invRepo.save` | `waves-inventory/.../service/InventoryService.kt` |
| 加 profile | `waves-inventory/src/main/resources/application.properties` |

**验收**：
1. 现有压力测试场景（`docs/roadmap.md` 中"库存锁定并发""入库确认并发"）行为不变
2. `waves-test/src/test/kotlin/cc/miaooo/waves/test/integration/InventoryOperationsE2ETest.kt` 通过
3. `PurchaseToInventoryE2ETest`、`OrderE2ETest` 中跨模块库存联动通过

### 阶段四：文档与配置收尾（P2）

| 任务 | 文件 |
|------|------|
| 在 `docs/roadmap.md` 新增"持久化抽象"章节，记录端口位置、profile 约定、状态 | `docs/roadmap.md` |
| 在 `CLAUDE.md` 补充仓储模式说明（与现有 Event Publishing 章节并列） | `CLAUDE.md` |

---

## 涉及的关键文件清单

**新增**：
- `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/Repository.kt`
- `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/InMemoryRepository.kt`
- `waves-{each-module}/src/main/kotlin/.../repository/{Entity}Repository.kt` × 24
- `waves-{each-module}/src/main/kotlin/.../repository/InMemory{Entity}Repository.kt` × 24（InventoryService 拆 2 个，故实际文件数 25）

**改造**：
- 24 个 `Service.kt`（字段从 Map 换成构造注入的 Repository，移除 `idGenerator` 字段）
- 7 个 `application.properties`（加 `spring.profiles.active=in-memory`）

**复用**：
- `BaseEntity`（`waves-common/src/main/kotlin/cc/miaooo/waves/common/entity/BaseEntity.kt`）—— `id` / `createdAt` / `updatedAt`
- `EventPublisher` 的端口-适配器模式作为参照（`waves-common/src/main/kotlin/cc/miaooo/waves/common/event/EventPublisher.kt`）
- `waves-test/src/test/kotlin/cc/miaooo/waves/test/integration/*.kt` 作为回归测试基线

---

## 未来 DB 模式接缝（不在本次实施，仅记录约定）

当数据库选型确定后，DB 模式只需：

1. 各业务模块 `pom.xml` 加 JPA（或 R2DBC / MongoDB）驱动 + `spring-boot-starter-data-jpa`
2. 在同模块 `repository/jpa/` 下新增 `Jpa{Entity}Repository`（`@Profile("db")`、`@Repository`），实现同名的 `{Entity}Repository` 接口
3. 启动时 `spring.profiles.active=db` 切换
4. `InventoryService` 的 DB 适配：用 `@Version` 字段加到 `Inventory` 实体，或 `@Lock(PESSIMISTIC_WRITE)` 替换 `synchronized`，**服务层代码不动**

无需改动任何 Service、Controller、DTO、错误码——这是本次抽象的核心收益。

---

## 验证策略

> 下表为设计当时的验收记录。表中 `./mvnw clean install`、`-pl` 等根 reactor 命令写法在当前仓库（无根 POM）已不可用，可执行命令形态以 `README.md` 为准（`./mvnw -f <module>/pom.xml ...`）。

| 层次 | 命令 / 文件 | 期望 |
|------|------------|------|
| 编译 | `./mvnw clean install -DskipTests` | 全模块通过 |
| 单元测试 | `./mvnw -pl waves-transfer,waves-settlement test` | 现有单元测试（`TransferOrderServiceTest`、`TransferShipmentConsumerTest`、`SettlementEventConsumerTest`）通过 |
| 集成测试 | `./mvnw -pl waves-test test` | 6 个 E2E 测试全部通过 |
| 端到端脚本 | `./test-product-center.sh`、`./transfer-test.sh` | 行为与改造前一致 |
| 网关路由 | `curl http://localhost:8080/actuator/gateway/routes` | 路由正常，可通过网关访问所有服务 |

**回归核心断言**：
- 所有对外 API 响应（`ResponseDto` 的 `code`/`message`/`data`）字节级一致
- 错误码语义不变（`1001` 商品未找到 等）
- 状态机不变（订单 `PENDING`→`COMPLETED`、库存锁定/释放、采购单状态流转等）
- 并发场景下库存不超扣（`synchronized` 语义保留）

---

## 已知权衡

### 1. 不引入通用 Specification / Criteria

每个仓储接口显式声明领域查询（`findByCode`、`listByWarehouse`、`findUnbilled` 等），不提供通用 `findByExample` / `Specification<T>` 抽象。

**理由**：24 个服务的查询需求简单（主要是按编码、按外键、按状态过滤），通用抽象会让内存实现被迫写反射或谓词树匹配，复杂度收益比不划算。DB 实现侧 Spring Data JPA 的派生查询方法也用显式命名，与本次接口声明方式天然一致。

### 2. ID 生成放在仓储的 `save` 内部，而非独立的 `IdGenerator` 服务

服务层调用 `repo.save(entity)` 时，`save` 内部判断 `id == null` 则分配。这意味着 ID 分配与持久化原子绑定，服务层无法"先拿 ID 再做别的"。

**理由**：当前代码中没有任何服务"先取 ID 再保存"的用法（所有 `idGenerator.getAndIncrement()` 紧跟 `map[id] = entity`），独立 `IdGenerator` 是为不存在的需求设计。未来若 DB 模式需要"预生成 ID"，可在 `Repository` 上加 `nextId()` 方法，不破坏现有调用。

### 3. `InventoryService` 不下沉业务方法到仓储

未采用 `InventoryRepository.lock(...) / unlock(...) / inbound(...)` 这种把原子操作收进端口的方案。

**理由**：
- 下沉方案让仓储承载业务语义（"什么是锁定"、"什么是质检冻结"），违反端口-适配器的职责切分——仓储应只懂"存取"，不懂"业务"。
- 服务层保留 `synchronized` 让并发控制一目了然，未来切 DB 时改成 `@Version` 是同位置替换，diff 最小。
- 下沉方案对 DB 适配没有额外好处：JPA 的 `@Version` 或 `@Lock` 同样需要业务方法内组合"读-改-写"，下沉到仓储并不能减少 DB 侧代码。

### 4. 内存实现放在各业务模块而非共享 `waves-persistence-inmemory` 模块

**理由**：
- 内存实现直接依赖业务实体（如 `Goods`、`Inventory`），集中模块会反向依赖所有业务模块，破坏模块边界。
- 各模块自包含后，未来 DB 实现也在同模块的 `repository/jpa/` 下，模块边界保持对称。
- 现有 `-client` 模块（`waves-goods-client`、`waves-inventory-client` 等）已确立"模块自包含契约"的风格，持久化层沿用此风格。
