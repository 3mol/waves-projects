# 定时任务分布式锁（解除单副本约束）与多 ID/单据号批量锁设计方案

## 1. 背景与现状

Waves 在 Kubernetes / Docker Compose 多副本部署前存在以下单副本约束：

| 服务 | 运行形态 | 原有并发控制 | 多副本风险 |
| --- | --- | --- | --- |
| `waves-connector` | JVM JAR | 无跨实例锁 | 多副本并发拉取同一店铺游标，导致重复请求外部平台 API，Mock 拉单产生 N 倍订单；手动触发 `/api/sync/trigger/*` 与定时拉单竞争游标 |
| `waves-supply-chain` | GraalVM Native + JVM | `ChannelInventoryRecalcWorker.fullReconcileRunning`（进程内 `AtomicBoolean`） | `pollAndProcessDueEntries()` 与 `OutboxRelay` 已依赖 PostgreSQL `FOR UPDATE SKIP LOCKED` 多副本安全；但 `scheduledReconcile()` 与全量手动 `reconcile(all)` 会并发扫描全量 SKU 并放大对 `waves-trade` 的 Feign 调用 |
| `waves-trade` (`SourcingPollWorker`) | GraalVM Native + JVM | 无 | 本期不纳入改造（暂不为 `waves-trade` 引入 Redis 依赖），后续可零成本复用 `waves-common` 的 `DistributedLock` 能力 |
| `waves-common` (`PermissionReporter`) | 共享库 | 幂等上报 | 多副本安全 |

此外，业务侧后续在批处理、单据并发操作（如多订单号/多采购单号/多调拨单号合并处理）场景中需要原生支持 **多 ID / 单据号批量锁**，避免业务代码自行拼装加锁逻辑引发死锁或部分锁泄漏。

## 2. 技术选型

基于现有 `StringRedisTemplate`（`spring-boot-starter-data-redis` / Lettuce）在 `waves-common` 下沉轻量分布式锁：

| 方案 | 新增依赖 | GraalVM Native 友好度 | 多 ID/单据号批量锁 | 节拍冷却与手动触发解耦 | Watchdog 续期 |
| --- | --- | --- | --- | --- | --- |
| **自研轻量锁（`StringRedisTemplate`）** | **零新增**（复用既有版本） | **高**（已在 `waves-auth` / `waves-stats` 验证） | **原生支持**（排序防死锁 + 逆序 Lua 回滚） | **原生支持**（双 Key 解耦） | **支持** |
| ShedLock | 新增 starter + provider | 中 | 不支持（面向方法注解） | 冷却与互斥耦合，手动触发易受阻 | 不支持动态续期 |
| Redisson | 重型依赖 | 低（额外反射/Netty 适配成本） | 支持 `MultiLock` | 需自研 | 支持 |

**依赖隔离原则**：`waves-common` 仅以 `compileOnly` 引入 `spring-boot-starter-data-redis`，不向 `waves-base`、`waves-trade`、`waves-task` 传递 Redis 依赖；仅 `waves-connector/sync-app` 与 `waves-supply-chain` 启动壳增加 `implementation(libs.spring.boot.starter.data.redis)`。

## 3. 总体架构

```mermaid
flowchart TB
    subgraph Common["waves-common (cc.miaooo.waves.common.lock)"]
        API["DistributedLock 接口<br/>tryLock / tryLockAll / withLock / withLocks / withResourceLocks / withScheduledLock"]
        KEYS["DistributedLockKeys<br/>规范化 / 去重排序 / 低基数 metricTag"]
        ADAPT["AdaptiveDistributedLock<br/>(运行期动态路由, 禁止 @ConditionalOnProperty)"]
        LOCAL["LocalDistributedLock<br/>(进程内 synchronized)"]
        REDIS["RedisDistributedLock<br/>(SET NX PX + Lua + Watchdog)"]
        API --> ADAPT
        KEYS --> LOCAL
        KEYS --> REDIS
        ADAPT -->|"in-memory / enabled=false / 无 Redis"| LOCAL
        ADAPT -->|"db / enabled=true / 有 StringRedisTemplate"| REDIS
    end

    CONN["waves-connector<br/>SyncSchedulingConfig + SyncAdminController"] --> API
    SC["waves-supply-chain/inventory<br/>ChannelInventoryRecalcWorker"] --> API
    REDIS --> R7[("Redis 7<br/>(waves-redis)")]
```

