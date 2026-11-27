# 接入 Prometheus + Grafana 监控（JVM / HTTP / 线程池）

## Context

系统已上线 10 个 Spring Boot 后端服务（goods / inventory / logistics / transfer / order / settlement / purchase / order-sync / task / gateway），但**完全无可观测性**：出问题只能翻日志，无法量化"哪个服务慢、哪台 JVM 堆吃紧、Tomcat 线程池是不是打满了"。

用户的目标是建立有效监控，覆盖三大类指标：
- **JVM 内存**：堆 / 非堆 / GC / 线程数 / 加载类数（判断是否内存泄漏、是否要调堆大小）
- **HTTP 请求**：QPS、延迟分位（p50/p95/p99）、错误率（定位慢接口、错误率突增）
- **线程池**：Tomcat 工作线程占用、连接数；Gateway 走 Netty event loop（判断是否线程耗尽、连接打满）

现状盘点：
- `waves-common/pom.xml` 已有 `spring-boot-starter-actuator`（10 个服务全继承），但**没有** `micrometer-registry-prometheus`
- 除 gateway / base 外，其他服务的 `application.properties` 没有 `management.endpoints.web.exposure.include` 配置 → `/actuator/prometheus` 端点未暴露
- 容器编排（`docker-compose.yml`）里**没有** Prometheus / Grafana 容器

预期结果：浏览器打开 `localhost:3000` 看到预装的两个仪表盘（JVM + Spring Boot HTTP），所有 10 个服务都在下拉框里可切。

## 架构

```
┌─────────────────────── 10 个 Spring Boot 服务 ───────────────────────┐
│  micrometer-registry-prometheus  →  /actuator/prometheus  (文本格式) │
└───────────────────────────────────┬──────────────────────────────────┘
                                     │ scrape (容器网络, 内部端口)
                                     ▼
                         ┌───────────────────────┐
                         │   prometheus:9090     │  时序库, 15s 抓一次
                         └───────────┬───────────┘
                                     │ datasource
                                     ▼
                         ┌───────────────────────┐
                         │    grafana:3000       │  可视化, 预装 2 个仪表盘
                         │  admin/admin          │
                         └───────────────────────┘
```

**为什么是 Prometheus pull 而不是 push**：Spring Boot Actuator + Micrometer 的官方默认集成方式就是 Prometheus pull，零侵入（不改业务代码），符合现有 `docker-compose` 网络模型（容器间互通）。

**为什么放在 waves-common 而不是每个服务单独加**：actuator 已经在 common 里了，10 个服务全继承；micrometer 跟着 actuator 一起放，避免 10 个 pom.xml 改动，且保证未来新服务自动接入。

## 改动清单

### 0. docs/monitoring-design.md — 落盘设计文档

**新建文件**：`docs/monitoring-design.md`（与 `docs/persistence-design.md`、`docs/frontend-architecture-design.md` 同级）

把本设计文档（架构图、改动清单、关键决策表、实施后能看到的指标、验证步骤）落盘到项目 docs 目录，便于团队复盘和后续接入新指标时参考。

### 1. waves-common — 加 Prometheus 注册器依赖

**文件**：`waves-common/pom.xml`

加一个依赖（Spring Boot BOM 已管理版本，无需指定 `<version>`）：
```xml
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-registry-prometheus</artifactId>
</dependency>
```

加完后 10 个服务自动传递依赖（goods / inventory / logistics / transfer / order / settlement / purchase / order-sync / task / gateway）。Spring Boot 3.x 检测到 classpath 有 `PrometheusMeterRegistry` 会自动配置 `/actuator/prometheus` 端点（前提是该端点被 `management.endpoints.web.exposure.include` 暴露）。

### 2. 全部 10 个服务 — 暴露 prometheus 端点 + 打应用标签

每个服务的 `src/main/resources/application.properties` 末尾加两行：
```properties
management.endpoints.web.exposure.include=prometheus,metrics,health,info
management.metrics.tags.application=${spring.application.name}
```

- 第一行：暴露 `/actuator/prometheus`（Prometheus 抓取端点）、`/actuator/metrics`（调试用）、`/actuator/health`、`/actuator/info`。生产环境如果担心暴露面，可加 `management.endpoints.web.access=read-only`（默认就是）。
- 第二行：给所有指标打 `application=<服务名>` 标签，Grafana 仪表盘可按服务筛选。`${spring.application.name}` 在每个服务的 properties 里都已经定义。

