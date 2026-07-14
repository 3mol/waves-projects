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

- 实际写代码（实体注解、Jpa*Repository、SQL 脚本、Dockerfile 修改、compose 修改）—— 按本文档分阶段实施
- 性能压测（连接池调优、慢 SQL 分析）—— 待 DB 模式跑通后做
- 备份/恢复策略（pg_dump 定时、WAL 归档）—— 待上生产前做
- 读写分离、分库分表 —— 当前规模无需求
- Postgres exporter 接 Prometheus（监控 DB 自身指标）—— 可选，待 DB 模式稳定后追加
