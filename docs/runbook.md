# Waves 运维与排障运行手册（Runbook）

> 本文档是 Waves 日常启动、环境切换、Kafka 死信排查、常见故障处置与 E2E 回归复跑的单一事实源（对应路线图阶段 0「补充运行手册」，#63）。

---

## 一、启动顺序与运行模式

### 1. 三种运行模式对比

| 模式 | 适用场景 | 持久化 | Kafka | 启动入口 |
|------|----------|--------|-------|----------|
| **全容器化（`db`，推荐）** | 联调全栈、持久化验证、E2E 回归、前端联调 | PostgreSQL 16 + Flyway（9 个独立库）+ Redis 7（会话与授权缓存） | 容器内 `kafka:29092` | `docker compose -f deploy/docker-compose.yml up -d`（E2E 叠加 `-f deploy/docker-compose.e2e.yml`） |
| **混合调试（Kafka 容器 + 宿主机服务）** | 本地 IDE / Maven 单步调试跨聚合、结算、订单同步等异步链路 | 默认 `in-memory`（可选单起 `waves-postgres` 切 `db`） | 容器暴露 `localhost:9092` | `docker compose -f deploy/docker-compose.kafka.yml up -d` + 宿主机 `./mvnw` |
| **纯本地 `in-memory`** | 快速开发、单服务同步 HTTP 接口调试 | JVM 堆内 `ConcurrentHashMap`，重启清空 | 无（异步链路不可用） | 宿主机 `./mvnw -f <svc>/pom.xml spring-boot:run` |

> **纯本地无 Kafka 限制**：未启动 Kafka 时，商品、采购下单、手工出入库、纯同步订单/运单创建可正常运行；但 `waves-order-sync` 拉单、`waves-settlement` 结算事件消费、`waves-inventory`/`waves-transfer` 消费 `ShipmentCompleted` 签收、以及 `waves-transfer` 跨聚合事件联动会因无法投递/消费 Kafka 消息而阻塞或不可用。

#### 模式启动速查

1. **全容器化模式（`db`）**：
   ```bash
   # 首次构建前准备 Maven settings（deploy/docker/maven-settings.xml 已加入 .gitignore）
   mkdir -p deploy/docker
   cp ~/.m2/settings.xml deploy/docker/maven-settings.xml   # 无私服配置时：echo '<settings/>' > deploy/docker/maven-settings.xml

   # 构建基础构建镜像 waves-base:local 与全部 12 个服务镜像（11 后端 + 前端；切勿使用 docker compose build --parallel）
   ./scripts/docker-build.sh --all

   # 启动全栈（含 Kafka + PostgreSQL + Redis + Prometheus + Grafana + 11 后端 + 前端）
   docker compose -f deploy/docker-compose.yml up -d
   docker compose -f deploy/docker-compose.yml ps
   ```
   - 仅运行后端 E2E/冒烟栈（关闭 `waves-order-sync` 每 5s 定时 Mock 拉单，避免污染数据或产生 DLT 死信）：
     ```bash
     docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d --wait \
       kafka waves-postgres waves-redis waves-auth \
       waves-goods waves-inventory waves-logistics waves-transfer \
       waves-order waves-settlement waves-purchase waves-order-sync \
       waves-task waves-gateway
     ```
   - 停止与清理：
     - `docker compose -f deploy/docker-compose.yml down`：停止并移除容器，保留数据库/Kafka/监控命名卷。
     - `docker compose -f deploy/docker-compose.yml down -v`：停止容器并清空所有持久化数据卷（下次启动将重新执行 `db/init/` 建库）。

2. **混合调试模式（`deploy/docker-compose.kafka.yml` + 宿主机服务）**：
   ```bash
   # 1) 必须使用 JDK 21
   export JAVA_HOME=/path/to/jdk-21
   export PATH="$JAVA_HOME/bin:$PATH"

   # 2) 按序安装共享模块到本地 ~/.m2（仓库根目录无 pom.xml）
   for m in waves-bom waves-common waves-eventing clients; do
     ./mvnw -f "$m/pom.xml" install -DskipTests
   done

   # 3) 仅启动容器化 Kafka（宿主机通过 localhost:9092 连接）
   docker compose -f deploy/docker-compose.kafka.yml up -d

   # 4) 在独立终端按依赖顺序启动所需宿主机服务（默认 in-memory）
   ./mvnw -f waves-goods/pom.xml spring-boot:run
   ```

3. **纯本地 `in-memory` 模式**：跳过上方第 3 步 `docker compose -f deploy/docker-compose.kafka.yml up -d`，仅按顺序启动需要调试的服务即可。

---

### 2. 服务启动依赖顺序

由于业务服务之间存在 Feign 同步调用与健康检查依赖（`deploy/docker-compose.yml` 中已全部配置 `depends_on` + `condition: service_healthy`），本地宿主机按顺序启动时必须遵守以下拓扑：

1. **基础设施**：`kafka`（9092/29092）、`waves-postgres`（5432，启用 `db` 时）、`waves-redis`（6379，`db`/Redis 会话模式）
2. **认证中心**：`waves-auth`（8092，提供登录/会话校验、`BasePermission` 权限同步与 IAM 接口）
3. **基础域**：`waves-goods`（8081） → 并行启动 `waves-inventory`（8086）、`waves-logistics`（8088）
4. **核心业务域**：并行启动 `waves-purchase`（8085）、`waves-order`（8082）、`waves-transfer`（8087）
5. **下游与网关**：`waves-settlement`（8083） → `waves-gateway`（8080，统一入口，依赖 `waves-redis` 与 `waves-auth`）
6. **按需/支撑与监控**：
   - `waves-task`（8091）：依赖 `waves-goods`，且通用导入/导出通过 `waves.task.save-invoker.base-url`（默认 `http://localhost:8080`，容器内 `http://waves-gateway:8080`）调用网关。
   - `waves-order-sync`（8090）：依赖 `kafka` 与 `waves-goods`。
   - `waves-frontend`（容器 `80` / 本地开发 `pnpm dev` `5173`）：依赖 `waves-gateway`。
   - `prometheus`（9090） → `grafana`（3000）：采集 11 个后端 Actuator `/actuator/prometheus`。