**受影响文件**（10 个，每个加 2 行）：
- `waves-goods/src/main/resources/application.properties`
- `waves-inventory/src/main/resources/application.properties`
- `waves-logistics/src/main/resources/application.properties`
- `waves-transfer/src/main/resources/application.properties`
- `waves-order/src/main/resources/application.properties`
- `waves-settlement/src/main/resources/application.properties`
- `waves-purchase/src/main/resources/application.properties`
- `waves-order-sync/src/main/resources/application.properties`
- `waves-task/src/main/resources/application.properties`
- `waves-gateway/src/main/resources/application.properties`（注意：此文件现有 `management.endpoints.web.exposure.include=health,info,gateway`，要合并为 `prometheus,metrics,health,info,gateway`）

> 备选方案（**不选**）：用 `SPRING_PROFILES_ACTIVE` 加 `monitor` profile + 共享 `application-monitor.properties`。看似 DRY 但需要给每个服务在 docker-compose 里加 env，且 IDE 启动时不会自动带这个 profile，本地调试就看不到指标。直接写 application.properties 更稳。

### 3. docker-compose.yml — 加 Prometheus + Grafana 容器

在 `docker-compose.yml` 的"基础设施"段（kafka 后面）插入两个服务：

```yaml
  prometheus:
    image: prom/prometheus:v2.54.1
    container_name: waves-prometheus
    ports:
      - "9090:9090"
    volumes:
      - ./prometheus/prometheus.yml:/etc/prometheus/prometheus.yml:ro
      - prometheus-data:/prometheus
    command:
      - '--config.file=/etc/prometheus/prometheus.yml'
      - '--storage.tsdb.retention.time=7d'
    environment:
      TZ: Asia/Shanghai

  grafana:
    image: grafana/grafana:11.2.0
    container_name: waves-grafana
    ports:
      - "3000:3000"
    environment:
      GF_SECURITY_ADMIN_PASSWORD: admin
      GF_USERS_ALLOW_SIGN_UP: "false"
      TZ: Asia/Shanghai
    volumes:
      - ./grafana/provisioning:/etc/grafana/provisioning:ro
      - grafana-data:/var/lib/grafana
    depends_on:
      - prometheus
```

在文件末尾的 `volumes:` 段加 `prometheus-data:` 和 `grafana-data:` 两个命名卷（持久化，避免重建容器丢历史数据）。

### 4. prometheus/prometheus.yml — 抓取配置

**新建文件**：`prometheus/prometheus.yml`

```yaml
global:
  scrape_interval: 15s
  evaluation_interval: 15s

scrape_configs:
  - job_name: 'waves-goods'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-goods:8081']
        labels: { application: 'waves-goods' }

  - job_name: 'waves-inventory'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-inventory:8086']
        labels: { application: 'waves-inventory' }

  - job_name: 'waves-logistics'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-logistics:8088']
        labels: { application: 'waves-logistics' }

  - job_name: 'waves-transfer'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-transfer:8087']
        labels: { application: 'waves-transfer' }

  - job_name: 'waves-order'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-order:8082']
        labels: { application: 'waves-order' }

  - job_name: 'waves-settlement'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-settlement:8083']
        labels: { application: 'waves-settlement' }

  - job_name: 'waves-purchase'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-purchase:8085']
        labels: { application: 'waves-purchase' }

  - job_name: 'waves-order-sync'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-order-sync:8090']
        labels: { application: 'waves-order-sync' }

  - job_name: 'waves-task'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-task:8091']
        labels: { application: 'waves-task' }

  - job_name: 'waves-gateway'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['waves-gateway:8080']
        labels: { application: 'waves-gateway' }
```

> 用容器名（如 `waves-goods`）+ 内部端口走 docker 网络抓取，不暴露额外宿主端口。
> **不需要** `dns_sd_configs` 或 `eureka` 服务发现，10 个目标写死够用，简单可靠。

### 5. grafana/provisioning/ — 数据源 + 仪表盘自动加载

Grafana 启动时自动读 `provisioning/` 目录，省去手动 UI 配置。

**新建文件**：`grafana/provisioning/datasources/datasource.yml`
```yaml
apiVersion: 1
datasources:
  - name: Prometheus
    type: prometheus
    access: proxy
    url: http://prometheus:9090
    isDefault: true
    editable: true
```

**新建文件**：`grafana/provisioning/dashboards/dashboards.yml`
```yaml
apiVersion: 1
providers:
  - name: 'Waves 预装仪表盘'
    orgId: 1
    folder: 'Waves'
    type: file
    disableDeletion: false
    updateIntervalSeconds: 30
    options:
      path: /etc/grafana/provisioning/dashboards/json
```

**新建目录 + 两个仪表盘 JSON 文件**：
- `grafana/provisioning/dashboards/json/jvm-micrometer.json` — 从 https://grafana.com/dashboards/4701 导出（JVM (Micrometer)，覆盖堆/非堆/GC/线程/类加载）
- `grafana/provisioning/dashboards/json/spring-boot-statistics.json` — 从 https://grafana.com/dashboards/11378 导出（Spring Boot Statistics，覆盖 HTTP 请求延迟/QPS/Tomcat 线程池）

