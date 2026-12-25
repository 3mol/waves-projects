---
trigger: model_decision
description: 构建 Docker 镜像、修改 Dockerfile / deploy/docker/Dockerfile.base / deploy/docker-compose.yml / nginx.conf 或进行全栈/混合容器调试时参考。
---

# Docker 构建与 Compose 运行规则

## 1. 构建体系与入口

- **`deploy/docker/Dockerfile.base`**：把 9 个共享模块（`waves-bom`、`waves-common`、`waves-logging-starter`、`waves-eventing`、`clients/` 下 5 个 client）按依赖逐层 `install` 到 `/root/.m2`；变更频繁的 client 放后层以缩小重跑范围。
- **Build context**：所有后端 `waves-{service}/Dockerfile` 均 `FROM waves-base:local AS build`，context 为仓库根（`.`）；前端 `waves-frontend/Dockerfile` context 为 `waves-frontend/` 子目录。
- **智能构建入口**：使用 `./scripts/docker-build.sh`（自动先构 `deploy/docker/Dockerfile.base` 再构服务）：
  - `./scripts/docker-build.sh`（fzf TUI 多选） / `waves-goods`（单服务） / `--all` / `--backend` / `--frontend` / `--no-base <svc>`

## 2. 容器编排与运行模式

- **全容器化**：`docker compose -f deploy/docker-compose.yml up -d` 启动 Kafka + PostgreSQL + Prometheus + Grafana + 10 后端 + 前端；8 个持久化服务默认 `SPRING_PROFILES_ACTIVE=db`，`waves-order-sync` 默认 Mock 拉单，`waves-gateway` 用 `docker` profile。
- **E2E / `db-smoke` 覆盖**：`docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d ...` 关闭 `waves-order-sync` Mock 拉单，配合 `.github/workflows/e2e.yml` 驱动 `smoke` / `db-smoke` / `integration`。
- **加固基线**：`deploy/docker-compose.yml` 已配置 `condition: service_healthy` 就绪依赖、`restart: unless-stopped` 与容器 `mem_limit`。
- **混合调试**（仅容器化 Kafka，服务跑宿主机连 `localhost:9092`）：`docker compose -f deploy/docker-compose.kafka.yml up -d`

## 3. 避坑清单

- **禁止 `docker compose build --parallel`**：全缓存命中时 Docker daemon 锁竞争反而更慢。
- **本地缓存镜像**：`waves-base:local` 仅作本地构建缓存，不要 push 到 registry。
- **构建前置**：首次构建前确保 `deploy/docker/maven-settings.xml` 存在（gitignored，从 `~/.m2/settings.xml` 复制或留空 `<settings/>`）。
- **容器重连刷新**：重建后端容器后无需重启前端（`waves-frontend/nginx.conf` 已配 `resolver 127.0.0.11 valid=5s` + `set $upstream`）；但重建被 gateway 直连的后端服务后，需 `docker compose -f deploy/docker-compose.yml restart waves-gateway` 刷新 IP 缓存。
- **数据清理**：compose 使用 `db` profile 且卷持久化，清空数据用 `docker compose -f deploy/docker-compose.yml down -v`。
- **完整运维手册**：单起 `waves-postgres`、宿主机 `db` profile 切换、DLT 死信排查与常见故障速查见 [`docs/runbook.md`](../../docs/runbook.md)。

## 4. GraalVM Native Image 双轨构建与编排（试用 / 生产）

- **保留旧轨**：严禁替换或破坏原有 `Dockerfile`、`deploy/docker/Dockerfile.base`（`maven:3.9-eclipse-temurin-25`）与 `deploy/docker-compose.yml`，本地开发继续使用 JVM JAR。
- **Native 构建体系**：
  - `deploy/docker/Dockerfile.native-base`（`ghcr.io/graalvm/native-image-community:25`，Oracle Linux 9）分层预装 9 个共享模块为 `waves-native-base:local`。
  - 各服务独立 `<service>/Dockerfile.native`（运行阶段 `oraclelinux:9-slim`，`NATIVE_OPTS="-Xmx128m"`，拷入 `target/*.so` 与 `db/migration/<service>`）。
  - 覆盖编排：`docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build <service>`（统一 `mem_limit: 256m`）。
- **统一内部端口与健康检查**：
  - 所有后端容器 / `db` profile 内部端口统一 **`8080`**（宿主机仍映射 `8081–8092`）；OpenFeign 默认 `http://waves-<svc>:8080`。
  - `eclipse-temurin:25-jre` 不含 `wget` 与 `curl`，`deploy/docker-compose.yml` 统一使用零依赖 `bash /dev/tcp` HTTP 200 健康检查；`oraclelinux:9-slim` Native 覆盖文件使用 `curl`。
- **内存峰值提醒**：`native-image` 单服务编译峰值约 `~7.6 GiB`，本机同时运行多容器时请**串行构建**避免 OOM Killer 误杀运行中容器。
- **迁移规范与实测报告**：详见 [`docs/native-image-migration-guide.md`](../../docs/native-image-migration-guide.md)。