> - `waves-base`（8084）目前是非可运行共享库占位模块（无 `main` 启动类）；网关已预留 `/api/base/**` 路由至 `localhost:8084`（容器内请求会返回 `502`）。
> - **权限上报与启动顺序解耦**：各业务服务启动后会异步退避重试向 `waves-auth`（`waves.auth.auth-service-url`）上报本地 `BasePermission` 枚举；即使业务服务先于 `waves-auth` 启动也能自动补报同步。
> - **默认内置引导账号**（仅当 `sys_user` 为空时由 `AuthBootstrapInitializer` 初始化；可通过 `WAVES_AUTH_BOOTSTRAP_*_PASSWORD` 覆盖）：
>   - `admin` / `Admin@123456`（`ADMIN`，全量通配权限 `*`）
>   - `operator` / `Operator@123456`（`OPERATOR`，自动授予全部非 `iam:` 业务读写权限）
>   - `viewer` / `Viewer@123456`（`VIEWER`，自动授予全部非 `iam:` 业务 `:read` 只读权限）

---

### 3. 端口、Profile 与 `/actuator/health` 速查表

| 组件 / 服务 | 容器名 | 宿主机端口 | 本地默认 Profile | Compose Profile | 对应 DB | 健康检查 / 探测方式 |
|---|---|---|---|---|---|---|
| `waves-gateway` | `waves-gateway` | `8080` | YAML 默认（`localhost` 路由） | `docker` | 无 | `GET http://localhost:8080/actuator/health` |
| `waves-goods` | `waves-goods` | `8081` | `in-memory` | `db` | `waves_goods` | `GET http://localhost:8081/actuator/health` |
| `waves-order` | `waves-order` | `8082` | `in-memory` | `db` | `waves_order` | `GET http://localhost:8082/actuator/health` |
| `waves-settlement` | `waves-settlement` | `8083` | `in-memory` | `db` | `waves_settlement` | `GET http://localhost:8083/actuator/health` |
| `waves-base` | — | `8084`（占位） | 无启动类 | — | 无 | — |
| `waves-purchase` | `waves-purchase` | `8085` | `in-memory` | `db` | `waves_purchase` | `GET http://localhost:8085/actuator/health` |
| `waves-inventory` | `waves-inventory` | `8086` | `in-memory` | `db` | `waves_inventory` | `GET http://localhost:8086/actuator/health` |
| `waves-transfer` | `waves-transfer` | `8087` | `in-memory` | `db` | `waves_transfer` | `GET http://localhost:8087/actuator/health` |
| `waves-logistics` | `waves-logistics` | `8088` | `in-memory` | `db` | `waves_logistics` | `GET http://localhost:8088/actuator/health` |
| `waves-order-sync` | `waves-order-sync` | `8090` | `in-memory` | 无持久化库（默认开启 Mock） | 无 | `GET http://localhost:8090/actuator/health` |
| `waves-task` | `waves-task` | `8091` | `in-memory` | `db` | `waves_task` | `GET http://localhost:8091/actuator/health` |
| `waves-auth` | `waves-auth` | `8092` | `in-memory` | `db` | `waves_auth` | `GET http://localhost:8092/actuator/health` |
| `waves-frontend` | `waves-frontend` | `80`（开发 `5173`） | — | Nginx SPA + `/api/` 反代 | 无 | `curl -fsS -I http://127.0.0.1:80/` |
| `waves-postgres` | `waves-postgres` | `5432` | — | PostgreSQL 16 | 9 个业务与认证库 | `docker exec waves-postgres pg_isready -U waves` |
| `waves-redis` | `waves-redis` | `6379` | — | Redis 7 AOF | 会话与授权缓存 | `docker exec waves-redis redis-cli ping` |
| `kafka` | `waves-kafka` | `9092`（宿主）/ `29092`（容器内） | — | KRaft 单节点 | — | `docker exec waves-kafka kafka-broker-api-versions --bootstrap-server kafka:29092 >/dev/null` |
| `prometheus` | `waves-prometheus` | `9090` | — | 抓取 11 个后端 `/actuator/prometheus` + `kafka-exporter` | — | `http://localhost:9090/targets` |
| `kafka-exporter` | `waves-kafka-exporter` | `9308` | — | 暴露 Kafka Consumer Group Lag 指标 | — | `http://localhost:9308/metrics` |
| `tempo` | `waves-tempo` | `3200` / `4318` | — | OpenTelemetry OTLP 链路追踪存储（72h 本地保留） | — | `http://localhost:3200/ready` |
| `loki` | `waves-loki` | `3100` | — | 结构化日志存储（TSDB v13，7 天保留） | — | `http://localhost:3100/ready` |
| `alloy` | `waves-alloy` | `12345` | — | Grafana Alloy Docker 容器日志采集（自动解析 `logstash` JSON + `traceId`） | — | `http://localhost:12345/-/ready` |
| `grafana` | `waves-grafana` | `3000` | — | `admin` / `admin`（预置 Prometheus + Tempo + Loki + 2 套看板） | — | `http://localhost:3000` |

一键检查全部 11 个后端服务健康状态（期望均输出 `{"status":"UP"}`）：

```bash
for svc_port in \
  "gateway:8080" "goods:8081" "order:8082" "settlement:8083" \
  "purchase:8085" "inventory:8086" "transfer:8087" "logistics:8088" \
  "order-sync:8090" "task:8091" "auth:8092"; do
  svc="${svc_port%%:*}"
  port="${svc_port##*:}"
  echo -n "waves-${svc} (:${port}): "
  curl -fsS "http://localhost:${port}/actuator/health"
  echo ""
done
```

> **关于 `/actuator/gateway/routes`**：虽然 `waves-gateway/src/main/resources/application.yml` 中 `management.endpoints.web.exposure.include` 包含 `gateway`，但 Spring Cloud Gateway 4.2.0（Spring Boot 3.4.2）的 `GatewayControllerEndpoint` 标注了 `enableByDefault = false`，默认仅暴露 `health`、`info`、`metrics`、`prometheus` 4 个端点，直接请求 `/actuator/gateway/routes` 会返回 `404`。如需临时查看运行时路由表，请在启动参数追加 `--management.endpoint.gateway.access=read_only`（或 `--management.endpoint.gateway.enabled=true`）；日常路由配置以 [`waves-gateway/src/main/resources/application.yml`](../waves-gateway/src/main/resources/application.yml)（41 条路由，含 6 条 `/api/ops/waves-*` 运维路由，容器环境对应 [`application-docker.yml`](../waves-gateway/src/main/resources/application-docker.yml)）为准。

