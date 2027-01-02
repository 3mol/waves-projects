---
trigger: model_decision
description: 设计或修改后端业务域代码、错误码、Repository/JPA/Flyway 持久化、Kafka 领域事件、API Gateway YAML 路由、模块化单体或任务导入导出框架时参考。
---

# 后端架构、持久化、事件与专项域规则

## 1. 错误码、响应解包与异常处理

- 所有 HTTP API 返回 `ResponseDto<T>`（分页为 `PageResponse`）；Feign 调用统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义。
- `GlobalExceptionHandler` 自动配置已下沉 `waves-common`，业务服务无需重复定义。
- `BusinessException` 错误码按域分区：`1xxx` 商品、`2xxx` 订单/履约/包裹、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`9001` 并发冲突。

## 2. Repository 端口、持久化与模块化单体（`in-memory` / `db`）

- 持久化走 `Repository<T, ID>` 端口，按 Spring Profile 切换 `InMemory*Repository` 与 `repository/jpa/` 实现。
- **`db` profile 共 7 个独立 database**：`waves_auth`、`waves_base`、`waves_trade`、`waves_supply_chain`、`waves_connector`、`waves_stats`、`waves_task`（建库脚本在 `db/init/`，迁移脚本在 `db/migration/<domain>/V*.sql`，统一 `ddl-auto=validate`）。
- **薄壳模块化单体**：
  - `waves-trade` 聚合嵌套子模块 `waves-trade/goods` + `waves-trade/order`，primary Flyway 跑 `db/migration/waves-goods`（`flyway_goods_schema_history`），策略跑 `db/migration/waves-order`（`flyway_order_schema_history`）。
  - `waves-supply-chain` 聚合嵌套子模块 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`，primary 跑 `db/migration/waves-inventory`（`flyway_inventory_schema_history`），策略跑其余 4 域各自历史表。
  - 各领域库 `build.gradle.kts` 在 `jar` 任务中排除 `application*.properties`/`yml`，确保启动壳拥有单一配置源。
  - `@EntityScan` 与 `@EnableJpaRepositories` 放在 `@Profile("db")` 配置类中，保证 `in-memory` 不实例化 JPA Repository。
- **特殊约定**：`InventoryRepository` 按语义键 `(warehouseCode, skuCode)` 存取，不继承 `Repository<T, Long>`；`AggregateLockRegistry` 在 `inventory` 与 `transfer` 中已区分 Bean 名。
- **PostgreSQL + Hibernate 6 JPQL 字符串筛选约定**：
  - 禁止在 `@Query` 中写 `(:keyword IS NULL OR ... LIKE CONCAT('%', :keyword, '%'))` 等可空 `String?` 参数参与 `LIKE` / `CONCAT` / `LOWER` / `UPPER` 的写法（PostgreSQL 会将未定型 `null` 推断为 `bytea`，触发 `ERROR: operator does not exist: text ~~ bytea`）。
  - 统一改用非空 `String` 参数 + `:param = ''` 空串哨兵，并在 `Jpa*RepositoryAdapter` 中通过 `param?.trim().orEmpty()`（按需 `.lowercase()` / `.uppercase()`）归一化，示例参见 `JpaMediaAssetRepository` 与 `JpaSourcingRepositories`；新增此类查询必须配单测校验 `@Query` 哨兵与空参归一化。

## 3. Kafka 领域事件与 DLT 多消费组归档

- 业务代码只注入 `EventPublisher`（禁止直接注入 `KafkaTemplate`）。
- `waves-eventing` 的 `DltArchiveProperties` 支持 `allowed-consumer-groups` 白名单：
  - `waves-trade`: `waves-goods,waves-order`
  - `waves-supply-chain`: `waves-inventory,waves-transfer,waves-settlement`
  - `waves-connector`: 消费组统一为 `waves-connector`

## 4. API Gateway 路由语义

- 路由权威出处：`waves-gateway/src/main/resources/application.yml`（本地）与 `application-docker.yml`（容器）。
- 商品与订单业务路由指向 `waves-trade`（`localhost:8094` / `waves-trade:8080`）；库存/采购/调拨/物流/结算路由指向 `waves-supply-chain`（`localhost:8095` / `waves-supply-chain:8080`）；`/api/sync/**` 指向 `waves-connector`（`localhost:8090` / `waves-connector:8080`）。
- 运维接口 `/api/ops/**` 收口为 5 条：`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-connector`、`waves-stats`。

## 5. 专项域设计约束

- **调拨 DDD 三聚合（`waves-transfer`）**：`TransferPlan` / `TransferOrder` / `TransferFulfillment` 状态迁移收口聚合根内，跨聚合联动走 Kafka 事件。
- **导入/导出框架（`waves-task`）**：`@SheetModel` / `@SheetField` 单一事实源派生模板，经网关 REST 解耦调用下游 save / list / 批量校验接口。
