# 可观测性与事件可靠性（Transactional Outbox + DLT 闭环）设计方案

> 状态：已落地
>
> 对应路线图：[`docs/roadmap.md`](roadmap.md) 阶段 1.2「可观测性与事件可靠性」
>
> 技术基线：Micrometer Tracing + OpenTelemetry OTLP → Grafana Tempo、Spring Boot 3.4 原生结构化日志 → Grafana Alloy + Grafana Loki、Prometheus Alerting + Grafana Dashboard as Code、`waves-eventing` 统一 Flyway Classpath DDL 驱动 Transactional Outbox 与全仓 DLT 死信闭环（含管理员前端运维面板 `/ops/events`）

---

## 1. 背景与现状缺口

当前 Waves 已具备基础 Actuator `/actuator/prometheus` 指标采集（11 个可运行后端服务）、`KafkaEventPublisher` 异步发送失败计数（`waves.event.publish.failure`）以及 `DefaultErrorHandler`（3 次重试 + `<topic>-dlt` 转发）。结合全仓代码实查，距离阶段 1 生产化基线仍存在 **6 项关键缺口**：

1. **多处跨边界链路断链**：
   - `waves-gateway` 基于 WebFlux/Netty，未接入 `reactor-core-micrometer` 与 `context-propagation`，且未统一回写响应头 `X-Trace-Id`；
   - 6 个使用 OpenFeign 的服务未引入 `feign-micrometer`，同步跨服务调用不透传 W3C `traceparent`；
   - `waves-task` 中 `RestSaveInvoker` 与 `GenericRestExporter` 直接调用 `RestClient.create()` 绕过 Spring Boot 自动观测，`TaskAsyncConfig` 线程池未设置 `ContextPropagatingTaskDecorator`；
   - Spring Kafka 收发端未开启 `observation-enabled`，异步事件消费与生产不串联在同一条链路内。
2. **HTTP 5xx 监控盲区与缺少延迟分位直方图**：
   - `CommonGlobalExceptionHandler` 对 `BusinessException`、`FeignException` 与兜底 `Exception` 均返回 HTTP 200 + `ResponseDto.error(...)`，仅依赖 `http_server_requests_seconds_count{status=~"5.."}` 无法捕捉后端未捕获异常；
   - 尚未为 `http.server.requests` 配置 SLO 直方图桶，无法在 Grafana/Prometheus 中计算真实 P95/P99。
3. **缺少集中式告警规则与事件可靠性视图**：
   - 仅预装社区 JVM 与 HTTP 基础仪表盘，缺少 Prometheus 告警规则与服务健康 / 事件可靠性专属仪表盘；缺少 Kafka Consumer Group Lag 指标（`kafka-exporter`）。
4. **缺少 Transactional Outbox（#17）**：
   - 业务写库与 `KafkaEventPublisher.publish()` 分属不同介质，极端崩溃下存在丢事件窗口；
   - `waves-transfer` 原 `DomainEventPublisherSupport` 把事件发布推迟到 `afterCommit()`，而 `waves-order`/`waves-purchase`/`waves-logistics` 用 `try/catch` 吞掉发送异常——切入 Outbox 后需要借助 `EventPublisher.isTransactional` 收口为「事务内写库落盘不吞错，提交后异步防抖投递」。
5. **`waves-inventory` 消费非幂等**：
   - `ShipmentCompletedConsumer` 调用 `InboundOrderService.confirm()`，若入库单已 `CONFIRMED` 会抛出 `IB_STATUS_INVALID(5012)` 再次进死信，必须补齐幂等守卫后才能安全开启 at-least-once Outbox 与 DLT 重放。
6. **缺少全仓 DLT 归档与人工重放闭环（#18）**：
   - 死信消息目前仅停留在 Kafka `*-dlt` Topic，需手工 `kafka-console-consumer` / `kafka-console-producer` 排查重投；
   - `ShipmentCompleted` 同时被 `waves-inventory` 与 `waves-transfer` 两个消费组订阅，共享 `ShipmentCompleted-dlt`，归档必须按 `kafka_dlt-original-consumer-group` 严格区分归属。

---

## 2. 总体架构

