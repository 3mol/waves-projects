# Waves 运维与排障运行手册（Runbook）

> 本文档是 Waves 日常启动、环境切换、Kafka 死信排查、常见故障处置与 E2E 回归复跑的单一事实源（对应路线图阶段 0「补充运行手册」，#63）。

---

## 一、启动顺序与运行模式

### 1. 三种运行模式对比

| 模式 | 适用场景 | 持久化 | Kafka | 启动入口 |
|------|----------|--------|-------|----------|
| **全容器化（`db`，推荐）** | 联调全栈、持久化验证、E2E 回归、前端联调 | PostgreSQL 16 + Flyway（**7 个独立库**）+ Redis 7（会话与统计缓存） | 容器内 `kafka:29092` | `docker compose -f deploy/docker-compose.yml up -d`（Native 叠加 `-f deploy/docker-compose.native.yml`；E2E 叠加 `-f deploy/docker-compose.e2e.yml`） |
| **混合调试（Kafka 容器 + 宿主机服务）** | 本地 IDE / Gradle 单步调试跨聚合、结算、连接器、统计投影等异步链路 | 默认 `in-memory`（可选单起 `waves-postgres` 切 `db`） | 容器暴露 `localhost:9092` | `docker compose -f deploy/docker-compose.kafka.yml up -d` + 宿主机 `./gradlew` |
| **纯本地 `in-memory`** | 快速开发、单服务同步 HTTP 接口调试 | JVM 堆内 `ConcurrentHashMap`，重启清空 | 无（异步链路不可用） | 宿主机 `./gradlew :<svc>:bootRun` |

> **纯本地无 Kafka 限制**：未启动 Kafka 时，同步 HTTP 接口可正常运行；但 `waves-connector` 拉单与回写、`waves-settlement` 结算事件消费、`waves-inventory`/`waves-transfer` 消费 `ShipmentCompleted` 签收、`waves-transfer` 跨聚合事件联动以及 `waves-stats` 实时投影会因无法投递/消费 Kafka 消息而不可用。

#### 模式启动速查

1. **全容器化模式（`db`）**：
   ```bash
   # 无需前置 Dockerfile.base / Dockerfile.native-base 或 maven-settings.xml
   # 构建全部 9 个常驻服务镜像（8 个后端 + 前端；切勿使用 docker compose build --parallel）
   ./scripts/docker-build.sh --all

   # 启动全栈（含 Kafka + PostgreSQL + Redis + 可观测性栈 + 8 常驻后端 + 前端）
   docker compose -f deploy/docker-compose.yml up -d
   docker compose -f deploy/docker-compose.yml ps

   # 可选：5 个核心服务启用 GraalVM Native Image 双轨（mem_limit: 256m, NATIVE_OPTS="-Xmx128m"）
   docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build
   ```
   - 仅运行后端 E2E/冒烟栈（叠加 `deploy/docker-compose.e2e.yml` 关闭 `waves-connector` 定时 Mock 拉单，避免污染数据或产生 DLT 死信）：
     ```bash
     docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d --wait \
       kafka waves-postgres waves-redis waves-auth waves-base \
       waves-trade waves-supply-chain waves-connector waves-stats \
       waves-task waves-gateway
     ```
   - 可选叠加文件：`deploy/docker-compose.demo.yml`（按需启动 `waves-demo:8093`）、`deploy/docker-compose.storage.yml`（本地 RustFS S3 对象存储）、`deploy/docker-compose.medusa-sync.yml`（Medusa 联调）。
   - 停止与清理：
     - `docker compose -f deploy/docker-compose.yml down`：停止并移除容器，保留命名卷。
     - `docker compose -f deploy/docker-compose.yml down -v`：停止容器并清空所有持久化数据卷（下次启动重新执行 `db/init/` 建库）。

2. **混合调试模式（`deploy/docker-compose.kafka.yml` + 宿主机 Gradle）**：
   ```bash
   # 1) 必须使用 JDK 25（字节码目标自动保持 21）
   export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal
   export PATH="$JAVA_HOME/bin:$PATH"

   # 2) 仅启动容器化 Kafka（宿主机通过 localhost:9092 连接）
   docker compose -f deploy/docker-compose.kafka.yml up -d

   # 3) 在独立终端按依赖顺序启动所需宿主机服务（默认 in-memory，无需预装 ~/.m2）
   ./gradlew :waves-trade:bootRun
   ```