### 3.1 Classpath 与 GraalVM Native Image 隔离

- `WavesDistributedLockAutoConfiguration` 顶层类**不直接引用任何 Redis 类型**，仅通过 `RedisLockBackend`（继承 `DistributedLock` 的无 Redis 依赖接口）与 `ObjectProvider<RedisLockBackend>` 协作。
- `RedisDistributedLockConfiguration` 作为嵌套 `@ConditionalOnClass(name = ["org.springframework.data.redis.core.StringRedisTemplate"])` 配置类，仅在存在 `StringRedisTemplate` 的服务中注册 `RedisDistributedLock`。
- **禁用 `@ConditionalOnProperty`**：始终注册唯一的 `AdaptiveDistributedLock` Bean，运行期依据 `waves.lock.enabled` 与 `RedisLockBackend.isAvailable()` 切换实现，避免 AOT 构建期固化分支。
- `WavesCommonRuntimeHints` 统一注册 `WavesDistributedLockProperties` 与 `LockFailPolicy` 反射绑定元数据。
- `InventoryNativeConfiguration` 显式注册 `ChannelInventoryRecalcWorker` 多构造函数反射元数据，避免 Native Image 启动期 `KotlinReflectionInternalError`。
- 两个服务均配置 `management.health.redis.enabled=false` 与 `spring.data.redis.repositories.enabled=false`，防止 Redis 短暂抖动导致 Pod 就绪/存活探针失败。

## 4. 核心机制设计

### 4.1 单键与多 ID / 单据号批量锁

针对多个 ID / 单据号（如 `["SO-003", "SO-001", "SO-002", "SO-001"]`）并发加锁，采用以下四重保障：

1. **规范化与去重**：`DistributedLockKeys.forResources(namespace, resourceIds)` 自动 `trim`、过滤空白元素、拒绝含空白字符的非法标识并去重。
2. **字典序升序加锁（杜绝交叉死锁）**：所有键按字典序升序排列后再依次执行 `SET key ownerToken NX PX ttlMs`，保证任意两个线程/实例对相同集合的加锁顺序全局一致。
3. **兼容 Redis Cluster（零 `CROSSSLOT` 风险）与原子回滚**：逐键执行 `SET NX PX`，一旦中途任意键加锁失败或抛出异常，立即按**逆序**对已获取的键执行 Lua `UNLOCK_SCRIPT` 回滚释放，绝不泄漏部分锁。
4. **可选抖动等待重试（`waitTimeout`）**：当 `waitTimeout > 0` 且整批失败时，按 `[retryMinDelayMs, retryMaxDelayMs]` 随机抖动休眠后整批重试，响应线程中断。
5. **批量上限保护**：超过 `waves.lock.max-batch-keys`（默认 `500`）直接拒绝，防止误传超大集合压垮 Redis。
6. **低基数指标标签**：`DistributedLockKeys.metricTag(keys)` 对动态单据号聚合前缀（如 `trade:order:batch`），防止 Prometheus 指标基数爆炸。

```mermaid
sequenceDiagram
    participant C as 调用方 (多单据号)
    participant L as RedisDistributedLock
    participant R as Redis 7

    C->>L: withResourceLocks("trade:order", ["SO-3", "SO-1", "SO-2", "SO-1"], ttl, waitTimeout)
    Note over L: 规范化/去重/排序 -> ["trade:order:SO-1", "trade:order:SO-2", "trade:order:SO-3"]
    L->>R: SET waves:lock:trade:order:SO-1 token NX PX ttl
    R-->>L: OK
    L->>R: SET waves:lock:trade:order:SO-2 token NX PX ttl
    R-->>L: OK
    L->>R: SET waves:lock:trade:order:SO-3 token NX PX ttl
    R-->>L: nil (冲突)
    L->>R: EVAL UNLOCK_SCRIPT [SO-2] token
    L->>R: EVAL UNLOCK_SCRIPT [SO-1] token
    Note over L: waitTimeout > 0 则抖动休眠后整批重试，否则返回 Skipped(ALREADY_LOCKED)
```

#### 业务层使用范例