---

## 二、本地 `db` Profile 切换指南

### 1. 单起 `waves-postgres` 与 9 库初始化矩阵

如果只需在宿主机用 `./mvnw spring-boot:run` 调试单个或少数服务并连接 PostgreSQL，可仅启动数据库容器（若同步调试认证中心持久化会话，可一并启动 `waves-redis`）：

```bash
docker compose -f deploy/docker-compose.yml up -d --wait waves-postgres waves-redis
```

首次启动（`postgres-data` 数据卷为空）时，PostgreSQL 会自动执行 `db/init/01-create-databases.sql` 与 `db/init/02-create-users.sql`，创建 9 个独立 database、9 个受限应用账号及 `GRANT ALL ON SCHEMA public`（PostgreSQL 15+ 不再默认给 `PUBLIC` 授予 `public` schema 创建权限）：

- **管理员超级账号**：`waves` / `waves-pwd`（用于全库排查、执行 `psql` 管理与 `DatabaseFlywaySmokeTest` 巡检）。
- **9 个持久化服务库矩阵**（`waves-gateway`、`waves-order-sync` 无持久化数据库）：

| 服务 | Database | 应用账号 | 密码 | Flyway 迁移目录 |
|---|---|---|---|---|
| `waves-auth` | `waves_auth` | `waves_auth_app` | `waves_auth_pwd` | `db/migration/waves-auth`（`V1`） |
| `waves-goods` | `waves_goods` | `waves_goods_app` | `waves_goods_pwd` | `db/migration/waves-goods`（`V1`） |
| `waves-inventory` | `waves_inventory` | `waves_inventory_app` | `waves_inventory_pwd` | `db/migration/waves-inventory`（`V1`） |
| `waves-logistics` | `waves_logistics` | `waves_logistics_app` | `waves_logistics_pwd` | `db/migration/waves-logistics`（`V1`） |
| `waves-order` | `waves_order` | `waves_order_app` | `waves_order_pwd` | `db/migration/waves-order`（`V1`） |
| `waves-purchase` | `waves_purchase` | `waves_purchase_app` | `waves_purchase_pwd` | `db/migration/waves-purchase`（`V1`） |
| `waves-settlement` | `waves_settlement` | `waves_settlement_app` | `waves_settlement_pwd` | `db/migration/waves-settlement`（`V1`） |
| `waves-task` | `waves_task` | `waves_task_app` | `waves_task_pwd` | `db/migration/waves-task`（`V1`–`V3`） |
| `waves-transfer` | `waves_transfer` | `waves_transfer_app` | `waves_transfer_pwd` | `db/migration/waves-transfer`（`V1`–`V5`） |

> **Outbox & DLT 统一 Flyway 表**：`outbox_event`（Producer 4 库：`waves_order`、`waves_purchase`、`waves_logistics`、`waves_transfer`）与 `dead_letter_event`（Consumer 4 库：`waves_inventory`、`waves_order`、`waves_settlement`、`waves_transfer`）的 DDL 统一收敛在 `waves-eventing` classpath（`db/migration/waves-eventing/{outbox,dlt}/V1__*.sql`），由 `EventingFlywayAutoConfiguration` 使用独立历史表 `flyway_outbox_schema_history` 与 `flyway_dlt_schema_history`（`baselineVersion=0`）自动迁移，避免跨业务服务复制脚本或与业务 `flyway_schema_history` 冲突。

核验库与账号已就绪：

```bash
docker exec waves-postgres psql -U waves -d postgres -c "\l"
docker exec waves-postgres psql -U waves -d postgres -c "\du"
```

---

### 2. 宿主机 `spring-boot:run` 切换 `db` 必须覆盖的参数

各服务 `application-db.properties` 中的默认值面向容器网络（`waves-postgres:5432` 与容器内路径 `/app/db/migration/waves-<svc>`），在宿主机直接执行 `spring-boot:run` 切 `db` 时必须覆盖以下 3 个参数：

1. `--spring.profiles.active=db`
   - **重要**：不要写成 `in-memory,db`——`waves-goods` 与 `waves-task` 在 `application-in-memory.properties` 中排除了 `DataSourceAutoConfiguration`、`HibernateJpaAutoConfiguration`、`JpaRepositoriesAutoConfiguration`、`FlywayAutoConfiguration`，混用 `in-memory` 会禁用数据库自动配置。
2. `--spring.datasource.url=jdbc:postgresql://localhost:5432/waves_<svc>`
   - 账号与密码已在各自 `application-db.properties` 中预置为 `waves_<svc>_app` / `waves_<svc>_pwd`，无需重复传入。
3. `--spring.flyway.locations=filesystem:./db/migration/waves-<svc>`

> **实测关键避坑（工作目录差异）**：通过 `./mvnw -f waves-<svc>/pom.xml spring-boot:run` 启动时，`spring-boot-maven-plugin` fork 出的 JVM 默认工作目录是**子模块目录** `waves-<svc>/`（而非仓库根目录；且 `-Dspring-boot.run.workingDirectory=.` 仍会被 Maven 解析为子模块目录 `waves-<svc>/`）。直接传入裸相对路径 `filesystem:./db/migration/waves-<svc>` 会导致 Flyway 报错 `Skipping filesystem location: ./db/migration/waves-<svc> (not found)`，并创建空 `flyway_schema_history` 后在 Hibernate `ddl-auto=validate` 阶段因缺少表而启动失败。

请使用以下两种**经实测验证**的启动方式之一（在仓库根目录执行，以 `waves-goods` 为例）：

- **方式 A（显式将 JVM 工作目录设为仓库根 `$PWD`，配合 `filesystem:./db/migration/...`）**：
  ```bash
  ./mvnw -f waves-goods/pom.xml spring-boot:run \
    -Dspring-boot.run.workingDirectory="$PWD" \
    -Dspring-boot.run.arguments="--spring.profiles.active=db --spring.datasource.url=jdbc:postgresql://localhost:5432/waves_goods --spring.flyway.locations=filesystem:./db/migration/waves-goods"
  ```