3. **纯本地 `in-memory` 模式**：跳过第 2 步，直接按顺序执行 `./gradlew :<module>:bootRun` 即可。

---

### 2. 服务启动依赖顺序

本地宿主机按顺序启动时推荐遵循以下拓扑（`deploy/docker-compose.yml` 已配置 `depends_on` + `condition: service_healthy`）：

1. **基础设施**：`kafka`（9092/29092）、`waves-postgres`（5432，启用 `db` 时）、`waves-redis`（6379，会话、统计缓存与定时任务分布式锁）
2. **认证与基础数据**：`waves-auth`（8092/8080）、`waves-base`（8084/8080）
3. **交易与供应链模块化单体**：
   - `waves-trade`（8094/8080，薄壳聚合 `waves-trade/{goods,order}`）
   - `waves-supply-chain`（8095/8080，薄壳聚合 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`）
4. **连接器、统计与网关**：
   - `waves-connector`（8090/8080，`:waves-connector:sync-app:bootRun`，依赖 Kafka）
   - `waves-stats`（8089/8080，依赖 Kafka + Redis）
   - `waves-gateway`（8080/8080，统一入口，依赖 `waves-redis` 与 `waves-auth`）
5. **按需与支撑**：
   - `waves-task`（8091/8080）：通用导入/导出通过 `waves.task.save-invoker.base-url`（默认 `http://localhost:8080`，容器内 `http://waves-gateway:8080`）调用网关。
   - `waves-demo`（8093/8093）：按需演示编排器。
   - `waves-frontend`（容器 `80` / 本地 `pnpm dev` `5173`）：依赖 `waves-gateway`。
   - `prometheus`（9090） → `grafana`（3000）：采集 8 个常驻后端 `/actuator/prometheus`。

> - **权限上报与启动顺序解耦**：各业务服务启动后会异步退避重试向 `waves-auth`（`WAVES_AUTH_AUTH_SERVICE_URL`，容器内为 `http://waves-auth:8080`）上报本地 `BasePermission` 枚举；即使先于 `waves-auth` 启动也能自动补报。
> - **默认内置引导账号**（仅当 `sys_user` 为空时由 `AuthBootstrapInitializer` 初始化；可通过 `WAVES_AUTH_BOOTSTRAP_*_PASSWORD` 覆盖）：
>   - `admin` / `Admin@123456`（`ADMIN`，全量通配权限 `*`）
>   - `operator` / `Operator@123456`（`OPERATOR`，全部非 `iam:` 业务读写权限）
>   - `viewer` / `Viewer@123456`（`VIEWER`，全部非 `iam:` 业务 `:read` 只读权限）

---

### 3. 端口、Profile 与 `/actuator/health` 速查表

