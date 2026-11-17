# Waves 产品路线图

> 最后更新：2026-11-03
>
> 当前原则：**先稳定，再生产化，最后业务增量**。模型/接口稳定前不铺新业务模块；JaCoCo 与覆盖率门禁后置，避免为流动的接口写高成本测试。

## 一、当前状态

### 可运行服务

| 服务 | 端口 | 业务域 | 状态 |
|------|------|--------|------|
| waves-gateway | 8080 | API 网关 | 已实现 |
| waves-goods | 8081 | 商品中心 | 已实现 |
| waves-order | 8082 | 销售订单 / 履约 / 包裹 | 已实现 |
| waves-settlement | 8083 | 结算 | 已实现 |
| waves-base | 8084 | 基础共享库（无启动类） | 占位 |
| waves-purchase | 8085 | 采购 | 已实现 |
| waves-inventory | 8086 | 库存 | 已实现 |
| waves-transfer | 8087 | 调拨 | 已实现 |
| waves-logistics | 8088 | 物流 | 已实现 |
| waves-order-sync | 8090 | 平台订单同步 | 已实现（Mock + Amazon 占位） |
| waves-task | 8091 | 异步任务 / 导入导出 | 已实现 |

### 已打通的能力

- 采购入库、销售履约、调拨、结算、平台订单同步、异步任务六条主链路。
- 6 类已投产的领域事件 + 1 类预留：
  - `PlatformOrderReceived`：order-sync → order
  - `ShipmentCompleted`：logistics → inventory / transfer
  - `SalesOrderReceivableRequested`：order → settlement
  - `PurchaseInboundSettlementRequested`：purchase → settlement
  - `PurchaseReturnSettlementRequested`：purchase → settlement
  - `ShipmentFreightSettlementRequested`：logistics → settlement
  - `TransferCompleted`：transfer 生产，暂无消费方（预留）
- 持久化：默认 `in-memory`；`db` profile = PostgreSQL 16 + Spring Data JPA + Flyway，`docker compose` 默认以 `db` 启动。
- 前端：7 个业务域的列表/详情页齐全，独立 pnpm 工程，经网关访问后端。
- CI：后端构建 + 单元测试、前端 typecheck/test/build；main 已于 2026-11-03 恢复绿（#7）。
- 监控：Actuator + Prometheus + Grafana。

### 当前限制

- 默认 `in-memory`，重启即丢数据；生产使用必须切 `db`。
- 网关无鉴权，前端没有登录页，所有 API 实际开放。
- 有 Prometheus 指标，但缺链路追踪、结构化日志聚合、告警规则。
- E2E（`waves-test`）需要手工起 8+ 个服务；`db` profile 没有自动验证。
- 核心模块单测缺失：goods / inventory / purchase / order / logistics 均无单测；JaCoCo 只接了 4 个模块，settlement 在 CI 中覆盖率为 0%；前端无测试。
- 无服务发现/配置中心；跨服务一致性依赖事件最终一致，没有分布式事务。
- **业务模型/接口仍在收敛**，暂不新增业务模块。

## 二、当前判断

1. **稳定优先**：先把 CI、文档、db/E2E 可验证性做稳。模型/接口稳定前，不为覆盖率写大量易碎单测。
2. **生产化优先**：鉴权、可观测、运维基线先于业务增量（2026-11-02 已确认）。
3. **JaCoCo 后置**：等核心接口/模型稳定后，再补单测与覆盖率门禁。
4. **业务增量最后**：waves-stats、真实平台同步、任务中心、结算增强等，等基线 + 生产化收口后再排。

## 三、阶段 0：稳定基线（当前）

- [x] 修复 main CI：clients 迁移后的 workflow 路径（#7）
- [x] 重写本路线图，与实现对齐
- [x] 对齐 README / QUICKSTART / PROJECT_SUMMARY（#1 / #3）
- [ ] db profile 冒烟：compose 起全栈，跑关键链路
- [ ] E2E 自动化：compose + `waves-test`，nightly 或手动 workflow
- [ ] 关键脚本回归：`scripts/happy-path.sh`、`transfer-test.sh`
- [ ] 补充运行手册：启动顺序、常见故障、db 切换

**出口标准**：main 绿；文档与实现一致；`db` profile 可跑通；E2E 可一键复跑。

## 四、阶段 1：生产化（下一步）

### 1. 鉴权与权限（1-2 周）

- 网关统一 JWT/OIDC 校验；Feign 调用透传令牌。
- 前端登录/登出、路由守卫；至少 admin / operator 两级角色。
- 验收：未登录 401；越权 403；前端刷新后会话保持。

### 2. 可观测性（约 1 周）

- gateway 注入 traceId；接入 OpenTelemetry 做跨服务追踪。
- 结构化日志，日志中带 traceId。
- Prometheus 告警规则 + Grafana dashboard as code。
- Kafka 消费重试、死信与积压监控。
- 验收：一次请求可跨服务追踪；关键告警可触发。

