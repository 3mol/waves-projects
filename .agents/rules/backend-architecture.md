---
trigger: model_decision
description: 设计或修改后端业务域代码、错误码、Repository/JPA/Flyway 持久化、Kafka 领域事件、API Gateway YAML 路由、调拨 DDD 三聚合或任务导入导出框架时参考。
---

# 后端架构、持久化、事件与专项域规则

## 1. 错误码、响应解包与异常处理

- 所有 HTTP API 返回 `ResponseDto<T>`（分页为 `PageResponse`）；Feign 调用统一使用 `ResponseDto.unwrapOrThrow` 与标准 404 语义。
- `GlobalExceptionHandler` 自动配置已下沉 `waves-common`，业务服务无需重复定义。
- `BusinessException` 错误码在 `waves-common/src/main/kotlin/cc/miaooo/waves/common/exception/BusinessException.kt` 按域分区：`1xxx` 商品、`2xxx` 订单/履约/包裹、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`9xxx` 并发冲突（`9001 CONCURRENT_CONFLICT` 表示 `@Version` 乐观锁冲突，可安全重试）。

## 2. Repository 端口与持久化（`in-memory` / `db`）

- 持久化走 `Repository<T, ID>` 端口，按 Spring Profile 切换 `InMemory*Repository` 与 `repository/jpa/` 实现；服务层不直接持有 Map 或 ID 生成器。
- `db` profile（PostgreSQL 16 + JPA + Flyway）：8 个持久化服务各自独立 database，建库脚本在 `db/init/`，迁移只在 `db/migration/<service>/V*.sql` 维护，统一 `ddl-auto=validate`；已落实行锁、`@Version` 乐观锁（冲突返 `9001`）、单据创建原子化与 `updatedAt` 双 profile 一致。
- `waves-goods`、`waves-task` 额外维护 `application-in-memory.properties`。
- **特殊约定**：`InventoryRepository` 按语义键 `(warehouseCode, skuCode)` 存取，不继承 `Repository<T, Long>`；库存流水为 append-only ledger；`InventoryService` 的 `synchronized` 保留在服务层（`db` 由 JPA 锁承接）。子实体（`ShipmentEvent`、`BoxItem`、`QuotaFlow`、`QuantityFlow`）随聚合根持久化，无独立 Repository。详见 `docs/postgresql-jpa-flyway-design.md`。

## 3. Kafka 领域事件

- 事件类位于 `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/`，继承 `DomainEvent<A, P>`；topic = 事件类 `simpleName`，key = `aggregateId`。业务代码只注入 `EventPublisher`（禁止直接注入 `KafkaTemplate`）。
- 全仓已定义 **17 类事件、16 个 `@KafkaListener`**：
  - **跨服务（7 类）**：6 类投产（`PlatformOrderReceived`、`ShipmentCompleted`、`SalesOrderReceivableRequested`、`PurchaseInboundSettlementRequested`、`PurchaseReturnSettlementRequested`、`ShipmentFreightSettlementRequested`）+ 1 类预留（`TransferCompleted`，暂无消费方）。
  - **调拨域内跨聚合（10 类）**：`TransferOrderConfirmed`、`TransferOrderCancelled`、`TransferPlanCancelled` 与 7 类 `TransferFulfillment*`（除 `TransferPlanCancelled` 外，9 类均由 `TransferDomainEventConsumer` 消费）。
- 发布端监听 send Future 使失败可观测；消费端 3 次重试 + DLT 死信兜底生效（`settlement` DLT 序列化已修）。Outbox 与 DLT 监控见 `docs/roadmap.md` 阶段 1，事件详情见 `docs/kafka-domain-event-design.md`。

## 4. API Gateway 路由语义

- 路由权威出处：`waves-gateway/src/main/resources/application.yml`（共 **33 条**路由；容器环境为 `waves-gateway/src/main/resources/application-docker.yml`）。
- 每条路由通过 `Path=/api/{resource}/**` 与 `RewritePath` **保留** `/api/{resource}` 前缀转发（后端 Controller 本身挂在 `/api/...` 下）；路由按资源前缀划分而非按服务划分。

## 5. 专项域设计约束

- **库存与单据**：库存只通过入库单/出库单变更；模块间只用单据编码（`purchaseOrderCode`、`outboundOrderCode`、`transferPlanCode` 等）关联，不用数据库 ID。
- **调拨 DDD 三聚合（`waves-transfer`）**：`TransferPlan` / `TransferOrder` / `TransferFulfillment`（含 `Box`）状态迁移收口聚合根内；同服务跨聚合联动走 Kafka 领域事件，不在同一事务双写多聚合；调拨发货记目的仓 `inTransitQty`，签收转可用。详见 `docs/transfer-ddd/transfer-domain-design.md`。
- **导入/导出框架（`waves-task`）**：`@SheetModel` / `@SheetField` 单一事实源派生模板与表头校验；`ImportBinding` / `ExportBinding` 通过网关 REST（`waves.task.save-invoker.base-url` 默认 `http://localhost:8080`）解耦调用 save / list / 批量校验接口。详见 `docs/import-export-framework-design.md`。
