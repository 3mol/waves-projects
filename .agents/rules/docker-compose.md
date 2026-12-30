---
trigger: model_decision
description: 构建 Docker 镜像、修改 Dockerfile / deploy/docker-compose*.yml / deploy/helm/waves 或进行全栈/混合容器调试时参考。
---

# Docker 构建、Compose 与 Helm 运行规则

## 1. Gradle 构建体系与入口

- 无前置 `Dockerfile.base` / `Dockerfile.native-base`：所有服务 Dockerfile 均以仓库根（`.`）为 build context，预拷贝 `gradlew`、`gradle/` 及依赖子项目 `build.gradle.kts` 预热依赖缓存层。
- **运行形态（8 常驻后端 + 1 按需 + 1 前端）**：
  - **5 个双轨（`Dockerfile` + `Dockerfile.native`）**：`waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-stats`。
  - **4 个仅 JAR（`Dockerfile`）**：`waves-gateway`、`waves-task`、`waves-connector`（原 `waves-order-sync`）、`waves-demo`（按需）。
- **智能构建入口**：`./scripts/docker-build.sh`（支持 `--all` / `--backend` / `--frontend` / 指定服务名；`--no-base` 保留为空操作兼容参数）。

## 2. 容器编排与运行模式

- **全容器化（JVM 默认）**：`docker compose -f deploy/docker-compose.yml up -d` 启动基础设施、8 个常驻后端与前端；7 个持久化服务使用 `SPRING_PROFILES_ACTIVE=db`，`waves-gateway` 使用 `docker` profile。
- **Native 覆盖编排（5 个 Native 服务）**：`docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build`（统一 `mem_limit: 256m`、`NATIVE_OPTS="-Xmx128m"`）。
- **E2E / Demo / Medusa 叠加**：`deploy/docker-compose.e2e.yml`、`deploy/docker-compose.demo.yml`、`deploy/docker-compose.medusa-sync.yml` 均已切至 `waves-trade` / `waves-supply-chain` / `waves-connector`。
- **混合调试**：`docker compose -f deploy/docker-compose.kafka.yml up -d`。

## 3. Helm Chart 与零扰动差异升级

- `deploy/helm/waves/` 编排 8 个常驻后端 + 前端，内置 PG 幂等初始化 7 个数据库。
- `PodTemplate` 使用 `waves.podLabels`（省略 `helm.sh/chart`，`app.kubernetes.io/version` 绑定该服务自身 `image.tag`），`checksum/common-config` 与 `checksum/secret` 仅哈希 data 内容，确保差异发布时未改动服务不触发滚动重启。

## 4. 避坑清单

- **禁止 `docker compose build --parallel`**：避免并发争抢内存与构建缓存锁。
- **统一内部端口 `8080`**（`waves-demo` 例外为 `8093`）；宿主机端口：`gateway:8080`、`base:8084`、`stats:8089`、`connector:8090`、`task:8091`、`auth:8092`、`demo:8093`、`trade:8094`、`supply-chain:8095`。
- **Native 编译内存峰值**：五合一与二合一单次编译峰值约 `8–10 GiB`，本机串行构建；CI 中通过 `--build-arg NATIVE_PARALLELISM=4 --build-arg NATIVE_MAX_HEAP=10g` 控制峰值。