| 组件 / 部署单元 | 容器名 | 宿主机 / 容器端口 | 运行形态 | 本地默认 Profile | Compose Profile | 对应 DB | 健康检查 / 探测方式 |
|---|---|---|---|---|---|---|---|
| `waves-gateway` | `waves-gateway` | `8080` / `8080` | JVM JAR | YAML 默认（`localhost` 路由） | `docker` | 无 | `GET http://localhost:8080/actuator/health` |
| `waves-base` | `waves-base` | `8084` / `8080` | Native + JVM | `in-memory` | `db` | `waves_base` | `GET http://localhost:8084/actuator/health` |
| `waves-stats` | `waves-stats` | `8089` / `8080` | Native + JVM | `in-memory` | `db` | `waves_stats` | `GET http://localhost:8089/actuator/health` |
| `waves-connector` | `waves-connector` | `8090` / `8080` | JVM JAR | `in-memory` | `db` | `waves_connector` | `GET http://localhost:8090/actuator/health` |
| `waves-task` | `waves-task` | `8091` / `8080` | JVM JAR | `in-memory` | `db` | `waves_task` | `GET http://localhost:8091/actuator/health` |
| `waves-auth` | `waves-auth` | `8092` / `8080` | Native + JVM | `in-memory` | `db` | `waves_auth` | `GET http://localhost:8092/actuator/health` |
| `waves-demo`（按需） | `waves-demo` | `8093` / `8093` | JVM JAR | — | compose demo | 无 | `GET http://localhost:8093/actuator/health` |
| `waves-trade` | `waves-trade` | `8094` / `8080` | Native + JVM | `in-memory` | `db` | `waves_trade` | `GET http://localhost:8094/actuator/health` |
| `waves-supply-chain` | `waves-supply-chain` | `8095` / `8080` | Native + JVM | `in-memory` | `db` | `waves_supply_chain` | `GET http://localhost:8095/actuator/health` |
| `waves-frontend` | `waves-frontend` | `80`（开发 `5173`） | Nginx SPA | — | `/api/` 反代 | 无 | `curl -fsS -I http://127.0.0.1:80/` |
| `waves-postgres` | `waves-postgres` | `5432` | PostgreSQL 16 | — | 7 个独立数据库 | — | `docker exec waves-postgres pg_isready -U waves` |
| `waves-redis` | `waves-redis` | `6379` | Redis 7 AOF | — | 会话、统计缓存与定时任务分布式锁 | — | `docker exec waves-redis redis-cli ping` |
| `kafka` | `waves-kafka` | `9092` / `29092` | KRaft 单节点 | — | 事件总线 | — | `docker exec waves-kafka kafka-broker-api-versions --bootstrap-server kafka:29092 >/dev/null` |
| `prometheus` | `waves-prometheus` | `9090` | Prometheus | — | 抓取 8 后端 + `kafka-exporter` | — | `http://localhost:9090/targets` |
| `kafka-exporter` | `waves-kafka-exporter` | `9308` | Exporter | — | Kafka Consumer Lag | — | `http://localhost:9308/metrics` |
| `tempo` | `waves-tempo` | `3200` / `4318` | Tempo | — | OTLP 链路追踪（72h） | — | `http://localhost:3200/ready` |
| `loki` | `waves-loki` | `3100` | Loki | — | 结构化日志（7d） | — | `http://localhost:3100/ready` |
| `alloy` | `waves-alloy` | `12345` | Grafana Alloy | — | Docker JSON 日志采集 | — | `http://localhost:12345/-/ready` |
| `grafana` | `waves-grafana` | `3000` | Grafana | — | `admin` / `admin` | — | `http://localhost:3000` |

一键检查全部 8 个常驻后端服务健康状态（期望均输出 `{"status":"UP"}`）：

```bash
for svc_port in \
  "gateway:8080" "base:8084" "stats:8089" "connector:8090" \
  "task:8091" "auth:8092" "trade:8094" "supply-chain:8095"; do
  svc="${svc_port%%:*}"
  port="${svc_port##*:}"
  echo -n "waves-${svc} (:${port}): "
  curl -fsS "http://localhost:${port}/actuator/health"
  echo ""
done
```

> **关于 `/actuator/gateway/routes`**：Spring Cloud Gateway 4.2.0 默认仅暴露 `health`、`info`、`metrics`、`prometheus`，直接请求 `/actuator/gateway/routes` 会返回 `404`。如需临时查看运行时路由表，启动时追加 `--management.endpoint.gateway.access=read_only`。日常路由配置以 [`waves-gateway/src/main/resources/application.yml`](../waves-gateway/src/main/resources/application.yml)（**45 条路由**，含 **5 条** `/api/ops/waves-{base,trade,supply-chain,connector,stats}/**` 运维路由；容器环境对应 [`application-docker.yml`](../waves-gateway/src/main/resources/application-docker.yml)）为准。

---

## 二、本地 `db` Profile 切换指南

### 1. 单起 `waves-postgres` 与 7 库初始化矩阵

```bash
docker compose -f deploy/docker-compose.yml up -d --wait waves-postgres waves-redis
```

首次启动（`postgres-data` 数据卷为空）时，PostgreSQL 自动执行 `db/init/01-create-databases.sql` 与 `db/init/02-create-users.sql`，创建 **7 个独立 database** 与对应受限应用账号：

- **管理员超级账号**：`waves` / `waves-pwd`（用于 `psql` 管理与 `DatabaseFlywaySmokeTest` 巡检）。
- **7 个持久化部署单元库矩阵**（`waves-gateway`、`waves-demo` 无持久化库）：

