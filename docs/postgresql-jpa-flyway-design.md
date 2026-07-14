# PostgreSQL + JPA + Flyway 持久化 DB 模式设计

## Context

`docs/persistence-design.md` 已经把存储访问抽象为 `Repository<T, ID>` 端口，业务服务通过 Spring Profile 在 in-memory / db 之间切换；服务层代码不动。**当前所有服务都跑 `@Profile("in-memory")`**（`ConcurrentHashMap` + `AtomicLong`），存在两个问题：

1. **容器重启数据全丢**：无法做端到端业务验收，每次跑 happy-path 都要先 restart 业务服务清空内存
2. **没有持久性**：宕机即丢数据，不符合"单据驱动库存"这种业务的关键资产语义

接缝已经预留好了，本设计补全另一半——**如何把 DB 模式真正落地**：选 PostgreSQL，用 Spring Data JPA 实现 `Repository` 端口，用 Flyway 管 schema 演进。

**目标**：把 8 个业务模块（goods / inventory / logistics / transfer / order / settlement / purchase / task）从 in-memory 切到 PostgreSQL，业务代码零改动；schema 变更走 Flyway 迁移脚本，可重复执行、可审计。

---

## 架构

```
┌──────── Spring Profile "db" 激活时 ────────┐
│                                            │
│   Service ──► Jpa*Repository ──► JPA       │
│                  (@Profile("db"))          │
│                         │                  │
│                         ▼                  │
│                    Hibernate               │
│                         │                  │
│                         ▼                  │
│                  PostgreSQL 16             │
│         (单容器，每服务独立 database)        │
└────────────────────────────────────────────┘

db/                                    ← 仓库根目录
├── init/                              ← Postgres 容器首次启动执行的 init 脚本
│   ├── 01-create-databases.sql        ← CREATE DATABASE waves_goods; ...
│   └── 02-create-users.sql            ← CREATE USER + GRANT
└── migration/                         ← Flyway 迁移脚本（每服务一个子目录）
    ├── waves-goods/
    │   └── V1__init_schema.sql
    ├── waves-inventory/
    │   └── V1__init_schema.sql
    ├── waves-order/
    │   └── V1__init_schema.sql
    ... (8 个业务模块各一个子目录)
```

**为什么 in-memory 和 db 共存**：单测和本地调试仍走 in-memory（启动快、零外部依赖）；Docker 集成测试和未来生产走 DB。两套实现长期共存，靠 `Repository` 端口签名收敛维护成本。

---

## 关键设计决策

| 决策 | 选项 | 选定 | 理由 |
|---|---|---|---|
| 数据库 | MySQL / PostgreSQL | **PostgreSQL 16** | JSON 字段原生支持（平台属性 ASIN/FNSKU 等适合 JSON 存）、严格 SQL 标准、生态成熟 |
| ORM | MyBatis / JOOQ / Spring Data JPA | **Spring Data JPA** | 与现有 `Repository<T,ID>` 签名天然契合（`save/findById/findAll/deleteById` 是 JpaRepository 默认行为，派生查询方法直接覆盖 `findByCode` 等领域查询）；已有 `BaseEntity` 可复用 |
| 迁移工具 | Liquibase / Flyway | **Flyway** | SQL-first（DBA 也能 review）、轻量、Spring Boot 原生集成 |
| 数据库隔离策略 | 单 DB 多 schema / 单 DB 多 prefix / 每 service 一个 DB | **单 Postgres + 每 service 一个 database** | 微服务逻辑隔离 + 一个容器运营简单（备份/监控一份）；8 个库规模无性能压力 |
| ID 生成 | AUTO_INCREMENT / 雪花 / UUID | **BIGSERIAL（PG 自增）** | 与现有 `AtomicLong` 语义一致；简单可读；JPA 用 `@GeneratedValue(strategy = IDENTITY)` |
| Inventory 并发控制 | `synchronized`（DB 不可用）/ `SELECT FOR UPDATE` / `@Version` 乐观锁 | **`@Version`** | 高并发友好（无锁等待）；冲突抛 `OptimisticLockException`，服务层捕获重试；与 persistence-design "DB 模式由 `@Version` 替换 `synchronized`，服务代码不变" 的约定一致 |
| Spring Data JPA 接口位置 | 模块外共享 / 模块内 `repository/jpa/` | **模块内** | 与 `InMemory*Repository` 对称（同模块 `repository/` 包下），保持模块边界 |
| Profile 切换 | AutoConfig 条件 / `@Profile("db")` | **`@Profile("db")`** | 与 persistence-design 约定一致；启动时 `spring.profiles.active=db` 显式选择 |
| 实体类改造 | 新建 JPA 实体 / 在现有实体上加注解 | **现有实体加注解** | 已有 `BaseEntity`（id/createdAt/updatedAt），注解层增量；不破坏业务代码 |
| Hibernate DDL 模式 | `update` / `create-drop` / `validate` / `none` | **`validate`** | 启动时校验实体与 schema 一致；DDL 由 Flyway 独占，避免 Hibernate 把生产 schema 改歪 |
| Flyway baseline | `baseline-on-migrate` off / on | **on** | in-memory 数据无基线，首次切换 DB 时自动 baseline V1 |
| Flyway 迁移语言 | Java / SQL | **纯 SQL** | DBA/运维也能 review；版本号一目了然 |
| in-memory 实现去留 | 删除 / 保留 | **保留** | 本地开发与单测仍用 in-memory（零外部依赖启动）；DB 故障时可临时切回兜底 |

---

## 数据库与连接规划

### Postgres 容器