```mermaid
flowchart LR
    FE["Frontend / Client"] -->|"W3C traceparent<br/>返回 X-Trace-Id"| GW["waves-gateway :8080<br/>WebFlux + ContextPropagation"]
    GW -->|"Feign / RestClient<br/>透传 traceparent"| SVC["业务服务 (db profile)"]
    SVC -->|"同一 PostgreSQL 事务"| DB[("业务表 + outbox_event<br/>(含 traceparent)")]
    DB -->|"FOR UPDATE SKIP LOCKED<br/>afterCommit唤醒 + 1s轮询"| RELAY["OutboxRelay<br/>(waves-eventing)"]
    RELAY -->|"StringSerializer + __TypeId__<br/>+ traceparent Header"| K["Kafka KRaft"]
    K -->|"Consumer Observation"| CON["4 个消费服务"]
    CON -->|"3次重试耗尽"| DLT["Kafka *-dlt +<br/>dead_letter_event 表"]
    DLT -->|"REST /api/ops/waves-&lt;svc&gt;/dlt/{id}/replay"| K

    GW & SVC & CON -.->|"OTLP HTTP :4318"| TEMPO["Grafana Tempo :3200"]
    GW & SVC & CON -.->|"logstash JSON stdout<br/>Grafana Alloy Docker SD"| LOKI["Grafana Loki :3100"]
    GW & SVC & CON -.->|"/actuator/prometheus"| PROM["Prometheus + Alert Rules"]
    K -.->|"kafka-exporter :9308"| PROM
    PROM & TEMPO & LOKI --> GRAF["Grafana :3000"]
```

---

## 3. 核心设计决策

### 3.1 链路追踪与结构化日志（11 个后端服务全覆盖）

- **零侵入统一默认值与降噪屏蔽**：在 `waves-common` 中新增 `WavesObservabilityEnvironmentPostProcessor`（经 `META-INF/spring.factories` 注册），以最低优先级 `MapPropertySource` 注入全仓通用默认配置（各服务配置/环境变量/单测均可覆写）：
  - `management.tracing.enabled=true`
  - `management.tracing.sampling.probability=1.0`
  - `management.otlp.tracing.export.enabled=false`（本地 IDE 与单测默认不对外推送 OTLP，避免无 Tempo 时连接报错；`docker-compose.yml` 通过环境变量开启并指向 `http://waves-tempo:4318/v1/traces`，`docker-compose.e2e.yml` 显式关闭）
  - `logging.pattern.correlation=[%X{traceId:-},%X{spanId:-}] `
  - `logging.structured.json.add.service=${spring.application.name:waves}`（向 JSON 日志自动注入逻辑服务名）
  - `spring.reactor.context-propagation=auto`
  - `spring.kafka.template.observation-enabled=true`、`spring.kafka.listener.observation-enabled=true`
  - `management.metrics.distribution.percentiles-histogram.http.server.requests=true` 与 `slo=50ms,100ms,250ms,500ms,1s,2500ms,5s`
  - `WavesActuatorTracingExclusionAutoConfiguration` 通过 `ObservationPredicate`（Servlet / Reactive 双适配）+ `SpanExportingPredicate` 自动屏蔽 `/actuator/**` 请求，避免健康检查与 Prometheus 抓取刷屏 Tempo。
- **全链路 5 处断点封堵**：
  1. **Gateway**：引入 `reactor-core-micrometer` + `context-propagation`；新增 `TraceResponseHeaderFilter`（`HIGHEST_PRECEDENCE`，早于 `WavesGatewayAuthFilter`）确保正常响应与 401/403 拒绝响应均在响应头携带 `X-Trace-Id`，不改动 `ResponseDto<T>` JSON 体（兼容前端 Zod `.strict()`）。
  2. **Servlet 服务**：`TraceResponseHeaderAutoConfiguration` 注册高优先级 `OncePerRequestFilter` 回写 `X-Trace-Id`。
  3. **OpenFeign（6 服务）**：引入 `feign-micrometer`，自动激活 `MicrometerCapability` 透传 `traceparent`。
  4. **`waves-task`**：`RestSaveInvoker` 与 `GenericRestExporter` 改用容器注入的 `RestClient.Builder`；`TaskAsyncConfig` 为 `taskExecutor` 配置 `ContextPropagatingTaskDecorator`。
  5. **Kafka + Outbox**：开启 Spring Kafka Observation；Outbox 写入时保存 `traceparent`，`OutboxRelay` 投递 Kafka 时解析启动子 Span 并写入 Kafka Record Header，保证异步消费侧延续同一 `traceId`。