```kotlin
val result = distributedLock.withResourceLocks(
    namespace = "trade:order",
    resourceIds = orderCodes, // 例如 ["SO-2027-003", "SO-2027-001", "SO-2027-002"]
    ttl = Duration.ofSeconds(30),
    waitTimeout = Duration.ofSeconds(3),
) {
    // 在持有全部单据号锁的临界区内执行业务逻辑
    processBatchOrders(orderCodes)
}

when (result) {
    is LockExecutionResult.Executed -> result.value
    is LockExecutionResult.Skipped -> when (result.reason) {
        LockSkipReason.ALREADY_LOCKED -> throw BusinessException(BusinessException.CONCURRENT_CONFLICT, "单据正在处理中，请稍后重试")
        LockSkipReason.BACKEND_ERROR -> throw BusinessException(BusinessException.CONCURRENT_CONFLICT, "锁服务暂不可用")
        LockSkipReason.CADENCE_COOLDOWN -> error("unreachable for withResourceLocks")
    }
}
```

### 4.2 双 Key 解耦「运行期互斥」与「定时节拍冷却」

| Key 形态 | 用途 | 读写方 | 生命周期 |
| --- | --- | --- | --- |
| `<prefix>:<key>` | 运行期互斥锁 | 定时任务**与**手动触发共用 | 执行期间持有，受 `ttl` 与 Watchdog `maxHold` 控制，结束时 Lua 原子释放 |
| `<prefix>:<key>:cadence` | 定时节拍冷却标记 | **仅定时任务**检查与写入 | 定时任务**成功完成后**、释放互斥锁前写入，TTL = `cadenceCooldown`；**异常不写冷却** |

效果：
- 多副本部署下，定时拉单 / 定时对账整体维持约 **1x** 配置频率（而非 N 倍放大）。
- 人工点击「立即全量对账」或「手动触发拉单」在无任务执行时不受冷却窗口阻塞；若定时任务正在执行，则被互斥锁拦下防止游标竞争或重复扫描。
- 定时任务发生瞬时异常时不会写入冷却键，便于后续周期及时重试。

### 4.3 Lua 原子脚本与 Watchdog 租约续期

- **安全释放（`UNLOCK_SCRIPT`）**：校验 `ownerToken` 一致后才执行 `DEL`，防止慢任务误删他人持有的锁。
  ```lua
  if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end
  ```
- **安全续期（`RENEW_SCRIPT`）**：校验 `ownerToken` 一致后执行 `PEXPIRE`。
  ```lua
  if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('pexpire', KEYS[1], ARGV[2]) else return 0 end
  ```
- **Watchdog**：当 `waves.lock.renew-enabled=true` 且 `maxHold > ttl` 时，在 daemon 线程池上以 `max(ttl / 3, 500ms)` 周期为当前句柄所有键续期；到达 `maxHold` 上限、所有键已失锁或 `unlock()` 调用时立即取消调度。应用关闭时通过 `DisposableBean#destroy` 优雅关闭线程池。

### 4.4 Redis 异常降级策略（`waves.lock.fail-policy`）

- `FAIL_CLOSED`（默认）：记录 `warn` 日志与 `outcome=error` 指标，返回 `LockExecutionResult.Skipped(BACKEND_ERROR)`，防止 Redis 抖动期多副本同时穿透执行。
- `FAIL_OPEN`：记录 `warn` 日志与 `outcome=fail_open` 指标，降级直接执行业务逻辑。

## 5. 服务接入细节

### 5.1 `waves-connector`

共享 Key 定义见 `SyncLockKeys`（`SyncSchedulingConfig` 与 `SyncAdminController` 共用）：

| 任务类型 | 锁 Key | 默认 TTL | 定时冷却 |
| --- | --- | --- | --- |
| Legacy 同步器 | `connector:sync:legacy:{PLATFORM}` | `max(order-pull-ttl-ms, intervalMs * 2)` | `intervalMs * cadence-ratio`（上限 `intervalMs - 500ms`） |
| 动态订单拉取（按店铺分片） | `connector:sync:orders:{ADAPTER}:{SHOP}` | `60000ms` | 同上 |
| 动态商品拉取（按店铺分片） | `connector:sync:products:{ADAPTER}:{SHOP}` | `120000ms` | 同上 |