- **方式 B（在 `flyway.locations` 中使用绝对路径 `${PWD}`，不受子进程工作目录影响）**：
  ```bash
  ./mvnw -f waves-goods/pom.xml spring-boot:run \
    -Dspring-boot.run.arguments="--spring.profiles.active=db --spring.datasource.url=jdbc:postgresql://localhost:5432/waves_goods --spring.flyway.locations=filesystem:${PWD}/db/migration/waves-goods"
  ```
- **等价环境变量写法**（适合先打 jar 包 `java -jar` 或在 IDE Run Configuration 中配置）：
  ```bash
  SPRING_PROFILES_ACTIVE=db \
  SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/waves_goods \
  SPRING_FLYWAY_LOCATIONS=filesystem:${PWD}/db/migration/waves-goods \
  java -jar waves-goods/target/waves-goods-0.0.1-SNAPSHOT.jar
  ```

启动后验证健康状态与 Flyway 迁移历史：

```bash
curl -fsS http://localhost:8081/actuator/health
docker exec waves-postgres psql -U waves -d waves_goods \
  -c "SELECT version, description, script, checksum, success, installed_on FROM flyway_schema_history ORDER BY installed_rank;"
```

---

### 3. 清库重建与 Flyway `validate` / checksum 冲突处理

- **全量重建 9 个服务库与账号**（清空所有业务与认证表、迁移历史及 Kafka/Redis 卷）：
  ```bash
  docker compose -f deploy/docker-compose.yml down -v
  docker compose -f deploy/docker-compose.yml up -d --wait waves-postgres
  ```
  > 仅重启 `waves-postgres` 而不加 `-v` 删除数据卷时，`postgres-data` 非空，`/docker-entrypoint-initdb.d`（`db/init/`）不会再次执行。

- **仅清空并重建单个业务库**（不影响其余 7 个库，重建后重启对应服务即可由 Flyway 自动建表；注意重新授予对应 `waves_<svc>_app` schema 权限）：
  ```bash
  # 以 waves_goods 为例，其他服务按表替换库名与账号名（waves_<svc> / waves_<svc>_app）
  docker exec waves-postgres psql -U waves -d waves_goods \
    -c "DROP SCHEMA public CASCADE; CREATE SCHEMA public; GRANT ALL ON SCHEMA public TO waves_goods_app;"
  ```

- **排查 Flyway `Migration checksum mismatch` / `validate` 失败**：
  1. 查询历史记录定位冲突版本号与脚本：
     ```bash
     docker exec waves-postgres psql -U waves -d waves_<svc> \
       -c "SELECT installed_rank, version, description, script, checksum, success FROM flyway_schema_history ORDER BY installed_rank;"
     ```
  2. **处理原则**：
     - **已合入或已执行的 `V*.sql` 严禁事后修改**：本地误改了历史 `V*.sql` 内容会触发 `checksum mismatch`；应恢复原 `V*.sql` 文件，并通过新增 `V<n+1>__<desc>.sql` 演进表结构。
     - **本地开发未提交阶段**如需重做当前迁移脚本，先按上方「单库清空重建」清空对应 schema，再重启服务。
     - **若曾因工作目录错误产生过 `flyway_schema_history` 空记录**（无任何业务表，日志报 `Schema-validation: missing table [...]`），同样执行「单库清空重建」后按正确 `flyway.locations` 重启。
     - **严禁把 `spring.jpa.hibernate.ddl-auto` 改为 `update`/`create`**：全仓统一 `ddl-auto=validate`，Flyway SQL 脚本是表结构唯一真相；遇到 Hibernate `Schema-validation: missing column / wrong column type` 时，检查实体注解与 `db/migration/<service>/V*.sql` 是否一致并补齐新版本迁移脚本。

---

## 三、DLT 死信排查与清理

### 1. 重试与死信策略（对齐 `EventingConsumerAutoConfiguration`）

所有开启 `waves.eventing.consumer.enabled=true` 的服务均自动加载 [`EventingConsumerAutoConfiguration`](../waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/EventingConsumerAutoConfiguration.kt)：

- **重试策略**：`DefaultErrorHandler(DeadLetterPublishingRecoverer(kafkaTemplate), FixedBackOff(1000, 3))`。消费抛出未捕获异常时，首次失败后间隔 **1000ms** 重试 **3 次**（共尝试 4 次）。
- **死信投递**：4 次全部失败后，由 `DeadLetterPublishingRecoverer` 将原始消息连同异常头（`kafka_dlt-*`）投递至对应死信 Topic 的同分区，并提交原消费位点以防止单条毒消息阻塞整条分区。
- **Topic 命名说明（重要）**：
  - 本项目当前使用的 **Spring Boot 3.4.2 / Spring Kafka 3.3.3** 下，`DeadLetterPublishingRecoverer` 默认生成的死信 Topic 后缀为 **`<原Topic>-dlt`**（例如 `PlatformOrderReceived-dlt`，已由 `EventingAutoConfigurationTest` 与容器实测确认）。
  - 仓库早期设计文档与部分注释曾写作 `<原Topic>.DLT`。为避免遗漏，[`KafkaDltSmokeTest`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/smoke/KafkaDltSmokeTest.kt)（`SmokeConfig.isDltTopic`）与本手册下文排查命令均同时兼容 `-dlt` 与 `.DLT`（大小写不敏感）。
- **序列化前提**：消费服务必须配置 `spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer`（目前 4 个消费服务均已配置），否则 `DeadLetterPublishingRecoverer` 复用 `KafkaTemplate` 发送 `DomainEvent` 时会因无法序列化而导致死信静默丢失。
- **DLT 指标**：触发死信时自动累计 `waves_event_dlt_published_total{original_topic, exception}`；`db` profile 归档表中的未处理死信数通过 `waves_event_dlt_open_count{topic}` 暴露给 Prometheus / Grafana。

---

### 2. Outbox 与 DLT 运维（前端面板 + REST API，推荐优先使用）