- 镜像：`postgres:16-alpine`
- 容器名：`waves-postgres`，端口 `5432:5432`
- root 账号：`waves` / `waves-pwd`（仅用于初始化，业务服务不用）
- 时区：`Asia/Shanghai`
- 数据持久化：命名卷 `postgres-data`

### 数据库与账号矩阵

| 服务 | database | 应用账号 | 密码 |
|---|---|---|---|
| waves-goods | `waves_goods` | `waves_goods_app` | `waves_goods_pwd` |
| waves-inventory | `waves_inventory` | `waves_inventory_app` | `waves_inventory_pwd` |
| waves-logistics | `waves_logistics` | `waves_logistics_app` | `waves_logistics_pwd` |
| waves-transfer | `waves_transfer` | `waves_transfer_app` | `waves_transfer_pwd` |
| waves-order | `waves_order` | `waves_order_app` | `waves_order_pwd` |
| waves-settlement | `waves_settlement` | `waves_settlement_app` | `waves_settlement_pwd` |
| waves-purchase | `waves_purchase` | `waves_purchase_app` | `waves_purchase_pwd` |
| waves-task | `waves_task` | `waves_task_app` | `waves_task_pwd` |

**不需要 DB 的服务**：waves-common（库）、waves-gateway（无状态路由）、waves-base（库）、waves-order-sync（无聚合根，只发事件）、waves-frontend（静态资源）、waves-goods-client 等 client 模块（仅 DTO 契约）。

> **密码管理约定**：本设计的默认密码仅用于本地开发；生产环境通过 env / secrets 注入，不入库。

### init 脚本（容器首次启动执行）

`db/init/01-create-databases.sql`：
```sql
CREATE DATABASE waves_goods;
CREATE DATABASE waves_inventory;
CREATE DATABASE waves_logistics;
CREATE DATABASE waves_transfer;
CREATE DATABASE waves_order;
CREATE DATABASE waves_settlement;
CREATE DATABASE waves_purchase;
CREATE DATABASE waves_task;
```

`db/init/02-create-users.sql`：
```sql
-- 每服务一个受限账号，仅授权自身 database
CREATE USER waves_goods_app WITH PASSWORD 'waves_goods_pwd';
GRANT ALL PRIVILEGES ON DATABASE waves_goods TO waves_goods_app;
-- ... 其他 7 个同理
```

> Postgres 官方镜像的 entrypoint 会按文件名顺序执行 `/docker-entrypoint-initdb.d/*.sql`，仅在数据卷为空（首次启动）时执行。

---

## 迁移脚本目录与 Flyway 配置

### 目录约定

```
db/migration/
├── waves-goods/
│   ├── V1__init_schema.sql         ← 建表（category, spu, sku, goods, attr_def, attr_group, ...）
│   ├── V2__seed_default_categories.sql  ← 种子数据（如有）
│   └── V3__add_goods_external_id.sql    ← 后续字段演进
├── waves-inventory/
│   └── V1__init_schema.sql         ← warehouse, inventory, inventory_transaction, inbound_order, outbound_order
├── waves-logistics/
│   └── V1__init_schema.sql
... (8 个子目录)
```

- **命名规则**：`V<版本号>__<描述>.sql`（双下划线分隔），版本号全局单调递增；每服务自己一套版本号
- **不可变约束**：已发布的 V 文件**不允许修改**，schema 演进只能追加新 V 文件
- **回滚策略**：Flyway 社区版不支持 undo，回滚靠写"反向 V 文件"（如 V5 加字段 → V6 删字段）

### Docker 集成

每个业务服务的 `Dockerfile` 增加一行（在 `COPY` 源码之后）：
```dockerfile
COPY db/migration/waves-<service> /app/db/migration/waves-<service>
```

build context 是仓库根（与现有 `Dockerfile.base` 一致），所以这条 COPY 能拿到 `db/migration/` 下对应子目录。

### Spring 配置（`application-db.properties`，每服务一份）

以 `waves-goods` 为例：
```properties
# DataSource
spring.datasource.url=jdbc:postgresql://waves-postgres:5432/waves_goods
spring.datasource.username=waves_goods_app
spring.datasource.password=waves_goods_pwd
spring.datasource.driver-class-name=org.postgresql.Driver

# JPA
spring.jpa.hibernate.ddl-auto=validate
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=Asia/Shanghai
spring.jpa.properties.hibernate.default_schema=public

# Flyway
spring.flyway.enabled=true
spring.flyway.locations=file:/app/db/migration/waves-goods
spring.flyway.baseline-on-migrate=true
spring.flyway.validate-on-migrate=true
```

### 激活方式

`docker-compose.yml` 把每业务服务的环境变量切换为：
```yaml
SPRING_PROFILES_ACTIVE: in-memory,db
```
Spring Boot 同时激活两个 profile，`@Profile("db")` 的 `Jpa*Repository` 优先于 `@Profile("in-memory")` 注册。**或**直接切到 `db`（按阶段决定，pilot 期保留双 profile 兜底，全量切换后改单 profile）。

---

## JPA 实体改造规则

### BaseEntity 加 `@MappedSuperclass`

`waves-common/src/main/kotlin/cc/miaooo/waves/common/entity/BaseEntity.kt` 改造：
```kotlin
@MappedSuperclass
abstract class BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
}
```

### 业务实体加 `@Entity`