| 部署单元 | Database | 应用账号 | 密码 | Flyway 迁移目录（及多流历史表） |
|---|---|---|---|---|
| `waves-auth` | `waves_auth` | `waves_auth_app` | `waves_auth_pwd` | `db/migration/waves-auth`（`V1`） |
| `waves-base` | `waves_base` | `waves_base_app` | `waves_base_pwd` | `db/migration/waves-base`（`V1`–`V6`） |
| `waves-trade` | `waves_trade` | `waves_trade_app` | `waves_trade_pwd` | primary: `db/migration/waves-goods`（`V1`–`V3`，`flyway_goods_schema_history`）<br/>strategy: `db/migration/waves-order`（`V1`–`V3`，`flyway_order_schema_history`） |
| `waves-supply-chain` | `waves_supply_chain` | `waves_supply_chain_app` | `waves_supply_chain_pwd` | primary: `db/migration/waves-inventory`（`V1`–`V8`，`flyway_inventory_schema_history`）<br/>strategy: `waves-purchase`（`V1`–`V3`）、`waves-transfer`（`V1`–`V5`）、`waves-logistics`（`V1`–`V2`）、`waves-settlement`（`V1`–`V3`），各自 `flyway_<domain>_schema_history` |
| `waves-connector` | `waves_connector` | `waves_connector_app` | `waves_connector_pwd` | `db/migration/waves-connector`（`V1`–`V7`） |
| `waves-stats` | `waves_stats` | `waves_stats_app` | `waves_stats_pwd` | `db/migration/waves-stats`（`V1`） |
| `waves-task` | `waves_task` | `waves_task_app` | `waves_task_pwd` | `db/migration/waves-task`（`V1`–`V3`） |

> **Outbox & DLT 统一 Flyway 表**：`outbox_event` 与 `dead_letter_event` 的 DDL 统一收敛在 `waves-eventing` classpath（`db/migration/waves-eventing/{outbox,dlt}/V1__*.sql`），由 `EventingFlywayAutoConfiguration` 使用独立历史表 `flyway_outbox_schema_history` 与 `flyway_dlt_schema_history`（`baselineVersion=0`）自动迁移。

核验库与账号已就绪：

```bash
docker exec waves-postgres psql -U waves -d postgres -c "\l"
docker exec waves-postgres psql -U waves -d postgres -c "\du"
```

---

### 2. 宿主机 `bootRun` 切换 `db` 必须覆盖的参数

各服务 `application-db.properties` / `.yml` 默认值面向容器网络（`waves-postgres:5432` 与 `/app/db/migration/...`），宿主机启动切 `db` 时需覆盖数据库连接、Flyway 路径与端口（避免全部抢占 `8080`）：

1. **多流模块化单体（`waves-trade` / `waves-supply-chain`）**——统一通过 `WAVES_FLYWAY_BASE_DIR` 覆盖根目录：
   ```bash
   # 以 waves-trade 为例（waves-supply-chain 同理，替换库名与端口）
   SPRING_PROFILES_ACTIVE=db \
   SERVER_PORT=8094 \
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/waves_trade \
   WAVES_FLYWAY_BASE_DIR="${PWD}/db/migration" \
   ./gradlew :waves-trade:bootRun
   ```
2. **单域服务（`waves-auth` / `waves-base` / `waves-connector` / `waves-stats` / `waves-task`）**——覆盖 `spring.flyway.locations` 为绝对路径 `${PWD}`：
   ```bash
   # 以 waves-base 为例；waves-connector 启动任务为 :waves-connector:sync-app:bootRun
   SPRING_PROFILES_ACTIVE=db \
   SERVER_PORT=8084 \
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/waves_base \
   SPRING_FLYWAY_LOCATIONS="filesystem:${PWD}/db/migration/waves-base" \
   ./gradlew :waves-base:bootRun
   ```
3. **直接运行打包产物 `java -jar`**：
   ```bash
   ./gradlew :waves-trade:bootJar
   SPRING_PROFILES_ACTIVE=db \
   SERVER_PORT=8094 \
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/waves_trade \
   WAVES_FLYWAY_BASE_DIR="${PWD}/db/migration" \
   java -jar waves-trade/build/libs/waves-trade.jar
   ```

> **注意**：不要写成 `in-memory,db`——`waves-trade`、`waves-supply-chain`、`waves-task` 等在 `application-in-memory.properties` 中排除了数据库或 Flyway 自动配置，混用会禁用持久化。

启动后验证健康状态与多流 Flyway 历史表：

```bash
curl -fsS http://localhost:8094/actuator/health
docker exec waves-postgres psql -U waves -d waves_trade \
  -c "SELECT version, description, script, checksum, success FROM flyway_goods_schema_history ORDER BY installed_rank;"
docker exec waves-postgres psql -U waves -d waves_trade \
  -c "SELECT version, description, script, checksum, success FROM flyway_order_schema_history ORDER BY installed_rank;"
```