- **前端运维工作台（推荐）**：使用 `ADMIN` 账号登录前端后，从左侧导航进入 **「系统工具 → 系统运维 → 事件与死信运维」**（`/ops/events`，仅 `ADMIN` 角色可见），即可切换 `死信队列 (DLT)` 与 `发件箱 (Outbox)` 页签：按服务排查、过滤 Topic/状态、展开抽屉查看格式化 JSON/毒丸原始字节及异常堆栈、一键复制 `traceId` 前往 Grafana Tempo/Loki 排查，并支持单条/批量 DLT 重放、备注忽略与 `DEAD` Outbox 重试。
- **REST API（底层入口）**：启用 `db` profile 的 4 个 Producer 服务（`order` / `purchase` / `logistics` / `transfer`）与 4 个 Consumer 服务（`inventory` / `order` / `settlement` / `transfer`）均自动装配 [`EventOpsController`](../waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/ops/EventOpsController.kt)，经网关 `/api/ops/waves-<svc>/**` 暴露管理端点（仅 `ADMIN` 角色可访问）：

```bash
# 1. 登录获取 ADMIN Bearer Token
TOKEN=$(curl -fsS -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123456"}' | jq -r '.data.token')

# 2. 查看并重试 DEAD 状态 Outbox 事件（例如 waves-order / waves-purchase / waves-logistics / waves-transfer）
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-order/outbox?status=DEAD&page=0&size=20"
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-order/outbox/123/retry"

# 3. 查看并人工重放 / 忽略 DLT 死信（例如 waves-order / waves-inventory / waves-settlement / waves-transfer）
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-order/dlt?status=OPEN&page=0&size=20"
curl -fsS -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-order/dlt/45"
# 重放自动剥离 kafka_dlt-* 历史异常头，保留 __TypeId__ 与 traceparent 串联原链路：
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/ops/waves-order/dlt/45/replay"
# 批量重放 / 标记忽略（忽略后禁止重放）：
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"ids":[45,46]}' "http://localhost:8080/api/ops/waves-order/dlt/replay-batch"
curl -fsS -X POST -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"note":"确认脏数据已作废"}' "http://localhost:8080/api/ops/waves-order/dlt/47/ignore"
```

---

### 3. 全链路追踪（Tempo）与结构化日志（Loki / JSON）排查

1. **获取 TraceId**：所有经网关或业务服务的 HTTP 响应（含 `200` / `401` / `403`）均在响应头返回 **`X-Trace-Id`**（32 位十六进制），跨 Kafka Outbox / Async `TaskExecutor` 自动经 W3C `traceparent` 串联。
2. **Tempo ↔ Loki 双向检索**：打开 Grafana（`http://localhost:3000`，默认 `admin` / `admin`）→ **Explore**：
   - 在 **Tempo** 输入 `X-Trace-Id` 值查看网关 → 业务服务 → Feign → Outbox / Kafka Consumer 完整 Span Waterfall，并可点击 Span 中的 `Logs for this span` 直接关联跳转到 **Loki** 日志。
   - 在 **Loki** 使用 LogQL 检索日志并点击 `TraceID` 衍生链接跳回 Tempo：
     ```logql
     {service="waves-order"} | traceId="<32位traceId>"
     {compose_service=~"waves-.*", level="ERROR"}
     ```
3. **宿主机直连 `docker compose logs` + `jq` 兜底查询**（无需打开 Grafana 时）：
   ```bash
   docker compose -f deploy/docker-compose.yml logs --no-log-prefix waves-gateway waves-order waves-settlement \
     | jq -R 'fromjson? | select(.traceId == "<32位traceId>") | {service:.service, level, logger:.logger_name, msg:.message}'
   ```

---

### 4. 4 个消费服务的 `group-id`、消费 Topic 与 DLT 对照表

全仓共定义 **17 类领域事件、16 个 `@KafkaListener`**，分布在 4 个消费服务中：

| 消费服务 | `group-id` | 消费 Topic | 对应 DLT Topic | 消费器类 | 幂等性与重放注意 |
|---|---|---|---|---|---|
| `waves-inventory` | `waves-inventory` | `ShipmentCompleted` | `ShipmentCompleted-dlt` | `ShipmentCompletedConsumer` | **幂等**：调用 `InboundOrderService.confirmIfProcessing("IB-MPS-<shipmentCode>")`，已处于 `CONFIRMED` 时跳过重复事件（REST 直调 `confirm` 仍抛 5012） |
| `waves-order` | `waves-order` | `PlatformOrderReceived` | `PlatformOrderReceived-dlt` | `PlatformOrderConsumer` | **幂等**：调用 `SalesOrderService.createIfAbsent`，按 `salesOrderCode` 判重 |
| `waves-settlement` | `waves-settlement` | `PurchaseInboundSettlementRequested`<br>`PurchaseReturnSettlementRequested`<br>`ShipmentFreightSettlementRequested`<br>`SalesOrderReceivableRequested` | 各自 `<原Topic>-dlt` | `SettlementEventConsumer` | **幂等**：调用 `SettlementItemService.create`，按 `(sourceType, sourceCode)` 去重直接返回既有记录 |
| `waves-transfer` | `waves-transfer` | 跨服务：`ShipmentCompleted` | `ShipmentCompleted-dlt` | `TransferShipmentConsumer` | **幂等**：`TransferFulfillmentService.applyShipmentCompleted` 按箱状态守卫跳过已签收箱 |
| `waves-transfer` | `waves-transfer` | 调拨域内（9 类）：<br>`TransferOrderConfirmed`<br>`TransferFulfillmentCreated`<br>`TransferFulfillmentMemberAdded`<br>`TransferFulfillmentDispatched`<br>`TransferFulfillmentPacked`<br>`TransferFulfillmentTransported`<br>`TransferFulfillmentDelivered`<br>`TransferFulfillmentCancelled`<br>`TransferOrderCancelled` | 各自 `<原Topic>-dlt` | `TransferDomainEventConsumer` | **幂等**：状态守卫 / 编码判重 / 数量流水 `(kind, sourceRef)` 唯一键；注意 `TransferFulfillmentCreated` 与 `TransferFulfillmentMemberAdded` 在代码内捕获单个成员挂接异常并记 error 日志（不进 DLT） |

> 其余 2 类已定义领域事件 `TransferCompleted`（跨服务预留）与 `TransferPlanCancelled`（域内预留）当前无 `@KafkaListener` 订阅。

---

### 5. `docker exec waves-kafka` 兜底 CLI 命令（未启 DB 归档时）

