---
trigger: model_decision
description: 构建或启动后端 Maven 服务、调整 client 契约依赖、运行单元测试/E2E 集成测试或排查 CI 差异测试时参考。
---

# 后端构建、启动与测试规则

## 1. JDK 与无根 Reactor 构建

- **JDK 25 必须**：运行 `./mvnw` 前先确认 `JAVA_HOME` 指向 JDK 25（当前开发机示例：`export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal`；`waves-bom/pom.xml` 的 `<java.version>` 暂保持 `21` 作为字节码目标以兼容 Kotlin 2.1.20 / Spring Boot 3.4.2）。
- **无根 POM**：仓库根目录无 `pom.xml`，**禁止**运行 `./mvnw clean install` 或 `./mvnw -pl <module> -am`，所有模块必须用 `-f <module>/pom.xml`。
- **先装共享模块**：业务模块从本地 `~/.m2` 解析兄弟模块，构建业务模块前按序安装：
  ```bash
  for m in waves-bom waves-common waves-logging-starter waves-eventing clients; do
    ./mvnw -f "$m/pom.xml" install -DskipTests
  done
  ```
- **改 client 后必重装**：修改 `clients/<service>-client` 后先执行 `./mvnw -f clients/<service>-client/pom.xml install -DskipTests`（或装整个 `clients/pom.xml`）。
- **Nexus 镜像劫持规避**：若 `~/.m2/settings.xml` 的 `mirrorOf=*` 导致已 install 的兄弟模块间歇性解析失败，加上 `-nsu`（不快照更新）或 `-o`（离线）强制走本地仓库。

## 2. 本地启动顺序（默认 `in-memory`）

按依赖顺序在独立终端启动，违反顺序会导致 Feign 调用失败：

1. 基础域：`waves-goods`（8081）→ `waves-inventory`（8086）→ `waves-logistics`（8088）
2. 业务域：`waves-purchase`（8085）/ `waves-order`（8082）/ `waves-transfer`（8087）
3. 下游与网关：`waves-settlement`（8083）→ `waves-gateway`（8080，统一入口）
4. 按需启动：`waves-task`（8091，通用导入/导出默认经网关 `:8080`）、`waves-order-sync`（8090，需先起 Kafka）

- 调拨跨聚合联动、结算事件、调拨签收与订单同步依赖 Kafka：`docker compose -f deploy/docker-compose.kafka.yml up -d`
- 健康检查：`curl http://localhost:8081/actuator/health`（其余服务同）。宿主机切换 `db` profile（`spring.flyway.locations` 相对路径注意）与完整端口速查见 [`docs/runbook.md`](../../docs/runbook.md)。

## 3. 测试现状与命令

- **已有单元/契约测试**：`waves-common`、`waves-logging-starter`、`waves-eventing`、`clients/*-client`（4 个契约测试）、`waves-goods`、`waves-inventory`、`waves-purchase`、`waves-order`（含并发测试）、`waves-settlement`、`waves-transfer`、`waves-task`、`waves-order-sync`。
- **暂无单元测试**：`waves-logistics`、`waves-gateway`（`goods` / `purchase` / `inventory` 覆盖仍偏薄）。
- **单模块单测**（排除集成组）：`./mvnw -f waves-transfer/pom.xml test` 或 `./mvnw -f waves-goods/pom.xml install -DexcludedGroups=integration`
- **E2E 与 `db` 冒烟测试**（`waves-test`，9 组 `@Tag("integration")` + 3 组 `@Tag("db-smoke")`）：先启动 compose（推荐叠加 `deploy/docker-compose.e2e.yml` 关闭 `waves-order-sync` Mock 定时拉单）或按序启动服务与 Kafka 后运行：
  ```bash
  ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke
  ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke
  ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration
  ./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration -Duse.gateway=true
  ```
  服务地址可通过 `-Duse.gateway=true` 一键切至网关，或通过 `-Dgoods.url=...` 等系统属性覆盖（定义见 `ServiceUrls.kt`）；PostgreSQL/Kafka/持久化分段参数见 `SmokeConfig.kt`。CI 自动化编排见 `.github/workflows/e2e.yml`，两段式复跑与 DLT 排查清理操作手册见 [`docs/runbook.md`](../../docs/runbook.md)。
- **底座单测**：`./mvnw -f waves-test/pom.xml test`（默认排除 `integration,db-smoke`，运行 `TestClientTest`、`ServiceUrlsTest`、`SmokeConfigTest`，无需启动服务；旧 `.sh` 测试脚本已退役）。

## 4. CI 差异测试

`.github/workflows/ci.yml` 通过 `.github/scripts/affected-modules.py`（模块清单单一事实源，含自测）计算改动及传递依赖模块并仅构建测试受影响模块（`waves-test` 仅编译验证）。