---

### 3. 清库重建与 Flyway `validate` / checksum 冲突处理

- **全量重建 7 个库与账号**：
  ```bash
  docker compose -f deploy/docker-compose.yml down -v
  docker compose -f deploy/docker-compose.yml up -d --wait waves-postgres
  ```
- **仅清空并重建单个数据库**（注意重新授权对应 `waves_<svc>_app` schema 权限）：
  ```bash
  # 以 waves_trade 为例
  docker exec waves-postgres psql -U waves -d waves_trade \
    -c "DROP SCHEMA public CASCADE; CREATE SCHEMA public; GRANT ALL ON SCHEMA public TO waves_trade_app;"
  ```
- **排查 `Migration checksum mismatch` / `validate` 失败**：
  - **已合入或已执行的 `V*.sql` 严禁事后修改**：恢复原脚本，并通过新增 `V<n+1>__<desc>.sql` 演进表结构。
  - **严禁将 `spring.jpa.hibernate.ddl-auto` 改为 `update`/`create`**：全仓统一 `ddl-auto=validate`，`db/migration/waves-<domain>/V*.sql` 是唯一表结构真相。

---

## 三、DLT 死信排查与清理

### 1. 重试与死信策略（对齐 `EventingConsumerAutoConfiguration`）

- **重试策略**：`DefaultErrorHandler(DeadLetterPublishingRecoverer(kafkaTemplate), FixedBackOff(1000, 3))`。首次失败后间隔 **1000ms** 重试 **3 次**（共 4 次）。
- **死信投递**：4 次全部失败后投递至 **`<原Topic>-dlt`**（Spring Boot 3.4.2 / Spring Kafka 3.3.3 默认后缀）并提交原消费位点。[`KafkaDltSmokeTest`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/smoke/KafkaDltSmokeTest.kt) 同时兼容 `-dlt` 与 `.DLT`（大小写不敏感）。
- **多消费组归档白名单（`waves.eventing.dlt.archive.allowed-consumer-groups`）**：
  - `waves-trade`：`waves-goods,waves-order`
  - `waves-supply-chain`：`waves-inventory,waves-transfer,waves-settlement`
  - `waves-connector`：消费组统一为 `waves-connector`
  - `waves-stats`：消费组统一为 `waves-stats`
- **DLT 指标**：`waves_event_dlt_published_total{original_topic, exception}` 与 `waves_event_dlt_open_count{topic}`。

---

### 2. Outbox 与 DLT 运维（前端面板 + REST API，推荐优先使用）

- **前端运维工作台（推荐）**：以 `ADMIN` 登录前端，进入 **「系统工具 → 系统运维 → 事件与死信运维」**（`/ops/events`），可按部署单元筛选并执行 DLT 单条/批量重放、忽略与 `DEAD` Outbox 重试。
- **REST API**：网关 `/api/ops/**` 收口为 **5 条**路由：`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-connector`、`waves-stats`（仅 `ADMIN` 可访问）：

```bash
# 1. 登录获取 ADMIN Bearer Token
TOKEN=$(curl -fsS -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123456"}' | jq -r '.data.token')

# 1.1 动态发现已启用 Outbox/DLT 的服务与 Topic 清单（网关聚合各下游 /api/ops/<service>/metadata）
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/events/catalog"

# 2. 查看并重试 DEAD 状态 Outbox 事件（可选：waves-base / waves-trade / waves-supply-chain / waves-connector）
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-trade/outbox?status=DEAD&page=0&size=20"
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-trade/outbox/123/retry"

# 3. 查看并人工重放 / 忽略 DLT 死信（可选：waves-trade / waves-supply-chain / waves-connector / waves-stats）
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-trade/dlt?status=OPEN&page=0&size=20"
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-trade/dlt/45"
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-trade/dlt/45/replay"
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"ids":[45,46]}' "http://localhost:8080/api/ops/waves-trade/dlt/replay-batch"
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"note":"确认脏数据已作废"}' "http://localhost:8080/api/ops/waves-trade/dlt/47/ignore"
```

---

### 3. 全链路追踪（Tempo）与结构化日志（Loki / JSON）排查

1. 所有 HTTP 响应均在响应头返回 **`X-Trace-Id`**（32 位十六进制），跨 Kafka Outbox / Async `TaskExecutor` 自动经 W3C `traceparent` 串联。
2. 打开 Grafana（`http://localhost:3000`，`admin` / `admin`）→ **Explore**：在 **Tempo** 与 **Loki** 间双向跳转排查：
   ```logql
   {service="waves-trade"} | traceId="<32位traceId>"
   {compose_service=~"waves-.*", level="ERROR"}
   ```