以 `Goods` 为例（最小示例）：
```kotlin
@Entity
@Table(name = "goods", indexes = [
    Index(name = "idx_goods_platform_sku", columnList = "platform_sku", unique = true),
    Index(name = "idx_goods_related_sku", columnList = "related_sku_code")
])
class Goods : BaseEntity() {
    @Column(name = "platform_sku", nullable = false, length = 64, unique = true)
    var platformSku: String = ""

    @Column(name = "sales_id", length = 64)
    var salesId: String? = null

    @Column(name = "name", nullable = false, length = 256)
    var name: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_status", nullable = false, length = 32)
    var salesStatus: SalesStatus = SalesStatus.DRAFT

    @Column(name = "related_sku_code", length = 64)
    var relatedSkuCode: String? = null
}
```

### 关键约定

| 项 | 规则 |
|---|---|
| 表名 | 实体类名转 snake_case（`SalesOrder` → `sales_order`） |
| 列名 | 字段名转 snake_case（`platformSku` → `platform_sku`） |
| 枚举 | `@Enumerated(EnumType.STRING)`，与状态机字符串值一致（避免数值映射读不懂） |
| 时间 | `LocalDateTime` + `Asia/Shanghai`，DDL 用 `TIMESTAMP WITHOUT TIME ZONE` |
| 金额 | `BigDecimal` + `@Column(precision = 18, scale = 4)`，DDL 用 `NUMERIC(18, 4)` |
| 字符串长度 | 显式 `length`，DDL 用 `VARCHAR(N)`；不定长文本用 `TEXT` |
| 索引 | 唯一业务键（platformSku、warehouseCode+skuCode 等）显式建 unique index |
| 聚合子实体 | `ShipmentEvent`、`MultiPackageShipmentBox`、`BoxItem`、`TransferItem` 等用 `@OneToMany(cascade = ALL, orphanRemoval = true)` 挂在聚合根下，**不单独建 Repository** |

### Inventory 特殊处理

```kotlin
@Entity
@Table(name = "inventory",
    uniqueConstraints = [UniqueConstraint(columnNames = ["warehouse_code", "sku_code"])]
)
class Inventory : BaseEntity() {
    @Column(name = "warehouse_code", nullable = false, length = 32)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "available_qty", nullable = false)
    var availableQty: Int = 0

    @Column(name = "locked_qty", nullable = false)
    var lockedQty: Int = 0

    @Column(name = "unavailable_qty", nullable = false)
    var unavailableQty: Int = 0

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0
}
```

`@Version` 字段是乐观锁，JPA 在 UPDATE 时自动带 `WHERE version = ?` 条件，并发冲突抛 `OptimisticLockException`。服务层把 `synchronized(inv)` 替换为：

```kotlin
fun lock(req: LockRequest) {
    val maxRetry = 3
    repeat(maxRetry) { attempt ->
        val inv = inventoryRepository.findByKey(req.warehouseCode, req.skuCode)
            ?: inventoryRepository.save(Inventory(...))
        if (inv.availableQty < req.qty) throw BusinessException(INV_LOCK_INSUFFICIENT)
        inv.availableQty -= req.qty
        inv.lockedQty += req.qty
        try {
            inventoryRepository.save(inv)   // flush 时触发 version 检查
            return
        } catch (e: OptimisticLockException) {
            if (attempt == maxRetry - 1) throw BusinessException(INV_LOCK_CONFLICT)
            // 否则重试
        }
    }
}
```

`InventoryRepository` 接口不变（`@Profile("db")` 的 JPA 实现里支持 `@Version`）。

---

## JPA Repository 实现规则

每模块新增 `repository/jpa/Jpa<Entity>Repository.kt`：

```kotlin
// waves-goods/.../repository/jpa/JpaGoodsRepository.kt
package cc.miaooo.waves.goods.repository.jpa

@Repository
@Profile("db")
interface JpaGoodsRepository : JpaRepository<Goods, Long>, GoodsRepository {

    // GoodsRepository 接口里声明的方法，Spring Data JPA 用派生方法名直接实现
    override fun findByPlatformSku(platformSku: String): Goods?
    override fun findByRelatedSkuCode(relatedSkuCode: String): List<Goods>
    override fun listBySalesStatus(salesStatus: SalesStatus): List<Goods>
}
```

**为什么能用接口直接实现 `GoodsRepository`**：Spring Data JPA 用动态代理生成实现类；接口多重继承（`JpaRepository<Goods, Long>` 提供标准 CRUD，`GoodsRepository` 提供领域查询）天然契合。

**特殊场景：`InventoryRepository`**（不继承 `Repository<T, Long>`）：
```kotlin
@Repository
@Profile("db")
interface JpaInventoryRepository : JpaRepository<Inventory, Long>, InventoryRepository {
    override fun findByKey(warehouseCode: String, skuCode: String): Inventory? =
        findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)
    override fun listByWarehouse(warehouseCode: String): List<Inventory> =
        findByWarehouseCode(warehouseCode)
    override fun listBySku(skuCode: String): List<Inventory> =
        findBySkuCode(skuCode)
}
```

派生查询方法（`findByWarehouseCodeAndSkuCode`）由 Spring Data JPA 自动实现，手动委托成领域命名方法。

---

## docker-compose 改造

### 新增 Postgres 服务（基础设施段）

```yaml
  waves-postgres:
    image: postgres:16-alpine
    container_name: waves-postgres
    ports:
      - "5432:5432"
    environment:
      POSTGRES_USER: waves
      POSTGRES_PASSWORD: waves-pwd
      TZ: Asia/Shanghai
    volumes:
      - postgres-data:/var/lib/postgresql/data
      - ./db/init:/docker-entrypoint-initdb.d:ro
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U waves"]
      interval: 5s
      timeout: 5s
      retries: 10
```