> 说明：`confluentinc/cp-kafka:7.7.0` 镜像中的 CLI 命令**无 `.sh` 后缀**（如 `kafka-topics`、`kafka-console-consumer`），容器内一律使用 `--bootstrap-server kafka:29092`。

#### (1) 查看所有 DLT Topic 与积压量

```bash
# 1. 列出当前所有 DLT Topic（兼容 -dlt 与 .DLT）
docker exec waves-kafka kafka-topics --bootstrap-server kafka:29092 --list \
  | grep -iE '(-dlt|\.dlt)$' || echo "无 DLT Topic"

# 2. 查看指定 DLT Topic 的起始（-2）与最新（-1）offset；积压数 = latest - earliest
DLT_TOPIC=PlatformOrderReceived-dlt
docker exec waves-kafka kafka-get-offsets --bootstrap-server kafka:29092 --topic "$DLT_TOPIC" --time -2
docker exec waves-kafka kafka-get-offsets --bootstrap-server kafka:29092 --topic "$DLT_TOPIC" --time -1

# 3. 核对业务消费组 Lag（例如 waves-order / waves-settlement / waves-inventory / waves-transfer）
docker exec waves-kafka kafka-consumer-groups --bootstrap-server kafka:29092 --describe --group waves-order
```

#### (2) 打印死信消息体与 `kafka_dlt-exception-*` 异常头

```bash
DLT_TOPIC=PlatformOrderReceived-dlt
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
```

> 说明：当到达 `--timeout-ms` 且没有更多新消息时，`kafka-console-consumer` 会打印 `TimeoutException` 并以非 0 退出码退出，属正常结束（加 `|| true` 或 `--max-messages <N>` 即可）。

常见死信 Header 含义（对应 Spring Kafka `KafkaHeaders.DLT_*`）：

| Header | 含义 |
|---|---|
| `kafka_dlt-exception-fqcn` | 抛出的顶层异常类（如 `ListenerExecutionFailedException`） |
| `kafka_dlt-exception-cause-fqcn` | 根因异常类（如 `cc.miaooo.waves.common.exception.BusinessException`） |
| `kafka_dlt-exception-message` | 失败消息（例如 `平台SKU不存在或未在售: ...`） |
| `kafka_dlt-exception-stacktrace` | 完整堆栈 |
| `kafka_dlt-original-topic` / `partition` / `offset` / `timestamp` | 原始 Topic 与位点信息（`partition`/`offset`/`timestamp` 为二进制大端字节，终端显示为控制字符属正常） |
| `kafka_dlt-original-consumer-group` | 触发死信的消费者组 ID |
| `__TypeId__` | **关键反序列化头**：原事件全限定类名（如 `cc.miaooo.waves.common.event.PlatformOrderReceived`），人工重投时**必须保留** |

#### (3) 确认幂等后的人工重投方案

重投前务必逐项确认：
1. **根因已修复**：例如已在 `waves-goods` 补建并上架对应 `platformSku`，或下游服务已恢复。
2. **目标服务健康**：`/actuator/health` 为 `UP`。
3. **消费幂等核验**（对照上表）：
   - `PlatformOrderReceived`、`ShipmentCompleted`（库存侧 `confirmIfProcessing` + 调拨侧 `applyShipmentCompleted`）、`SettlementEventConsumer` 4 个结算 Topic、`TransferDomainEventConsumer` 9 个调拨 Topic 均已具备幂等守卫，确认根因修复后可直接重放。
   - 若直接往公共 `ShipmentCompleted` 重投消息，`waves-inventory` 与 `waves-transfer` 两个消费组都会收到；使用数据库归档 + `/api/ops/waves-<svc>/dlt/{id}/replay` 时，`DltArchiveListener` 已按 `kafka_dlt-original-consumer-group` 隔离归档所属消费组的失败记录，但重放仍发回原 Topic，建议确认库存/调拨双端单据状态后再执行重放。

重投方式：**从上一步打印出的消息中提取 `__TypeId__`、消息 `Key` 与 JSON `Value`（注意去除 `kafka_dlt-*` 头，避免污染重试记录），通过 `kafka-console-producer` 发回原 Topic**：

```bash
# 示例：将一条 PlatformOrderReceived 死信重投回原 Topic
# 注意：parse.headers=true + parse.key=true 时，默认行格式为 "<headers>\t<key>\t<json_value>"
printf '__TypeId__:cc.miaooo.waves.common.event.PlatformOrderReceived\tPORD-1001\t{"eventId":"...","occurredAt":[2026,11,27,15,20],"aggregateId":"PORD-1001","payload":{...}}\n' | \
docker exec -i waves-kafka kafka-console-producer \
  --bootstrap-server kafka:29092 \
  --topic PlatformOrderReceived \
  --property parse.headers=true \
  --property parse.key=true \
  --property key.separator=$'\t' \
  --property headers.delimiter=$'\t'
```

> 若未携带 `__TypeId__` Header，消费侧 `JsonDeserializer` 将无法识别 `DomainEvent` 具体子类而直接反序列化失败再次入死信；另 `DeadLetterPublishingRecoverer` 转发后的时间字段可能为 Jackson 数组格式（如 `[2026,11,27,15,20]`），消费侧 `ObjectMapper` 可正常兼容反序列化，无需手工改写成字符串。

重投后观察对应消费组 lag 归零（`kafka-consumer-groups --describe`）及目标业务单据已生成，再清理已处理的死信记录。

#### (4) 清理过期死信

- **方式 A（推荐，保留 Topic 与分区，仅截断过期记录至当前水位）**：
  ```bash
  # 将 offset 设为 -1 表示删除至该分区当前 high watermark（所有历史消息）
  docker exec -i waves-kafka sh -c \
    'cat > /tmp/delete-dlt.json && kafka-delete-records --bootstrap-server kafka:29092 --offset-json-file /tmp/delete-dlt.json && rm -f /tmp/delete-dlt.json' <<'EOF'
  {
    "partitions": [
      { "topic": "PlatformOrderReceived-dlt", "partition": 0, "offset": -1 }
    ],
    "version": 1
  }
  EOF

  # 复查 earliest 与 latest 相等即清理完成
  docker exec waves-kafka kafka-get-offsets --bootstrap-server kafka:29092 --topic PlatformOrderReceived-dlt --time -2
  docker exec waves-kafka kafka-get-offsets --bootstrap-server kafka:29092 --topic PlatformOrderReceived-dlt --time -1
  ```