> 这两个 JSON 由实施时用 `curl` 从 grafana.com API 拉取后落盘（约各 50KB），无需手写。仪表盘用 `${application}` 变量做服务下拉，与第 2 步打的标签对应。

## 实施后能看到什么

**JVM 指标**（仪表盘 4701）：
- `jvm_memory_used_bytes{area="heap"}` — 堆内存使用
- `jvm_memory_used_bytes{area="nonheap"}` — 非堆（Metaspace 等）
- `jvm_gc_pause_seconds` — GC 暂停时长
- `jvm_threads_states_threads` — 线程数（RUNNABLE / BLOCKED / WAITING）
- `jvm_classes_loaded_classes` — 已加载类数

**HTTP 指标**（仪表盘 11378）：
- `http_server_requests_seconds_count` / `_sum` / `_max` — 请求计数和延迟（计算 QPS、p95、p99）
- 按 `uri`、`method`、`status` 标签分组

**线程池 / Event Loop 指标**：
- Tomcat 服务（除 gateway 外 9 个）：`server.tomcat.threads.busy`、`server.tomcat.threads.current`、`server.tomcat.config.max`、`server.tomcat.connections.current`
- Gateway（WebFlux/Netty）：`reactor.netty.eventloop.pending.tasks`、`reactor.netty.eventloop.active.connections`

> Tomcat 默认 `server.tomcat.*` 指标在 Spring Boot 3.x 默认就绑定（无需额外配置），Netty event loop 指标由 `micrometer-core` 自动收集。

## 关键设计决策

| 决策 | 选项 | 选定 |
|---|---|---|
| Micrometer 依赖位置 | waves-common vs 各服务独立加 | **waves-common**（actuator 已在此，DRY，新服务自动接入） |
| 端点暴露配置位置 | 共享 profile vs 写各服务 properties | **写各服务 properties**（本地调试也能看，不依赖 profile） |
| 抓取方式 | pull（Prometheus）vs push（Pushgateway） | **pull**（官方推荐，10 个固定目标，简单） |
| 服务发现 | static_configs vs dns_sd vs eureka | **static_configs**（容器名固定，10 个目标写死够用） |
| Grafana 配置 | 手动 UI vs provisioning | **provisioning**（重启不丢配置，团队可复现） |
| 仪表盘 | 自建 vs 社区成熟模板 | **社区模板**（4701 + 11378，省去画图工作量，社区维护） |
| 数据保留 | 7d vs 30d vs 永久 | **7d**（本地开发环境够用，TSDB 不爆炸；线上可调） |
| 鉴权 | Grafana 默认 admin/admin vs OAuth | **默认 admin/admin**（本地开发，不暴露公网） |

## 验证步骤

1. **重建 base 镜像**（waves-common pom 变了）：
   ```bash
   ./scripts/docker-build.sh --all
   # 或仅受影响服务：./scripts/docker-build.sh --backend
   ```

2. **启动新服务**：
   ```bash
   docker compose up -d prometheus grafana
   docker compose restart --all  # 让所有服务重新加载 application.properties
   ```

3. **验证 Prometheus 能抓到所有目标**：
   - 打开 `http://localhost:9090/targets` — 10 个 job 全部 `UP`
   - 任意服务直接验：
     ```bash
     curl http://localhost:8081/actuator/prometheus | grep -E '^(jvm_memory_used|http_server_requests|server tomcat)'
     ```

4. **验证 Grafana**：
   - 打开 `http://localhost:3000`，登录 `admin/admin`
   - 左侧 `Dashboards` → `Waves` 文件夹下看到两个仪表盘
   - 打开 "JVM (Micrometer)"，顶部 `application` 下拉框能选到 10 个服务，选中任一能看到 JVM 内存曲线
   - 打开 "Spring Boot Statistics"，能看到 HTTP 请求 QPS / p95 延迟

5. **压一下看曲线有没有动**（端到端验证）：
   ```bash
   ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke   # 跑一轮网关冒烟与 happy path
   for i in $(seq 1 20); do
     curl -s http://localhost:8080/api/goods >/dev/null
   done
   ```
   回到 Grafana HTTP 仪表盘，应看到 `waves-goods` 的 QPS、p95 延迟、Tomcat busy 线程都有数据。

6. **故障演练（可选）**：在 waves-order 制造一个慢调用（临时改某个 controller 加 `Thread.sleep(2000)`），重建 waves-order 镜像，跑 `waves-test` `smoke`，观察 HTTP 仪表盘的 p99 是否上涨 → 验证监控真的能反映问题。