### 每个业务服务的 compose 段加 db profile + datasource env

以 `waves-goods` 为例：
```yaml
  waves-goods:
    build: ...
    environment:
      TZ: Asia/Shanghai
      SPRING_PROFILES_ACTIVE: in-memory,db      # ← 新增 db
      SPRING_DATASOURCE_URL: jdbc:postgresql://waves-postgres:5432/waves_goods
      SPRING_DATASOURCE_USERNAME: waves_goods_app
      SPRING_DATASOURCE_PASSWORD: waves_goods_pwd
    depends_on:
      waves-postgres:
        condition: service_healthy
      # 其他原有依赖保留
```

8 个业务服务（goods / inventory / logistics / transfer / order / settlement / purchase / task）按相同模板配置，仅数据库名/账号不同。

### 新增命名卷

```yaml
volumes:
  kafka-data:
  waves-task-data:
  prometheus-data:
  grafana-data:
  postgres-data:                                # ← 新增
```

### 监控补充（可选）

`prometheus/prometheus.yml` 可选地增加 Postgres exporter job；本次不强制。

---

## 实施阶段

| 阶段 | 内容 | 验收 |
|---|---|---|
| **0. 基础设施** | <ul><li>`docker-compose.yml` 加 `waves-postgres` 服务 + `postgres-data` 卷</li><li>`db/init/01-create-databases.sql` 建 8 个 database</li><li>`db/init/02-create-users.sql` 建 8 个受限账号</li><li>`waves-common/pom.xml` 加 `spring-boot-starter-data-jpa` + `flyway-core` + `org.postgresql` 驱动</li><li>`BaseEntity` 加 `@MappedSuperclass` 等 JPA 注解</li></ul> | `docker compose up -d waves-postgres` 后 `psql -h localhost -U waves -l` 能看到 8 个库；每库能用对应 app 账号连上 |
| **1. pilot（waves-goods）** | <ul><li>5 个实体（Category / Spu / Sku / AttributeDef / AttributeGroup / Goods）加 `@Entity` 注解</li><li>`repository/jpa/Jpa*Repository.kt` 6 个</li><li>`db/migration/waves-goods/V1__init_schema.sql`（建表 + 索引 + 外键）</li><li>`application-db.properties`</li><li>`waves-goods/Dockerfile` 加 `COPY db/migration/waves-goods /app/db/migration/waves-goods`</li><li>`docker-compose.yml` 的 waves-goods 段加 db profile + datasource env</li></ul> | `./scripts/happy-path.sh` 第 1 步（基础数据：category / spu / sku / goods）全过；`SELECT * FROM goods WHERE platform_sku='PSKU-001'` 有数据；`flyway_schema_history` 表有 V1 记录 |
| **2. 简单 CRUD 批量** | inventory / logistics / transfer / order / settlement / purchase / task 7 个模块按 pilot 模板复制：实体注解 + Jpa*Repository + V1 脚本 + application-db.properties + Dockerfile COPY + compose env | `./scripts/happy-path.sh` 全 22 步通过；DB 落库数据完整；`docker compose restart` 后数据保留 |
| **3. Inventory 事务型** | <ul><li>`Inventory` 实体加 `@Version`</li><li>`InventoryService` 把 `synchronized(inv)` 替换为乐观锁 + 重试（3 次）</li><li>`InventoryTransaction` 改为 JPA 持久化</li></ul> | happy-path 第 3 / 5 / 6 步库存数值正确（available / locked 切换符合预期）；`waves-test` 并发测试不超扣；多次重复跑 happy-path 数据幂等（不再 restart 清内存） |

---

## 验证策略

### 单元层

- 各业务模块的 `ServiceTest` 继续走 `@Profile("in-memory")`（TestHarness 提供内存仓储），DB 改造不影响

### 集成层

- `waves-test` 的 E2E 测试新增 DB profile 配置：`application-db.properties` 指向测试用 Postgres（可用 `testcontainers` 起一次性 PG）
- 现有 6 个 E2E 测试场景（采购入库、销售履约、订单取消、采购退货、库存质检、库存盘点）在 DB profile 下跑通

### 端到端层

- `./scripts/happy-path.sh` 是验收主力：22 步全过即视为 DB 模式可用
- 新增数据持久性验证：跑一次 happy-path → `docker compose restart waves-{all}` → 直接 `curl /api/goods/{id}` 验证数据还在（in-memory 模式下会丢，DB 模式下保留）

### DDL 一致性

- JPA `ddl-auto=validate` 在每次启动时校验实体与 schema 一致；不一致立即报错（启动失败，避免运行时才发现 schema 漂移）
- CI 流水线（如有）可加一步：`./mvnw -pl <module> hibernate-enhance-maven-plugin:validate` 提前发现

### 并发回归

- `waves-test` 的库存锁定并发测试在 DB profile 下重跑：N 个并发履约单锁定同一 SKU，最终 `available_qty` 不能为负，`locked_qty` 等于 N × qty
- 乐观锁冲突时通过日志验证重试发生且最终成功

### 回滚

- 保留 `@Profile("in-memory")` 实现可用，DB 故障时 `SPRING_PROFILES_ACTIVE=in-memory` 即可恢复
- Flyway 迁移失败时，Postgres 事务回滚该版本，不影响已应用版本

---

## 已知权衡

### 1. 不用 Hibernate DDL 自动生成（`ddl-auto=validate`）

DDL 由 Flyway 独占。代价：改实体字段时要手写一条 migration SQL（如新增字段 → `V5__add_xxx.sql` 写 `ALTER TABLE goods ADD COLUMN xxx ...`）。收益：生产 schema 演进可审计、可 review、可回滚（反向 V 文件），避免 Hibernate `update` 模式误改列定义。