- **方式 B（开发/测试环境彻底删除并重置 DLT Topic）**：
  ```bash
  docker exec waves-kafka kafka-topics --bootstrap-server kafka:29092 --delete --topic PlatformOrderReceived-dlt
  # 如需保留空 Topic 可按需重建（否则等下次产生死信时由 broker 自动创建）：
  # docker exec waves-kafka kafka-topics --bootstrap-server kafka:29092 --create --topic PlatformOrderReceived-dlt --partitions 1 --replication-factor 1
  ```

- **清理后复验 DLT 净度**：
  ```bash
  ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke -Dtest=KafkaDltSmokeTest
  ```

---

## 四、常见故障速查表

| 现象 | 根因 | 处理方案 |
|---|---|---|
| `./mvnw` 报错 `invalid target release: 21` 或 Kotlin `jvmTarget` 报错 | 默认 `JAVA_HOME` 不是 JDK 21 | `export JAVA_HOME=/path/to/jdk-21 && export PATH="$JAVA_HOME/bin:$PATH"`，用 `java -version` 确认 21 |
| 在根目录执行 `./mvnw clean install` 或 `./mvnw -pl <svc> -am` 报错找不到 POM | 仓库根目录无聚合 `pom.xml` | 改用 `-f <module>/pom.xml`，先按序安装 `waves-bom` → `waves-common` → `waves-eventing` → `clients`，再构建单个业务模块 |
| 构建业务模块时提示找不到 `cc.miaooo:waves-common:0.0.1-SNAPSHOT` 或兄弟模块 | 1) 未先 install 共享模块；或 2) `~/.m2/settings.xml` 的 `mirrorOf=*` 劫持本地 SNAPSHOT 解析 | 1) 重跑共享模块 install；2) 命令追加 `-nsu` 或 `-o` 强制从本地 `~/.m2` 解析 |
| 修改 `clients/<svc>-client` DTO/接口后下游报错或字段不生效 | 下游业务模块读取的是 `~/.m2` 中旧版 client jar | 宿主机：`./mvnw -f clients/<svc>-client/pom.xml install -DskipTests`（或装整个 `clients/pom.xml`）；容器：`./scripts/docker-build.sh <受影响服务>` |
| Docker 构建报错 `COPY deploy/docker/maven-settings.xml` 找不到文件 | `deploy/docker/maven-settings.xml` 被 gitignore，首次构建前未准备 | `mkdir -p deploy/docker && cp ~/.m2/settings.xml deploy/docker/maven-settings.xml`（无自定义镜像源则 `echo '<settings/>' > deploy/docker/maven-settings.xml`）；构建多个镜像勿用 `--parallel` |
| 重建某后端容器后经网关访问报 `502` / `503` | Spring Cloud Gateway 会缓存后端容器旧 IP（前端 Nginx 已配 `resolver 127.0.0.11 valid=5s` 会自动重解析，无需重启前端） | 执行 `docker compose -f deploy/docker-compose.yml restart waves-gateway` 刷新网关缓存的后端 IP |
| Kafka 连接超时或 `NotLeaderOrFollower` / 连错端口 | 混淆了宿主机端口 `9092`（`EXTERNAL`，advertised 为 `localhost:9092`）与容器内端口 `29092`（`PLAINTEXT`，advertised 为 `kafka:29092`） | 宿主机进程与 `waves-test` 统一连 `localhost:9092`；容器内服务与 `docker exec waves-kafka` CLI 统一连 `kafka:29092` |
| 容器中 `waves-task` 预检查 `validate-batch`/`existence-batch` 报 `7006` 降级、行级「已存在」检不出或导入失败 | `waves.task.save-invoker.base-url` 默认是 `http://localhost:8080`，在 `waves-task` 容器内 `localhost` 指自己而非网关 | `deploy/docker-compose.yml` 必须配置 `WAVES_TASK_SAVE_INVOKER_BASE_URL: http://waves-gateway:8080`；宿主机单测不启网关时可覆写 `--waves.task.save-invoker.base-url=http://localhost:<targetPort>` |
| E2E / `db-smoke` 出现多余 `MOCK-*` 销售订单或 `PlatformOrderReceived-dlt` 报错 | `deploy/docker-compose.yml` 默认开启 `waves-order-sync` 每 5s Mock 拉单，商品未就绪时即入 DLT | 跑冒烟/E2E 时务必叠加 `deploy/docker-compose.e2e.yml`：`docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d ...` |
| API 返回 `401 Unauthorized`（`8005` / `8006`）或浏览器写请求 `POST`/`PUT`/`DELETE` 返回 `403` | 1) 未登录或会话被踢下线/过期；2) 浏览器发非 GET 请求未带 `X-Requested-With: WavesUI` CSRF 头；3) 直连单个业务服务未带签名 `X-Waves-Auth-Context` | 前端或 E2E 统一通过网关登录（Cookie 或 `Authorization: Bearer <token>`）；直连业务服务开启 `WAVES_AUTH_ENFORCE=true` 时需由 `TestAuth` / `WavesAuthTokenCodec` 签名注入头 |
| 登录提示账号锁定（`8003`） | 连续 5 次密码错误触发 Redis 15 分钟防爆破锁定 | 等待锁定时间过期，或使用管理员账号进入前端 `/system/users` 点击「解除锁定」（调用 `DELETE /api/iam/users/{userCode}/login-lock`） |
| `/system/roles` 权限树缺少某服务的权限 | 对应微服务未开启上报、与 `waves-auth` 内网地址不通或 `WAVES_AUTH_INTERNAL_SECRET` 不一致 | 确认各服务注入相同的 `WAVES_AUTH_INTERNAL_SECRET` 与可达的 `WAVES_AUTH_AUTH_SERVICE_URL=http://waves-auth:8092`，检查目标服务启动日志中的 `PermissionReporter` 上报记录 |
| 宿主机 `5432` / `3000` / `8080` 等端口被其他服务占用导致 `compose up` 失败 | 端口已被宿主机其他容器或进程监听 | 用 `ss -tlnp` 排查占用进程；可使用独立临时 override 文件重映射宿主机端口（容器内部端口不变），跑 `waves-test` 时通过 `-Dpg.port=` / `-Dgateway.url=` 等属性指向新端口 |