- **结构化日志与集中检索（Loki + Grafana Alloy）**：
  - 容器环境利用 Spring Boot 3.4 原生能力设置 `LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash`，输出单行 JSON（含 `@timestamp`、`level`、`logger_name`、`traceId`、`spanId`、`service`）。
  - Compose 新增轻量 `grafana/tempo:2.6.1`（`256m`）、`grafana/loki:3.2.1`（`256m`，TSDB v13 + `structured_metadata` + 7 天自动清理）、`grafana/alloy:v1.8.3`（`192m`，通过 `discovery.docker` + `loki.source.docker` + `loki.process` 采集 `waves-*` 业务容器日志并写入 `structured_metadata`）及 `danielqsj/kafka-exporter:v1.8.0`（`64m`）。
  - Grafana Datasource 配齐 Tempo `tracesToLogsV2` 与 Loki `derivedFields`（从日志 `traceId` 一键跳转 Tempo），并在 `waves-service-overview.json` 增加实时 `ERROR|WARN` Loki 日志面板（Alertmanager 外部告警推送通道暂缓）。

### 3.2 `waves-eventing` 统一 Flyway Classpath DDL（零业务库重复脚本）

为避免在多个业务服务下复制 `outbox_event` 与 `dead_letter_event` 迁移脚本，所有事件可靠性表 DDL **统一收口在 `waves-eventing` 模块**：

- `classpath:db/migration/waves-eventing/outbox/V1__create_outbox_event.sql`
- `classpath:db/migration/waves-eventing/dlt/V1__create_dead_letter_event.sql`

由 `EventingFlywayAutoConfiguration` 在存在 `DataSource` 且启用对应特性时运行独立 Flyway 实例：
- 分别使用独立历史表 `flyway_outbox_schema_history` 与 `flyway_dlt_schema_history`，配置 `baselineOnMigrate(true)` 与 `baselineVersion("0")`，与业务服务主迁移表 `flyway_schema_history` 完全隔离，互不干扰校验（`validate-on-migrate=true`）；
- `OutboxSchemaMigrator` 与 `DltSchemaMigrator` 在执行前通过 `ObjectProvider<FlywayMigrationInitializer>` 先触发/确保业务服务的 `FlywayMigrationInitializer` 完成，消除空库抢跑导致的 `baseline-on-migrate` 冲突。

### 3.3 Transactional Outbox（承接 #17）

- **适用范围**：4 个拥有持久化 DB 的事件生产服务（`waves-order`、`waves-purchase`、`waves-logistics`、`waves-transfer`）在 `application-db.properties` 中开启 `waves.eventing.outbox.enabled=true`；`in-memory` profile 与无 DB 的 `waves-order-sync` 自动回退 `KafkaEventPublisher` 直发。
- **`EventPublisher.isTransactional` 契约**：
  - `KafkaEventPublisher` 返回 `false`；`OutboxEventPublisher` 返回 `true`。
  - `DomainEventPublisherSupport`（`waves-transfer`）及 `order`/`purchase`/`logistics` 生产点根据 `eventPublisher.isTransactional` 分流：为 `true` 时在当前事务内直接同步写 `outbox_event` 且不吞异常，保证业务落库与事件发件箱严格同提交/同回滚；为 `false` 时保留原有 `afterCommit` / `try-catch` 兜底逻辑。
- **核心表 `outbox_event`**：
  - 字段：`id`、`event_id (UNIQUE)`、`topic`、`event_key`、`event_type`、`payload_json`、`traceparent`、`status (PENDING/SENT/DEAD)`、`retry_count`、`next_retry_at`、`last_error`、`created_at`、`sent_at`；
  - 索引：`idx_outbox_pending_poll(status, next_retry_at, id)`、`idx_outbox_sent_cleanup(status, sent_at)`。
- **防二次转义与低延迟**：
  - `OutboxEventPublisher` 在事务提交后注册 `TransactionSynchronization.afterCommit { relay.signalDispatch() }` 立即异步唤醒投递；
  - `OutboxRelay` 内置防抖唤醒 + `1s` 周期轮询兜底，在短事务内执行 `SELECT ... FROM outbox_event WHERE status = 'PENDING' AND next_retry_at <= ? ORDER BY id ASC LIMIT ? FOR UPDATE SKIP LOCKED`；
  - 使用内部专用 `StringSerializer` `KafkaTemplate<String, String>`（`RawJsonKafkaSender`）直接把 `payload_json` 原样作为字节发出并附带 `__TypeId__`、`waves_event_id`、`traceparent` Header，避免 `JsonSerializer` 二次字符串转义；
  - 批内按 `event_key` 严格保序（同一 `event_key` 前条失败时跳过后续同 key 记录）；失败采用 `min(2^retryCount, 60)` 秒指数退避，超过 `maxRetries`（默认 10 次）置为 `DEAD` 并触发 Prometheus 告警；定期清理超过 7 天的 `SENT` 记录。