- 多店铺适配器按店铺独立加锁，多副本可并行处理不同店铺，同一店铺严格互斥。
- 抢锁/冷却跳过仅打 `debug` 日志，不计入 `SyncStats` 失败统计。
- `POST /api/sync/trigger/{platform}` 与 `POST /api/sync/products/trigger` 复用同一互斥 Key 调用 `withLock`（跳过节拍冷却），保持 `ResponseDto<Int>` 契约不变。

### 5.2 `waves-supply-chain`

- **锁 Key**：`supply-chain:channel-inventory:reconcile:full`
- `scheduledReconcile()` 使用 `withScheduledLock`（默认 `ttl=60s`、`maxHold=30m`、`cadenceRatio=0.8`），跳过时静默返回 `null`。
- 手动全量 `reconcile(all)` 使用 `withLock`（跳过节拍冷却），未获锁时抛出既有 `BusinessException(CHANNEL_RECONCILE_IN_PROGRESS)`（错误码 `5043`），API 契约不变。
- 单 SKU / 单店铺对账与异步队列 `pollAndProcessDueEntries()` 保持原有 `FOR UPDATE SKIP LOCKED` 并发机制。

## 6. 配置项与可观测性

### 6.1 配置项清单

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `waves.lock.enabled` | `false`（`db` profile 设为 `true`） | 是否启用 Redis 后端 |
| `waves.lock.key-prefix` | `waves:lock` | Redis Key 前缀 |
| `waves.lock.default-ttl-ms` | `60000` | 默认锁租约 TTL |
| `waves.lock.default-max-hold-ms` | `600000` | Watchdog 最大续期时长 |
| `waves.lock.renew-enabled` | `true` | 是否启用 Watchdog 自动续期 |
| `waves.lock.renew-pool-size` | `1` | Watchdog 续期线程数 |
| `waves.lock.retry-min-delay-ms` / `retry-max-delay-ms` | `20` / `50` | `waitTimeout` 重试抖动间隔 |
| `waves.lock.max-batch-keys` | `500` | 单次批量加锁最大 Key 数 |
| `waves.lock.fail-policy` | `FAIL_CLOSED` | Redis 异常策略（`FAIL_CLOSED` / `FAIL_OPEN`） |
| `waves.sync.lock.order-pull-ttl-ms` | `60000` | `waves-connector` 拉单锁 TTL |
| `waves.sync.lock.product-pull-ttl-ms` | `120000` | `waves-connector` 拉商品锁 TTL |
| `waves.sync.lock.cadence-ratio` | `0.8` | `waves-connector` 定时节拍冷却比例 |
| `waves.inventory.channel.reconcile.lock-ttl-ms` | `60000` | 渠道库存全量对账锁 TTL |
| `waves.inventory.channel.reconcile.lock-max-hold-ms` | `1800000` | 渠道库存全量对账最大持有时长 |
| `waves.inventory.channel.reconcile.cadence-ratio` | `0.8` | 渠道库存定时对账冷却比例 |

### 6.2 Prometheus 指标

| 指标名 | 类型 | 标签 | 说明 |
| --- | --- | --- | --- |
| `waves_distributed_lock_attempts_total` | Counter | `backend`, `lock`, `outcome` | 抢锁结果计数（`acquired` / `contended` / `cooldown` / `error` / `fail_open`） |
| `waves_distributed_lock_hold_duration` | Timer | `backend`, `lock` | 锁持有耗时分布 |

## 7. 部署与多副本扩容指南

1. **Docker Compose**：`deploy/docker-compose.yml` 已为 `waves-supply-chain` 与 `waves-connector` 注入 `SPRING_DATA_REDIS_HOST: waves-redis`、`SPRING_DATA_REDIS_PORT: "6379"`，并在 `depends_on` 中等待 `waves-redis` 健康。
2. **Helm Chart（`deploy/helm/waves/values.yaml`）**：
   - 两个服务均已配置 `usesRedis: true` 并在 `waitFor` 中增加 `redis`。
   - **默认 `replicas` 保持 `1`**（适配单机 k3s 资源预算）。扩容时直接覆写即可：
     ```bash
     helm upgrade waves deploy/helm/waves -n waves --reuse-values \
       --set services.waves-connector.replicas=2 \
       --set services.waves-supply-chain.replicas=2
     ```
   - `waves-task` 在启用本地 PVC 存储（`storage.provider=local`）时仍须保持 `replicas: 1`。