3. 宿主机兜底查询：
   ```bash
   docker compose -f deploy/docker-compose.yml logs --no-log-prefix waves-gateway waves-trade waves-supply-chain \
     | jq -R 'fromjson? | select(.traceId == "<32位traceId>") | {service:.service, level, logger:.logger_name, msg:.message}'
   ```

---

### 4. 全仓消费组、Topic 与 DLT 对照表

全仓共 **40 个 `@KafkaListener`**，按部署单元与消费组归属如下：

| 部署单元 | `group-id` | 订阅 Topic（对应 `<Topic>-dlt`） |
|---|---|---|
| `waves-trade`（`goods`） | `waves-goods` | `PlatformProductSynced`、`GoodsPublishCompleted` |
| `waves-trade`（`order`） | `waves-order` | `PlatformOrderReceived`、`GoodsListingChanged` |
| `waves-supply-chain`（`inventory`） | `waves-inventory` | `ShipmentCompleted`、`InventoryAvailableChanged`、`GoodsListingChanged`、`TransferCompleted`、`PurchaseCostAdjusted` |
| `waves-supply-chain`（`transfer`） | `waves-transfer` | 跨服务：`ShipmentCompleted`；域内（9 类）：`TransferOrderConfirmed`、`TransferFulfillmentCreated`、`TransferFulfillmentMemberAdded`、`TransferFulfillmentDispatched`、`TransferFulfillmentPacked`、`TransferFulfillmentTransported`、`TransferFulfillmentDelivered`、`TransferFulfillmentCancelled`、`TransferOrderCancelled` |
| `waves-supply-chain`（`settlement`） | `waves-settlement` | `PurchaseInboundSettlementRequested`、`PurchaseReturnSettlementRequested`、`ShipmentFreightSettlementRequested`、`SalesOrderReceivableRequested`、`SettlementAdjustmentRequested` |
| `waves-connector`（`sync-app`） | `waves-connector` | `SellableInventoryReportRequested`、`SalesPackageHandedOver`、`SalesOrderCancelled`、`GoodsListingChanged`、`SalesOrderSkuMissing`、`GoodsPublishRequested`、`ShopSecretConfigChanged` |
| `waves-stats` | `waves-stats` | `PlatformOrderReceived`、`SalesOrderReceivableRequested`、`InventoryCostChanged`、`PurchaseInboundSettlementRequested`、`PurchaseReturnSettlementRequested`、`SettlementAdjustmentRequested`、`ShipmentFreightSettlementRequested`、`ShipmentCompleted`、`TransferCompleted` |

---

### 5. `docker exec waves-kafka` 兜底 CLI 命令

> `confluentinc/cp-kafka:7.7.0` 镜像中的 CLI 命令无 `.sh` 后缀，容器内统一使用 `--bootstrap-server kafka:29092`。

```bash
# 1. 列出所有 DLT Topic（兼容 -dlt 与 .DLT）
docker exec waves-kafka kafka-topics --bootstrap-server kafka:29092 --list \
  | grep -iE '(-dlt|\.dlt)$' || echo "无 DLT Topic"

# 2. 查看指定 DLT Topic 的起始（-2）与最新（-1）offset
DLT_TOPIC=PlatformOrderReceived-dlt
docker exec waves-kafka kafka-get-offsets --bootstrap-server kafka:29092 --topic "$DLT_TOPIC" --time -2
docker exec waves-kafka kafka-get-offsets --bootstrap-server kafka:29092 --topic "$DLT_TOPIC" --time -1

# 3. 查看业务消费组 Lag
docker exec waves-kafka kafka-consumer-groups --bootstrap-server kafka:29092 --describe --group waves-order

# 4. 打印死信消息体与异常头
docker exec waves-kafka kafka-console-consumer \
  --bootstrap-server kafka:29092 \
  --topic "$DLT_TOPIC" \
  --from-beginning \
  --property print.timestamp=true \
  --property print.partition=true \
  --property print.offset=true \
  --property print.key=true \
  --property print.headers=true \
  --timeout-ms 5000 || true

# 5. 清理过期死信（截断至 high watermark）
docker exec -i waves-kafka sh -c \
  'cat > /tmp/delete-dlt.json && kafka-delete-records --bootstrap-server kafka:29092 --offset-json-file /tmp/delete-dlt.json && rm -f /tmp/delete-dlt.json' <<'EOF'
{
  "partitions": [
    { "topic": "PlatformOrderReceived-dlt", "partition": 0, "offset": -1 }
  ],
  "version": 1
}
EOF

# 6. 复验 DLT 净度
./gradlew :waves-test:test -PtestTags=db-smoke --tests '*KafkaDltSmokeTest'
```