### 3.4 全仓 DLT 死信闭环与消费端幂等（承接 #18）

- **前置修复**：在 `waves-inventory` `InboundOrderService` 中新增幂等确认方法 `confirmIfProcessing`，由 `ShipmentCompletedConsumer` 调用——对已处于 `CONFIRMED` 状态的入库单幂等跳过并记录日志，不再抛出 `IB_STATUS_INVALID(5012)` 触发新死信。至此全仓 16 个 `@KafkaListener` 全部具备幂等性。
- **抗毒消息归档机制**：
  - 4 个消费服务（`inventory`、`order`、`settlement`、`transfer`）保持现有 3 次重试（`FixedBackOff(1000, 3)`）+ `<topic>-dlt` 命名不变（兼容 `KafkaDltSmokeTest`），并在发送死信时累计 `waves_event_dlt_published_total`；
  - 在 `application-db.properties` 开启 `waves.eventing.dlt.archive.enabled=true` 并声明关联的 `*-dlt` Topic 列表；
  - `DltArchiveAutoConfiguration` 为各消费服务创建独立后台监听容器（消费组 `dlt-archiver-${groupId}`），使用 `ByteArrayDeserializer` 原样接收损坏或无法反序列化的毒消息，解析 `kafka_dlt-*` 与 `__TypeId__` / `traceparent` 头后幂等写入本服务 `dead_letter_event`（唯一约束 `(original_topic, original_partition, original_offset, consumer_group)`）；
  - **共享 DLT 归属隔离**：读取 `kafka_dlt-original-consumer-group` Header，严格只归档属于本服务消费组的死信（解决 `ShipmentCompleted-dlt` 由 `waves-inventory` 与 `waves-transfer` 共用时的跨组串单问题）。
- **运维 REST API、前端运维面板与 RBAC 权限**：
  - `EventOpsAutoConfiguration` 条件注册运维接口 `/api/ops/${spring.application.name}/{outbox,dlt}/...`，由 `waves-gateway` 统一路由 `/api/ops/waves-<svc>/**`；
  - 类级标注 `@RequireRole("ADMIN")`，复用 `waves-common` 既有 `PermissionInterceptor` 校验管理员与内部服务凭证，既符合 `require-annotation-by-default=true` 闭环要求，又避免跨服务 `BasePermission` 冲突及误授权给 `OPERATOR`；
  - 重放时通过 `RawJsonKafkaSender` 保留原 `event_key`、`__TypeId__`、`traceparent`，**剔除**全部 `kafka_dlt-*` 旧头后同步投递回 `original_topic`，成功后标记 `REPLAYED` 并累计 `waves_event_dlt_replayed_total`；
  - 前端新增仅 `ADMIN` 可见的 `/ops/events`「事件与死信运维」控制台（支持按 4 个 DLT / 4 个 Outbox 服务切换、状态/Topic 筛选、详情抽屉检视 JSON/异常栈/复制 `traceId`、单条与批量 DLT 重放、备注忽略以及 `DEAD` Outbox 手工重试）。

---

## 4. 指标、告警规则与仪表盘清单

### 4.1 核心指标