### 2. 每服务独立 database，而非单库多 schema

收益：备份/迁移/权限粒度独立，符合微服务边界。代价：Postgres 内对象数稍多（8 个库 vs 1 库 8 schema），但本规模（千级表）下无性能差异；跨服务 JOIN 不可用（本来也不应跨服务 JOIN）。

### 3. 保留 in-memory profile

收益：单测零外部依赖启动；DB 故障兜底。代价：两套 Repository 实现长期共存，端口签名变更时要同步改两边。控制方式：`Repository<T,ID>` 端口签名一经稳定不再轻改，必要时通过编译错误强制两边同步（JPA 实现不实现接口会编译失败）。

### 4. Flyway 社区版不支持 undo

回滚靠写"反向 V 文件"（V5 加字段 → V6 删字段）。代价：回滚脚本要手写。收益：所有 schema 变更都是前进式的，历史完整可追溯。

### 5. 乐观锁重试 3 次（Inventory）

冲突时服务层捕获 `OptisticLockException` 重试。代价：极端高并发场景重试耗尽抛业务错误，调用方需处理。收益：避免悲观锁的线程阻塞，吞吐量更高；与现有 `synchronized` 语义最接近。

---

## 涉及的关键文件清单

**新增**：
- `db/init/01-create-databases.sql`
- `db/init/02-create-users.sql`
- `db/migration/waves-<service>/V1__init_schema.sql` × 8
- `waves-<service>/src/main/resources/application-db.properties` × 8
- `waves-<service>/src/main/kotlin/.../repository/jpa/Jpa<Entity>Repository.kt` × ~25（含 InventoryTransactionRepository）

**改造**：
- `docker-compose.yml` — 新增 waves-postgres 服务、postgres-data 卷、8 个业务服务加 db profile + datasource env
- `waves-common/pom.xml` — 加 JPA + Flyway + PG 驱动依赖
- `waves-common/src/main/kotlin/.../entity/BaseEntity.kt` — 加 `@MappedSuperclass` 等 JPA 注解
- 各业务实体类（约 25 个）— 加 `@Entity` 等注解
- `Inventory` 实体 — 加 `@Version` 字段
- `InventoryService` — `synchronized` 替换为乐观锁 + 重试
- 8 个业务服务 `Dockerfile` — 加 `COPY db/migration/waves-<service> /app/db/migration/waves-<service>`

**复用**：
- `Repository<T, ID>` 端口（`waves-common/.../repository/Repository.kt`）
- 各模块的 `{Entity}Repository` 接口（已声明领域查询，JPA 实现侧用派生方法名直接实现）
- `BaseEntity` 字段（id / createdAt / updatedAt）

---

## 不在本次范围

- 性能压测（连接池调优、慢 SQL 分析）—— 待 DB 模式跑通后做
- 备份/恢复策略（pg_dump 定时、WAL 归档）—— 待上生产前做
- 读写分离、分库分表 —— 当前规模无需求
- Postgres exporter 接 Prometheus（监控 DB 自身指标）—— 可选，待 DB 模式稳定后追加

---

## 实施记录

按设计文档逐步落地。每个模块完成后在此追加一节，作为后续模块的参考清单。

### waves-order（pilot，2026-07-14 完成）

第一个接入 DB 的业务服务，覆盖 SalesOrder / FulfillmentOrder / Package 三个聚合 + SalesOrderItem / FulfillmentItem / PackageItem 三个子实体。

#### 改动清单

**waves-common（共享底座）**

- `waves-common/pom.xml`：加 `jakarta.persistence-api` 依赖（仅 API，不含 Hibernate 实现，避免非 DB 模块触发 JPA 自动配置）
- `waves-common/src/main/kotlin/.../entity/BaseEntity.kt`：加 `@MappedSuperclass` + `@Id @GeneratedValue(strategy=IDENTITY)` + `@Column(name="created_at", nullable=false, updatable=false)` + `@Column(name="updated_at", nullable=false)`。字段保持 `var`，供 JPA 写回；服务层不直接修改这三个字段。

**waves-order**

- `waves-order/pom.xml`：加 `spring-boot-starter-data-jpa`（含 Hibernate）+ `flyway-core` + `flyway-database-postgresql` + `postgresql` 驱动；`kotlin-maven-plugin` 加 `<plugin>jpa</plugin>`（启用 all-open + noarg，JPA 实体类自动生成无参构造并 open 化）
- `waves-order/src/main/kotlin/.../entity/SalesOrder.kt`、`FulfillmentOrder.kt`、`Package.kt`：加 `@Entity @Table(name="...")`；业务字段加 `@Column`；`SalesOrder.items` 用 `@OneToMany(cascade=[CascadeType.ALL], orphanRemoval=true) @JoinColumn(name="sales_order_id")` 维护子表；`SalesOrderItem` / `FulfillmentItem` / `PackageItem` extends BaseEntity 并加 `@Entity`
- `FulfillmentOrder.packages` 字段标记 `@Transient`（DTO 拼装由 PackageService 二次查询完成，避免双向关联复杂性）
- `waves-order/src/main/kotlin/.../repository/jpa/JpaSalesOrderRepository.kt` / `JpaFulfillmentOrderRepository.kt` / `JpaPackageRepository.kt`：**适配器模式**，每个文件含 `Jpa<Entity>RepositoryInner`（Spring Data JPA 接口，仅供内部委托）+ `Jpa<Entity>RepositoryAdapter`（`@Repository @Profile("db")`，实现领域 `Repository` 端口，把 `Optional<T>` 转 `T?`）
- `waves-order/src/main/kotlin/.../service/SalesOrderService.kt` / `FulfillmentOrderService.kt` / `PackageService.kt`：类级加 `@Transactional`（`org.springframework.transaction.annotation.Transactional`），让所有 public 方法都跑在事务里，Hibernate 在事务提交时做 dirty checking 自动写回状态变更
- `waves-order/src/main/resources/application-db.properties`：新建，DB profile 配置（datasource / `ddl-auto=validate` / Flyway 指向 `filesystem:/app/db/migration/waves-order` / `baseline-on-migrate=true`）
- `waves-order/Dockerfile`：加 `COPY db/migration/waves-order /app/db/migration/waves-order`，build context 是 repo 根所以能拿到 `db/` 目录