重投死信时务必保留 `__TypeId__` Header 并去除 `kafka_dlt-*` 历史异常头。

---

## 四、常见故障速查表

| 现象 | 根因 | 处理方案 |
|---|---|---|
| `./gradlew` 报错 JDK/字节码版本不匹配 | `JAVA_HOME` 不是 JDK 25 | `export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal`（字节码目标由根 `build.gradle.kts` 保持 21，禁止设 `java.toolchain.languageVersion = 21`） |
| Gradle 或 Docker 内拉取依赖超时 | 直连 Maven Central 较慢或断流 | 设置环境变量 `WAVES_MAVEN_MIRROR`（或 Docker `--build-arg WAVES_MAVEN_MIRROR=...`）指向镜像源 |
| 宿主机 `bootRun` 切 `db` 报 Flyway 找不到目录或缺少表 | 默认 `locations` 指向容器内 `/app/db/migration/...` | `waves-trade` / `waves-supply-chain` 传 `WAVES_FLYWAY_BASE_DIR="${PWD}/db/migration"`；单域服务传 `SPRING_FLYWAY_LOCATIONS="filesystem:${PWD}/db/migration/waves-<svc>"` |
| 重建某后端容器后经网关访问报 `502` / `503` | Spring Cloud Gateway 缓存后端容器旧 IP（前端 Nginx 配了 `resolver 127.0.0.11 valid=5s` 无需重启） | `docker compose -f deploy/docker-compose.yml restart waves-gateway` |
| Kafka 连接超时或连错端口 | 混淆宿主机 `9092` 与容器内 `29092` | 宿主机进程与 `waves-test` 连 `localhost:9092`；容器内服务与 `docker exec waves-kafka` 连 `kafka:29092` |
| 容器中 `waves-task` 导入/预检查报 `7006` 或「已存在」检不出 | `waves.task.save-invoker.base-url` 默认指向 `localhost:8080` | compose 必须配置 `WAVES_TASK_SAVE_INVOKER_BASE_URL: http://waves-gateway:8080` |
| E2E / `db-smoke` 出现多余 `MOCK-*` 销售订单或 `PlatformOrderReceived-dlt` | compose 默认开启 `waves-connector` Mock 拉单 | 叠加 `deploy/docker-compose.e2e.yml` 启动 |
| API 返回 `401` 或写请求返回 `403` | 未登录/会话过期、缺少 `X-Requested-With: WavesUI` CSRF 头、或直连服务未带签名 `X-Waves-Auth-Context` | 经网关携带 Cookie/Bearer Token；直连服务开启鉴权时需签名头 |
| 登录提示账号锁定（`8003`） | 连续 5 次密码错误触发 Redis 15 分钟锁定 | 等待过期，或由管理员在 `/system/users` 解除锁定 |
| `/system/roles` 权限树缺少某服务权限 | 未注入一致的 `WAVES_AUTH_INTERNAL_SECRET` 或 `WAVES_AUTH_AUTH_SERVICE_URL` 不可达 | 确认容器内 `WAVES_AUTH_AUTH_SERVICE_URL=http://waves-auth:8080` 且密钥一致，检查 `PermissionReporter` 日志 |
| 本地同时构建多个 Native 镜像触发 OOM | 五合一 / 二合一 Native 单次编译峰值 `~8–10 GiB` | 本机串行构建；CI 中通过 `NATIVE_PARALLELISM=4` 与 `NATIVE_MAX_HEAP=10g` 控制峰值 |

---

## 五、冒烟与 E2E 复跑指引

### 1. 本地复跑标准流程（`waves-test`）

1. **启动全栈后端 E2E 容器（关闭 Mock 拉单）**：
   ```bash
   export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal
   ./scripts/docker-build.sh --backend
   docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d --wait --wait-timeout 360 \
     kafka waves-postgres waves-redis waves-auth waves-base \
     waves-trade waves-supply-chain waves-connector waves-stats \
     waves-task waves-gateway
   ```