| 指标名 | 类型 | 标签 | 来源 |
|---|---|---|---|
| `waves_http_business_errors_total` | Counter | `application, code` | `CommonGlobalExceptionHandler` |
| `waves_http_unexpected_errors_total` | Counter | `application, exception` | `CommonGlobalExceptionHandler` / `FeignClientExceptionHandler` |
| `http_server_requests_seconds_bucket` | Histogram | `application, uri, method, status, le` | `WavesObservabilityEnvironmentPostProcessor` |
| `waves_event_publish_total` | Counter | `application, topic, outcome` | `KafkaEventPublisher` |
| `waves_event_publish_failure_total` | Counter | `application, topic` | `KafkaEventPublisher`（兼容保留） |
| `waves_outbox_pending_count` | Gauge | `application, status` | `OutboxAutoConfiguration` |
| `waves_outbox_oldest_pending_age_seconds` | Gauge | `application` | `OutboxAutoConfiguration` |
| `waves_outbox_dispatch_total` | Counter | `application, topic, outcome` | `OutboxRelay` |
| `waves_outbox_dispatch_duration_seconds` | Timer | `application, topic, outcome` | `OutboxRelay` |
| `waves_event_dlt_published_total` | Counter | `application, original_topic, exception` | `EventingConsumerAutoConfiguration` |
| `waves_event_dlt_open_count` | Gauge | `application, topic` | `DltArchiveAutoConfiguration` |
| `waves_event_dlt_replayed_total` | Counter | `application, topic` | `DltReplayService` |
| `waves_transfer_fulfillment_member_join_failure_total` | Counter | `application` | `TransferDomainEventConsumer` |
| `kafka_consumergroup_lag` | Gauge | `consumergroup, topic, partition` | `waves-kafka-exporter` |

### 4.2 Prometheus 告警规则（`prometheus/rules/`）

- `service-health.yml`：`WavesServiceDown`、`WavesHighUnexpectedErrorRate`、`WavesHighHttpLatencyP95`、`WavesJvmHeapHigh`、`WavesHikariPoolExhausted`。
- `event-reliability.yml`：`WavesOutboxPendingBacklog`、`WavesOutboxStaleEvent`、`WavesOutboxDeadEvents`、`WavesEventPublishFailure`、`WavesKafkaDltMessagesDetected`、`WavesKafkaConsumerLagHigh`。

### 4.3 Grafana Provisioned 仪表盘（`grafana/provisioning/dashboards/json/`）

- 既有社区模板：`jvm-micrometer.json`（4701）、`spring-boot-statistics.json`（11378）。
- 新增专属模板：`waves-service-overview.json`（11 服务健康/延迟/异常/连接池/网关流量）、`waves-event-reliability.json`（Outbox 积压与延迟/Kafka Lag/DLT 触发与恢复）。

---

## 5. 运维验证速查

1. **链路追踪与日志联动验证**：经网关任意接口发请求，查看响应头 `X-Trace-Id`，在 Grafana (`http://localhost:3000`) Explore → `Tempo` 按 TraceID 检索完整瀑布流（可从 Span 直接下钻 `Logs for this span` 查看 Loki 日志，或在 `Loki` 中点击 `TraceID` 跳转 Tempo）。
2. **规则与指标验证**：访问 `http://localhost:9090/targets` 确认 11 服务 + `kafka-exporter` 均为 `UP`，`http://localhost:9090/rules` 确认两条规则组无语法错误。
3. **Outbox 与 DLT 运维**：
   - 前端控制台：使用 `ADMIN` 账号登录系统，进入左侧「系统工具 → 系统运维 → 事件与死信运维」（`/ops/events`），可按服务查看并单条/批量重放 DLT、标记忽略、复制 `traceId` 或重试 `DEAD` Outbox。
   - 查询 DEAD Outbox：`GET /api/ops/waves-order/outbox?status=DEAD`
   - 重试 DEAD Outbox：`POST /api/ops/waves-order/outbox/{id}/retry`
   - 查询 OPEN 死信：`GET /api/ops/waves-order/dlt?status=OPEN`
   - 重放单条死信：`POST /api/ops/waves-order/dlt/{id}/replay`
   - 批量重放 / 忽略：`POST /api/ops/waves-order/dlt/replay-batch`、`POST /api/ops/waves-order/dlt/{id}/ignore`

---

## 6. 后续优化项

- **事件与死信运维（`/ops/events`）服务与 Topic 列表动态化**：
  - **当前现状**：[`waves-frontend/src/lib/schemas/ops.ts`](../waves-frontend/src/lib/schemas/ops.ts) 中以静态常量 `DLT_OPS_SERVICES` / `OUTBOX_OPS_SERVICES` 硬编码维护支持的服务清单与对应 Topic 列表，新增或调整启用 Outbox / DLT 的服务及 Topic 时需人工同步前端。
  - **优化方向**：改为由后端接口动态查询并返回当前可用服务列表与 Topic 列表（例如由服务端汇总已启用 Outbox / DLT 的服务元数据、已注册事件 Topic 及历史去重 Topic 列表，前端仅做请求拉取与展示）。