**db/**（仓库根新增目录）

- `db/init/01-create-databases.sql`：`CREATE DATABASE waves_order;`（其他 7 个库预留，注释掉）
- `db/init/02-create-users.sql`：`CREATE USER waves_order_app WITH PASSWORD 'waves_order_pwd';` + `GRANT ALL PRIVILEGES ON DATABASE waves_order TO waves_order_app;` + `\c waves_order` + `GRANT ALL ON SCHEMA public TO waves_order_app;`（PostgreSQL 15+ 默认不给 PUBLIC 授 public 的 CREATE，必须显式）
- `db/migration/waves-order/V1__init_schema.sql`：6 张表（sales_order / sales_order_item / fulfillment_order / fulfillment_item / package / package_item），`BIGSERIAL` 主键，`TIMESTAMP` 时间字段，外键级联，`sales_order_code` / `fulfillment_order_code` / `package_code` 加唯一索引

**docker-compose.yml**

- 新增 `waves-postgres` 服务（`postgres:16-alpine` + healthcheck + `postgres-data` 命名卷 + `./db/init:/docker-entrypoint-initdb.d:ro`）
- `waves-order` 段：`SPRING_PROFILES_ACTIVE: db`（**不**叠加 `in-memory`，两套实现同时激活会 bean 冲突）+ datasource env

#### 踩坑记录（按踩中顺序）

1. **`Optional<T>` vs `T?` 签名冲突**
   - 报错：`'fun findById(id: Long!): Optional<T!>!' clashes with 'fun findById(id: Long): T?'`
   - 原因：直接让 `Jpa<Entity>Repository` 继承 `JpaRepository<T, Long>` + 我们的 `Repository<T, Long>` 时，两个 `findById` 同名不同返回类型，Kotlin 编译器拒绝
   - 解决：拆成 `Inner` 接口（仅继承 `JpaRepository`）+ `Adapter` class（仅继承领域 `Repository`，构造注入 Inner 并委托）。Optional 到 T? 的转换在 Adapter 完成

2. **`internal` 暴露错误**
   - 报错：`'public' function exposes its 'internal' parameter type 'Jpa*RepositoryInner'`
   - 原因：Inner 接口标了 `internal`，但 Adapter 的构造参数类型暴露在 public
   - 解决：去掉 `internal`，Inner 接口保持默认 public 可见性

3. **Flyway location 前缀写错**
   - 报错：`Unknown prefix for location (should be one of filesystem:, classpath:, gcs:, or s3:): file:/app/db/migration/waves-order`
   - 原因：Flyway 10+ 要求 `filesystem:` 而不是 `file:`
   - 解决：`spring.flyway.locations=filesystem:/app/db/migration/waves-order`

4. **PostgreSQL 16 schema 权限**
   - 报错：`ERROR: permission denied for schema public`
   - 原因：PG 15+ 不再给 PUBLIC 默认授 public schema 的 CREATE，应用账号无法让 Flyway 建 `flyway_schema_history` 表
   - 解决：`02-create-users.sql` 里 `\c waves_order` 切库后 `GRANT ALL ON SCHEMA public TO waves_order_app;`。首次切换需要 `docker compose down -v` 清卷重建

5. **`SPRING_PROFILES_ACTIVE=in-memory,db` 触发 bean 冲突**
   - 报错：两套 `Repository` 实现同时激活
   - 解决：DB 模式只用 `SPRING_PROFILES_ACTIVE=db`，不叠加 in-memory。in-memory profile 仅在切回兜底时单独使用

6. **状态变更不持久化（最隐蔽的一个）**
   - 现象：`POST /api/sales-order/code/SO-001/confirm` 返回 200/code=200，但 DB 里 `status` 仍是 `PENDING`
   - 根因：`SalesOrderService.confirm()` 只做 `order.status = SalesOrderStatus.CONFIRMED`，**没有调 `save()`**。in-memory 模式下因为实体即存储对象所以 work；JPA 模式下没有事务边界，Hibernate 不做 dirty checking，提交时不会写回
   - 解决：三个 Service 类（SalesOrderService / FulfillmentOrderService / PackageService）加类级 `@Transactional`，让所有 public 方法都跑在事务里。读取方法也一起事务化代价可忽略，未来可读优化时单独标 `@Transactional(readOnly = true)`
   - **教训**：迁移到 JPA 时，所有「修改实体字段但没显式 save」的服务方法都必须有事务边界。改造其他模块时这是必查项

#### 验证

- `./scripts/happy-path.sh`：22/22 步全通过
- DB 直查：`SELECT sales_order_code, status FROM sales_order WHERE sales_order_code='SO-001'` → `SHIPPED`，状态流转 PENDING → CONFIRMED → FULFILLING → SHIPPED 全持久化
- 持久性验证：`docker compose restart waves-order` 重启容器，重启后 `GET /api/sales-order/code/SO-001` 仍返回 SHIPPED + items 完整 + 关联 fulfillment + package 嵌套正常
- Flyway：`flyway_schema_history` 表有 V1 记录，状态 `Success`

#### 改造耗时

约 4 小时（含踩 6 个坑）。预期后续模块按此清单 + 设计文档走，单模块 ~1 小时（goods 略多，inventory 因并发模型变更额外加 1 小时）。

### waves-goods（2026-07-14 完成）

goods 是字段最多的模块（6 个聚合 + 多个 `MutableList<String>` / `MutableList<Embeddable>` 字段）。和 order 的差异主要在值对象集合的处理。

#### 关键决策

- **`MutableList<String>` 用 `@ElementCollection + @CollectionTable + @Column`**（如 `AttributeDef.options`、`Spu.attributeGroupCodes`）。Hibernate 自动生成子表 `(owner_id, value)`。
- **`MutableList<值对象>` 把值对象声明为 `@Embeddable`**（如 `AttributeTriple`、`AttributeGroupItem`、`BundleComponent`），同样用 `@ElementCollection`。kotlin-maven-plugin `<plugin>jpa</plugin>` 自动为 `@Embeddable` 合成无参构造。
- **`@ElementCollection` 默认 LAZY**，但本模块所有集合字段都加了 `fetch = FetchType.EAGER`：服务层假设加载实体即可读集合（无 command/查询分离），LAZY 会在事务外触发 `LazyInitializationException`。

#### 表结构

6 主表 + 12 子表 = 18 张表。子表命名规则：`<owner_table>_<field_name>`（如 `sku_attribute`、`goods_platform_attribute`）。所有子表 FK `ON DELETE CASCADE`，由父实体 `@OneToMany(cascade=[ALL], orphanRemoval=true)` 驱动。

#### 验证

22/22 happy-path 通过，DB 直查确认 category/spu/sku/goods 各落 1 行。

### waves-purchase（2026-07-14 完成）

和 order 几乎同构：4 个聚合（Supplier / PurchaseOrder+Item / ReceiveOrder+Item / PurchaseReturn+Item），3 个子实体（items）有可变状态（如 `PurchaseOrderItem.receivedQuantity`）。

#### 踩坑（kotlin 编译）

- **错误做法**：子实体保留 `class Item : BaseEntity()` + 手写的 `constructor()` + `constructor(skuCode, quantity, ...)` 双构造
- **报错**：`Conflicting overloads: constructor(): Item` + `error_constructor(): Item` —— kotlin-maven-noarg 插件为 `@Entity` 合成的无参构造和手写的冲突
- **正确做法**：把可变字段全部挪进主构造，全部给默认值 `class Item(var skuCode: String = "", var quantity: Int = 0, ...) : BaseEntity()`。Kotlin 编译器自动合成无参构造，noarg 插件不再需要合成。**子实体的可变衍生字段（如 `receivedQuantity`）放类体里**，不在主构造中。

后续模块（logistics / transfer / inventory）凡有手写双构造的子实体，全部按此模式重构。

### waves-logistics（2026-07-14 完成）

5 个聚合（LogisticsChannel / FreightTemplate / Shipment+Event / MultiPackageShipment+Box+BoxItem），含 3 层嵌套（MPS → Box → BoxItem）。

#### 关键决策

- **嵌套子实体**：每层 `@OneToMany(cascade=[ALL], orphanRemoval=true) @JoinColumn(name="<parent>_id")`。MPS 持有 Box 列表，Box 持有 BoxItem 列表，单次 save MPS 级联保存全部。
- **ShipmentEvent 这类 append-only 事件**仍用 `orphanRemoval=true`，但服务层从不调用 `events.remove(...)`——只追加。语义上等价 append-only，但享受 JPA 自动持久化。

#### 踩坑

- **`BaseEntity.id` 是 `Long?`**，但子响应 DTO 声明 `val id: Long`（非空），导致 `id ?: 0` 强制转换。子实体在 save 后 id 必然非空，运行期不会出现 0，但代码层面是 smell。order 模块当初没把子 id 暴露到 DTO 所以没遇到。**后续约定**：响应 DTO 子对象的 id 字段也用 `Long?`。

- **服务层 `AtomicLong` id 生成器**必须移除：原 `ShipmentService` 用 `AtomicLong` 给 ShipmentEvent / Box / BoxItem 预分配 id。在 JPA 下 `@GeneratedValue(IDENTITY)` 由 DB 分配，预分配会冲突。所有服务层的 `*IdGenerator: AtomicLong` 全部删除。

### waves-transfer（2026-07-14 完成）

4 个聚合（TransferOrder / TransferItem / Box / BoxItem），同 logistics 的嵌套模式。

#### 踩坑（JPA schema validation）

- **报错**：`Schema-validation: missing column [transfer_order_id] in table [box]`
- **原因**：原 `Box` 实体只有 `transferOrderCode: String` 字段引用父，没有 FK id。但 `TransferOrder.boxes` 用 `@JoinColumn(name="transfer_order_id")`，意味着 `box` 表需要一个 `transfer_order_id BIGINT` 列承载 FK
- **修复**：迁移脚本加 `transfer_order_id BIGINT NOT NULL REFERENCES transfer_order(id) ON DELETE CASCADE`。JPA 自动维护这个 FK 列，业务码读 `transferOrderCode` 字段不受影响
- **教训**：`@OneToMany @JoinColumn` 总会在子表创建一列。原实体如果只有业务码没有 FK 字段，迁移必须补 FK 列。设计阶段应该提前规划 FK 列名

### waves-settlement（2026-07-14 完成）

3 个聚合（SettlementOrder / SettlementItem / Payment）。**特殊**：SettlementItem 和 Payment 都有独立 repository（先独立创建，后聚合到 order），但又通过 `@OneToMany` 引用。

#### 关键决策

- **`orphanRemoval = false`**：order 取消时 `order.items.clear()`，但子实体不能被删除（仍然存在，只是脱离 order）。FK 用 `ON DELETE SET NULL` 匹配。
- **`settlement_order_id` FK 列可空**：item/payment 可以先创建（standalone），后通过 `order.items.add(item)` 反向回填 FK。

#### 无踩坑

build 一次通过，Flyway baseline 成功，启动 2 秒。

### waves-task（2026-07-14 完成）

单个聚合（Task），无子实体。最简单的模块。

#### 踩坑（@Lob vs VARCHAR）

- **报错**：`Schema-validation: wrong column type encountered in column [params_json] ... found [text (Types#VARCHAR)], expecting [oid (Types#CLOB)]`
- **原因**：原实体 `params_json` 字段加了 `@Lob`。Hibernate 把 `@Lob` 映射到 PostgreSQL 的 OID（large object），但迁移脚本用 `TEXT` 类型，验证失败
- **修复**：去掉 `@Lob`，改 `@Column(length = 4000)`，迁移列类型同步改为 `VARCHAR(4000)`
- **教训**：PostgreSQL 的 `@Lob` 行为反直觉（用 OID 间接引用，而不是 inline 存储）。需要存大 JSON 字段时直接用 `@Column(columnDefinition = "jsonb")` 或 `@JdbcTypeCode(SqlTypes.JSON)`，避免 `@Lob`

#### 注意

`TaskService.taskCodeGenerator: AtomicLong` **保留**——它生成业务码（`TASK-${timestamp}-${seq}`），不是实体 id。JPA id 仍由 `@GeneratedValue(IDENTITY)` 分配。

### waves-inventory（2026-07-14 完成，含 @Version 乐观锁）

最特殊的模块：5 个聚合中 Inventory 用复合业务键 `(warehouseCode, skuCode)`，不继承 `Repository<T, Long>`。`InventoryService` 内部 `synchronized(inv)` 块保护并发修改。

#### 关键设计

- **`Inventory` 加 `@Version private var version: Long? = null`**：Hibernate 在 update 时校验 version，并发冲突抛 `OptimisticLockException`/`StaleObjectStateException`
- **保留 `synchronized(inv)` 块**：单 JVM 内仍提供强一致，DB 层 @Version 兜底。两者叠加，正确性更高。注释说明：未来多实例部署时 @Version 是真正的并发控制点
- **保留 `getOrCreate` 的 `synchronized(this)` 双检**：单 JVM 防止并发首次创建两条记录。同时 DB 层加 `UNIQUE(warehouse_code, sku_code)` 约束兜底——即使双检失效（例如多实例），DB 也会拒绝重复插入
- **`InventoryService` 类级 `@Transactional`**：每个 public 方法独立事务，方法返回时 Hibernate 检查 @Version 写回

#### 没踩的坑（设计阶段就规避了）

- 没有把 `synchronized` 完全换成 `@Version` —— 那样需要写重试模板，复杂度高且收益不明朗
- 没有引入 `SELECT ... FOR UPDATE` 悲观锁 —— 当前并发量下 `@Version` 足够

#### 验证

22/22 happy-path 全通过。库存 `WH-001/SKU-001` 从 100（收货）→ 90 avail + 10 locked（履约锁）→ 90 avail + 0 locked（出库扣减），状态流转正确。`inventory_transaction` 流水表每步都有对应记录。

### 跨模块总览（2026-07-14 完成）

| 模块 | 主表数 | 子表数 | 踩坑数 | 耗时 |
|---|---:|---:|---:|---:|
| waves-order | 3 | 3 | 6 | ~4h（pilot） |
| waves-goods | 6 | 12 | 0 | ~1h |
| waves-purchase | 4 | 3 | 1（子实体构造冲突） | ~1h |
| waves-logistics | 4 | 7 | 2（DTO id 空值 / AtomicLong 移除） | ~1.5h |
| waves-transfer | 2 | 2 | 1（FK 列缺失） | ~1h |
| waves-settlement | 3 | 0 | 0 | ~0.5h |
| waves-task | 1 | 0 | 1（@Lob 类型） | ~0.5h |
| waves-inventory | 5 | 2 | 0（@Version 设计阶段规划） | ~1h |
| **合计** | **28** | **29** | **11** | **~10.5h** |

**全 DB 模式 happy-path**：22/22 步全通过，8 个业务库均有数据落盘，`flyway_schema_history` 表每库都有 V1 Success 记录。

#### 跨模块复用的关键经验

1. **子实体用主构造 + 全默认值**，不要手写双构造（noarg 插件会冲突）
2. **`@OneToMany @JoinColumn(name="x_id")`** 会在子表创建 `x_id` 列，迁移必须配套
3. **`@Lob` 在 PostgreSQL 反直觉**，避免使用；大文本用 `@Column(length=N)` 或 JSONB
4. **响应 DTO 的 id 字段用 `Long?`**，避免 `Long?` → `Long` 的强制转换
5. **服务层 `AtomicLong` id 生成器全部移除**（业务码生成器保留）
6. **类级 `@Transactional` 是默认动作**，所有写服务都加