2. **四档测试命令**：
   - **底座单测**（无需启动容器）：
     ```bash
     ./gradlew :waves-test:test
     ```
   - **网关与 RBAC / 可观测性冒烟**（4 组 `@Tag("smoke")`）：
     ```bash
     ./gradlew :waves-test:test -PtestTags=smoke
     ```
   - **`db` profile 持久化冒烟**（`@Tag("db-smoke")`，7 库 Flyway 历史、Kafka DLT 净度、持久化读写）：
     ```bash
     # 一键全过
     ./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=all

     # 两段式跨容器重启复读校验（与 .github/workflows/e2e.yml 一致；seed 长度 <= 29）
     SEED="local-$(date +%s)"
     ./gradlew :waves-test:test -PtestTags=db-smoke \
       --tests '*DatabaseFlywaySmokeTest' --tests '*PersistenceVerifySmokeTest' \
       -Dsmoke.phase=seed -Dsmoke.seed.code="$SEED"

     docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml restart \
       waves-auth waves-trade waves-supply-chain waves-gateway

     ./gradlew :waves-test:test -PtestTags=db-smoke \
       --tests '*PersistenceVerifySmokeTest' --tests '*KafkaDltSmokeTest' \
       -Dsmoke.phase=verify -Dsmoke.seed.code="$SEED"
     ```
   - **全量 E2E 集成套件**（14 组 `@Tag("integration")`）：
     ```bash
     ./gradlew :waves-test:test -PtestTags=integration
     ./gradlew :waves-test:test -PtestTags=integration -Duse.gateway=true
     ./gradlew :waves-test:test -PtestTags=db-smoke --tests '*KafkaDltSmokeTest'
     ```

### 2. `waves-test` 常用系统属性覆盖速查

定义见 [`ServiceUrls.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt) 与 [`SmokeConfig.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/SmokeConfig.kt)：

| 属性 | 默认值 | 说明 |
|---|---|---|
| `-Duse.gateway` | `false` | 设为 `true` 时将全部业务域请求路由至 `gateway.url` |
| `-Dgateway.url` | `http://localhost:8080` | 网关地址 |
| `-Dtrade.url` / `-Dsupply-chain.url` / `-Dconnector.url` | `:8094` / `:8095` / `:8090` | 覆盖合并后部署单元基址 |
| `-Dauth.url` / `-Dbase.url` / `-Dstats.url` / `-Dtask.url` | `:8092` / `:8084` / `:8089` / `:8091` | 覆盖独立服务基址 |
| `-Dgoods.url` / `-Dorder.url` | 回退至 `trade.url` | 单独覆盖交易子域基址 |
| `-Dinventory.url` / `-Dpurchase.url` / `-Dtransfer.url` / `-Dlogistics.url` / `-Dsettlement.url` | 回退至 `supply-chain.url` | 单独覆盖供应链子域基址 |
| `-Dorder-sync.url` | 回退至 `connector.url` | 兼容覆盖连接器基址 |
| `-Dpg.host` / `-Dpg.port` / `-Dpg.user` / `-Dpg.password` / `-Dpg.admin.db` | `localhost` / `5432` / `waves` / `waves-pwd` / `waves` | PostgreSQL 连接参数 |
| `-Dkafka.bootstrap.servers` | `localhost:9092` | `KafkaDltSmokeTest` 连接的 Kafka 地址 |
| `-Dsmoke.phase` | `all` | `PersistenceVerifySmokeTest` 阶段：`seed` / `verify` / `all` |
| `-Dsmoke.seed.code` | 随机生成（`all` 时） | `seed`/`verify` 两段式必填，长度 `<= 29` 字符 |

### 3. CI 自动化复跑与产物排查（`.github/workflows/e2e.yml`）

- **自动调度**：每日 UTC 19:00（北京时间次日 03:00）对 `main` 执行全量 `smoke` + `db-smoke`（重启 `waves-auth waves-trade waves-supply-chain waves-gateway`）+ `integration` + DLT 净度复核。
- **手动触发**：
  ```bash
  gh workflow run e2e.yml -f suite=all -f use_gateway=false
  gh run list --workflow=e2e.yml --limit 5
  ```
- **失败产物下载**：每次运行均上传 `e2e-junit-reports` 与 `e2e-container-logs`，保留 14 天，可通过 `gh run download <run-id>` 拉取定位。