### 3. 运维基线（3-5 天）

- readiness / liveness、优雅停机、限流。
- 密钥与配置外置，敏感配置不入库。
- 服务发现/配置中心（Nacos）按最终部署形态再定。
- 验收：滚动重启不丢请求；敏感配置不入库。

**出口标准**：未登录访问被拒；一次请求可跨服务追踪；E2E 在 CI 可一键复跑。

## 五、阶段 2：质量与覆盖率（模型稳定后）

> 前置：核心接口/业务模型不再频繁变动。否则先补 E2E 与脚本回归，不急着写单测。

- 核心模块单测：goods / inventory / purchase / order / logistics 的 Service 层。
- JaCoCo 全模块接入 + 覆盖率门槛（先 40-50%，稳定后提高）。
- 前端 Vitest + Testing Library 基线。
- 补充并发/幂等测试：库存锁定、订单状态机、事件消费幂等。

**出口标准**：核心模块有单测；覆盖率可见并有门槛；CI 能阻断回归。

## 六、阶段 3：业务增量（最后）

> 前置：阶段 0-2 完成，且模型/接口稳定。

- **waves-stats + 首页看板**（端口 8089 预留）：消费 `PlatformOrderReceived`、`ShipmentCompleted`、`SalesOrderReceivableRequested`、采购入库/退货等现有事件，做 SKU 销量、平台业绩、履约时效；API 规划 `/api/stats/sku-sales`、`/api/stats/sku-sales/ranking`、`/api/stats/platform-performance`、`/api/stats/overview`。
- **真实平台同步**：Amazon SP-API 或 Shopify，替换占位 `pull()`，补重试/去重/限流。
- **任务中心 UI + 批量导入**：inventory / purchase 的 Importer，前端任务列表与失败报告下载。
- **结算增强**：对账、账期、报表导出。

## 七、暂缓事项

- 新业务模块（stats / 真实平台 / 任务中心）在阶段 0-2 前不启动。
- 服务发现/配置中心（Nacos）按部署形态再定。
- 分布式事务（Seata 等）暂不引入，继续事件最终一致。
- 大规模重构/换框架暂不做。

## 八、关键设计原则

- **单据驱动库存**：所有跨模块库存变动通过入库单/出库单驱动，不直接操作库存。
- **单据编码引用**：模块间通过单据编码（purchaseOrderCode、outboundOrderCode 等）关联，不使用数据库 ID。
- **在途由采购单追踪**：采购发运后 SHIPPED 状态追踪在途，库存模块不维护在途量。
- **履约单驱动出库**：创建履约单时创建出库单锁定库存，包裹交接后确认出库单。
- **统一响应格式**：所有 API 返回 `ResponseDto<T>`（分页为 `PageResponse`）。
- **同步 + 异步**：同步调用只依赖 `waves-*-client`（Feign）；跨域联动走 Kafka 领域事件。
- **端口抽象**：持久化走 `Repository<T, ID>`，事件走 `EventPublisher`；服务层不直接依赖具体存储/消息实现。

## 九、模块依赖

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

## 十、文档索引

| 主题 | 文档 |
|------|------|
| 商品中心 | [`docs/product-center-design.md`](product-center-design.md) |
| 库存 | [`docs/inventory-module-design.md`](inventory-module-design.md) |
| 采购 | [`docs/purchase-module-design.md`](purchase-module-design.md) |
| 订单 | [`docs/order-module-design.md`](order-module-design.md) |
| 物流 | [`docs/logistics-module-design.md`](logistics-module-design.md) |
| 结算 | [`docs/settlement-module-design.md`](settlement-module-design.md) |
| 调拨 | [`docs/transfer-feature-design.md`](transfer-feature-design.md)、[`docs/transfer-feature/`](transfer-feature/)、[`docs/transfer-ddd/transfer-domain-design.md`](transfer-ddd/transfer-domain-design.md)（DDD 设计，评审中） |
| 任务 | [`docs/task-module-design.md`](task-module-design.md) |
| 订单同步 | [`docs/order-sync-design.md`](order-sync-design.md) |
| 持久化 | [`docs/persistence-design.md`](persistence-design.md)、[`docs/postgresql-jpa-flyway-design.md`](postgresql-jpa-flyway-design.md) |
| Kafka 事件 | [`docs/kafka-domain-event-design.md`](kafka-domain-event-design.md) |
| 分页 | [`docs/pagination-design.md`](pagination-design.md) |
| 监控 | [`docs/Prometheus-Grafana.md`](Prometheus-Grafana.md) |
| 前端 | [`docs/frontend-architecture-design.md`](frontend-architecture-design.md) |

## 十一、最近变更

- **2026-11-03**：修复 clients 迁移后的 CI 路径（#7），main 恢复绿；重写本路线图。
- **2026-11-02**：README / QUICKSTART / PROJECT_SUMMARY 对齐；清理多余 worktree；`waves-*-client` 收敛到 `clients/`；CI 构建 + 单元测试。