---

## 五、冒烟与 E2E 复跑指引

### 1. 本地复跑标准流程（`waves-test`）

> 仓库已退役原 `.sh` 测试脚本，端到端冒烟与全量回归统一使用 `waves-test`（默认 `pom.xml` 中 `<excludedGroups>integration,db-smoke</excludedGroups>`）。

1. **准备环境与共享依赖**：
   ```bash
   export JAVA_HOME=/path/to/jdk-21
   export PATH="$JAVA_HOME/bin:$PATH"

   # 安装 waves-test 编译依赖的共享模块
   ./mvnw -B -ntp -f waves-bom/pom.xml install -DskipTests
   ./mvnw -B -ntp -f waves-common/pom.xml install -DskipTests

   # 启动全栈后端 E2E 容器（关闭 Mock 拉单）
   docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d --wait --wait-timeout 360 \
     kafka waves-postgres waves-redis waves-auth \
     waves-goods waves-inventory waves-logistics waves-transfer \
     waves-order waves-settlement waves-purchase waves-order-sync \
     waves-task waves-gateway
   ```

2. **四档测试命令**：
   - **底座单测**（无需启动任何服务或容器，仅跑 `TestClientTest`、`ServiceUrlsTest`、`SmokeConfigTest`）：
     ```bash
     ./mvnw -B -ntp -f waves-test/pom.xml test
     ```
   - **网关与 RBAC / 可观测性冒烟**（`@Tag("smoke")`，覆盖 `GatewayRoutingE2ETest` + `GatewayHappyPathE2ETest` + `AuthRbacE2ETest` + `ObservabilityEventReliabilityE2ETest`）：
     ```bash
     ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke
     ```
   - **`db` profile 持久化冒烟**（`@Tag("db-smoke")`，覆盖 9 库 Flyway 历史、Kafka DLT 净度与持久化读写）：
     - 一键全过（`-Dsmoke.phase=all` 默认）：
       ```bash
       ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke
       ```
     - 两段式跨容器重启复读校验（与 `.github/workflows/e2e.yml` 一致；注意 `-Dsmoke.seed.code` 长度需 `<= 29` 字符，因派生的 `WH-<seed>` 对应 `VARCHAR(32)`）：
       ```bash
       SEED="local-$(date +%s)"
       ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke \
         -Dtest=DatabaseFlywaySmokeTest,PersistenceVerifySmokeTest \
         -Dsmoke.phase=seed -Dsmoke.seed.code="$SEED"

       docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml restart \
         waves-auth waves-goods waves-inventory waves-order waves-gateway
       # 等待上述 5 个容器均回到 healthy 状态后再执行 verify：
       ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke \
         -Dtest=PersistenceVerifySmokeTest,KafkaDltSmokeTest \
         -Dsmoke.phase=verify -Dsmoke.seed.code="$SEED"
       ```
   - **全量 E2E 集成套件**（`@Tag("integration")`，共 11 组，含 `AuthRbacE2ETest` 与 `ObservabilityEventReliabilityE2ETest`；以及经网关统一路由模式 + 集成后 DLT 净度复核）：
     ```bash
     # 直连各服务默认端口运行 9 组集成测试
     ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration

     # 或全部业务域统一经网关 :8080 路由运行
     ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration -Duse.gateway=true

     # 集成测试结束后复核无新增 Kafka DLT 死信
     ./mvnw -B -ntp -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke -Dtest=KafkaDltSmokeTest
     ```

### 2. `waves-test` 常用系统属性覆盖速查

定义见 [`ServiceUrls.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/ServiceUrls.kt) 与 [`SmokeConfig.kt`](../waves-test/src/test/kotlin/cc/miaooo/waves/test/common/SmokeConfig.kt)：

| 属性 | 默认值 | 说明 |
|---|---|---|
| `-Duse.gateway` | `false` | 设为 `true` 时将全部业务域请求路由至 `gateway.url` |
| `-Dgateway.url` | `http://localhost:8080` | 网关地址 |
| `-Dgoods.url` / `-Dorder.url` / `-Dsettlement.url` / `-Dpurchase.url` / `-Dinventory.url` / `-Dtransfer.url` / `-Dlogistics.url` / `-Dtask.url` / `-Dauth.url` | 对应 `http://localhost:8081` 等（`auth` 为 `:8092`） | 单独覆盖单个后端服务基址 |
| `-Dtest.auth.enabled` / `-Dtest.auth.username` / `-Dtest.auth.password` / `-Dwaves.auth.internal.secret` | `true` / `admin` / `Admin@123456` / 开发密钥 | `TestAuth` 自动注入网关 Bearer Token 或直连内部签名头 |
| `-Dpg.host` / `-Dpg.port` / `-Dpg.user` / `-Dpg.password` / `-Dpg.admin.db` | `localhost` / `5432` / `waves` / `waves-pwd` / `waves` | PostgreSQL 连接参数 |
| `-Dkafka.bootstrap.servers` | `localhost:9092` | `KafkaDltSmokeTest` 连接的 Kafka 地址 |
| `-Dsmoke.phase` | `all` | `PersistenceVerifySmokeTest` 阶段：`seed` / `verify` / `all` |
| `-Dsmoke.seed.code` | 随机生成（`all` 时） | `seed`/`verify` 两段式必填，长度 `<= 29` 字符 |

### 3. CI 自动化复跑与产物排查（`.github/workflows/e2e.yml`）

- **自动调度**：每日 UTC 19:00（北京时间次日 03:00）对 `main` 分支执行全量 `smoke` + `db-smoke`（含核心服务容器重启校验） + `integration`（9 组） + DLT 净度复核。
- **手动触发**：
  ```bash
  # 触发全量 E2E（suite 可选 all / smoke；use_gateway 可选 true / false）
  gh workflow run e2e.yml -f suite=all -f use_gateway=false
  gh run list --workflow=e2e.yml --limit 5
  ```
- **失败产物下载**：每次运行无论成败均会上传 `e2e-surefire-reports`（分阶段 Surefire XML/TXT）与 `e2e-container-logs`（12 个容器完整日志与 `compose-ps.txt`），保留 14 天，可通过 `gh run download <run-id>` 拉取定位。
