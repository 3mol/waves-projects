# 开发环境（`dev` 分支）全 JVM 自动 CI/CD 与同集群命名空间隔离方案

> 状态：**方案草案（待评审确认后实施）**
> 日期：2026-12-31
> 基线提交：`e72a7b6`（`v1.1.1`，PR #158）
> 范围说明：本文档仅落盘架构设计与实施清单，暂不修改业务代码、Workflow、Dockerfile、Helm Chart 或远端集群状态，也暂不创建 `dev` 分支。

---

## 一、背景与目标

当前仓库已形成面向正式环境的发布链路（见 [release-images.yml](../.github/workflows/release-images.yml)）：推送 `v*` Tag 后差异化重建受影响镜像（5 个 GraalVM Native + 3 个 JVM + 1 个前端），同步至阿里云 ACR 并发布 OCI Helm Chart `oci://ghcr.io/3mol/charts/waves`，由集群 FluxCD 自动滚动升级 `waves` 命名空间。

日常联调与功能验证需要一套**更轻量、反馈更快**的开发环境链路，与正式环境明确区分：

| 维度 | 正式/预发环境（`main` / `v*` Tag） | 开发环境（`dev` 分支） |
| --- | --- | --- |
| 触发方式 | 推送 `v*` Tag 手动发版 | 合并至 `dev` 分支自动触发部署 |
| 后端构建形态 | 5 GraalVM Native + 3 JVM | **全量 8 JVM JAR（零 Native 编译）** |
| 目标集群与命名空间 | `192.168.22.167` / `waves` | `192.168.22.167` / **`waves-dev`** |
| 镜像与 Chart 策略 | `:vX.Y.Z` + `:latest`；Chart `>=1.0.0 <2.0.0` | `:dev-<7位sha>`（禁打 `:latest`）；Chart `>=0.1.0 <1.0.0` |
| 核心诉求 | 低内存占用、版本稳定可回滚 | 高频合并、3–5 分钟增量上环境、零扰动正式环境 |

---

## 二、现状摸底与关键约束（基于 `192.168.22.167` 与当前仓库实测）

1. **集群规格与资源余量**
   - 单节点 k3s（`debian`，`192.168.22.167`，K8s `v1.28.2`）：**16C / 31GiB RAM / 661GiB 可用磁盘**（根分区 884G 已用 178G，占比 22%）。
   - 当前物理内存已用 `13GiB`（**可用 `17GiB`**）；K8s 已分配 Requests：CPU `3835m (23%)`、Memory `7412Mi (23%)`；Limits：CPU `24400m (152%)`、Memory `27288Mi (85%)`。
   - 新增 `waves-dev` 全套 8 JVM 后端 + 1 前端 + 内置 PG/Redis/Kafka 估算：实际物理内存约 **3.5–4.5GiB**，Requests 增量约 **1.0C / 2.4GiB**，集群物理资源与 Requests 余量充裕（后续留意节点整体 Memory Limits 统计值）。

2. **命名空间冲突避坑**
   - 集群中**已存在 `dev` 命名空间**，当前承载 `mysql57`、`openobserve`、`o2c-openobserve-collector-*`、`dufs`、`kafka-sender`、`nginx-dev`、`creeks-fault-injection-testing`、`prod-call-stats` 等其他服务。
   - 因此 Waves 开发环境**不得复用 `dev` 命名空间**，必须新建独立命名空间 **`waves-dev`**。

3. **NodePort 占用现状**
   - 正式环境 `waves/waves-frontend` 已占用 **`30080`**。
   - 集群其他已占用 NodePort：`30089`、`30306`、`30508`、`30800`、`30808`、`30860`、`30889`、`30900`、`31800`、`31900`。
   - 推荐为 `waves-dev/waves-frontend` 分配 **`NodePort 30081`**（当前未占用）。

4. **对象存储（RustFS）隔离现状**
   - 集群共享 RustFS 服务：`http://rustfs-svc.rustfs.svc.cluster.local:9000`（NodePort `30900`）。
   - 正式环境 `waves` 使用 `waves-public` / `waves-private` Bucket。
   - `waves-dev` 必须隔离为 **`waves-dev-public` / `waves-dev-private`**，防止开发联调上传/删除污染正式文件资产。

5. **FluxCD 版本与 API 兼容约束**
   - 集群运行 **Flux `v2.3.0`**（`source-controller v1.3.0`、`helm-controller v1.0.1`、`notification-controller v1.3.0`），对应 K8s `v1.28.2`。
   - 清单 API 版本必须沿用（参考 [deploy/flux/README.md](../deploy/flux/README.md)）：
     - `OCIRepository`: `source.toolkit.fluxcd.io/v1beta2`
     - `HelmRelease`: `helm.toolkit.fluxcd.io/v2`
     - `Provider` / `Alert`: `notification.toolkit.fluxcd.io/v1beta3`（`Alert` 使用 `spec.summary`）

6. **镜像源与仓库 Secrets 现状**
   - 节点已配置 `NO_PROXY` 放行 `*.aliyuncs.com`，集群拉取镜像走阿里云 ACR `registry.cn-hangzhou.aliyuncs.com/waves` 直连，不消耗代理流量。
   - GitHub 仓库已配置 Secrets：`ACR_REGISTRY`、`ACR_NAMESPACE`、`ACR_USERNAME`、`ACR_PASSWORD`、`FEISHU_WEBHOOK_URL`。
   - CI 推送镜像至 GHCR（`ghcr.io/3mol`）后，复用 [sync-images-acr.yml](../.github/workflows/sync-images-acr.yml) 同步至 ACR。

7. **Helm 默认运行时与 Dockerfile 避坑点**
   - 当前 [values.yaml](../deploy/helm/waves/values.yaml) 中 5 个双轨服务（`waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-stats`）默认配置为 `runtime: native`（`limits.memory: 256Mi–320Mi`、注入 `NATIVE_OPTS`、启动探针 `3s × 20 = 60s`）。
   - `waves-dev` 改跑 JVM JAR 时，**必须**将这 5 个服务切换为 `runtime: jvm`、`javaOpts`、JVM 内存配额及 JVM 启动探针（`5s × 30 = 150s`），否则会触发 OOMKill 或启动探针误杀。
   - 全部 8 个后端均已具备 JVM `Dockerfile`、容器端口统一 `8080` 且已拷贝 `/app/db/migration/<domain>`；实施时可顺带统一 [waves-supply-chain/Dockerfile](../waves-supply-chain/Dockerfile) 的默认 `JAVA_OPTS`（当前仅设 `-XX:MaxRAMPercentage=75`，其余 4 个双轨服务均已设 `-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai`）。

---

## 三、端到端流水线架构与预计耗时

### 3.1 架构流程

```mermaid
flowchart LR
    PR["PR 合入 dev 分支"] --> Trigger["push: branches dev (deploy-dev.yml)"]
    Trigger --> Plan["plan: 拉取上一版 OCI waves-dev Chart (按 waves.dev/git-sha 算增量)"]
    Plan --> Build["strategy.matrix 并行构建 (仅受影响服务走 JVM Dockerfile, 零 Native)"]
    Build --> GHCR["推送 GHCR 镜像 (tag: dev-short_sha, 禁打 latest)"]
    GHCR --> ACR["sync-images-acr.yml (仅同步变更镜像, sync_latest: false)"]
    ACR --> Chart["打包 OCI Chart (内置 JVM runtime 与配额) waves-dev:0.1.run"]
    Chart --> Flux["Flux OCIRepository (1m 轮询 waves-dev-chart)"]
    Flux --> HR["HelmRelease: waves-dev (仅滚动重启变更服务 Pod)"]
```

### 3.2 预计端到端耗时

| 变更场景 | 镜像构建（JVM 并行） | ACR 同步 | Chart 打包推送 | Flux 轮询生效 | 合计估算 |
| --- | --- | --- | --- | --- | --- |
| 单后端或仅前端改动 | ~1.5–2.5m | ~0.5m | ~0.3m | ~0.5–1.5m | **~3–5 分钟** |
| 全量 9 镜像（首次或改 `waves-common`） | ~3–4m | ~2.5m | ~0.3m | ~0.5–1.5m | **~6–8 分钟** |
| 仅修改 `deploy/helm/waves/**` | 0m（跳过） | 0m（跳过） | ~0.3m | ~0.5–1.5m | **~1–2 分钟** |
| 纯文档变更（`docs/`、`*.md` 等） | 0m（跳过） | 0m（跳过） | 0m（跳过） | — | **0 分钟（跳过）** |

> 相比正式版 Native 全量发布（约 13.5–15.5 分钟、累计计算 52–59 分钟），`dev` 全 JVM 增量链路可将日常单服务联调部署压缩至 **3–5 分钟**。

---

## 四、详细设计

### 4.1 Git 分支与触发策略

- **长期分支**：基于最新 `main`（`v1.1.1` 及合入本方案后的最新提交）创建并推送 `dev` 分支（当前阶段仅规划，实施时再创建）。
- **单测 CI 纳管**：更新 [ci.yml](../.github/workflows/ci.yml)，在 `pull_request.branches` 与 `push.branches` 中追加 `dev`（与现有 `main`、`develop`、`release/**`、`hotfix/**` 并行保留）。
- **新建 `.github/workflows/deploy-dev.yml`**：
  - 触发器：`push: branches: [dev]`，以及 `workflow_dispatch`（提供 `force_rebuild_all` 布尔输入）。
  - 并发控制：`concurrency: { group: deploy-dev, cancel-in-progress: false }`，确保连续合并时按序排队发布，避免 OCI Chart 版本与基线 SHA 竞态覆盖。
- **合入 `dev` 后的测试门禁权衡**：
  - **方案 A（推荐）**：PR 合入 `dev` 前由 `ci.yml` 强制通过差异单测与前端校验；合并后 `deploy-dev.yml` 直接并行打 JVM 镜像并部署（最快 **3–5 分钟**上线）。
  - **方案 B（更保守）**：`deploy-dev.yml` 内置差异单测 job，通过后再进入镜像构建（抵御直接 push 绕过 PR，但每次部署增加 **2–6 分钟**）。

### 4.2 增量基线计算与 Matrix 并行 JVM 构建

- **为何使用 Chart 注解而非 `github.event.before`**：
  - 在每次发布的 `waves-dev` `Chart.yaml` 中写入 `annotations["waves.dev/git-sha"]: "<完整commit_sha>"` 作为下一次增量的 diff base。
  - 相比 `github.event.before`，该基线能准确反映**集群实际已部署的最新代码版本**，可自然抵御前次构建失败、纯文档提交跳过以及 force-push 导致的漏编。
- **复用 [affected-modules.py](../.github/scripts/affected-modules.py)**：
  - 按 `git diff --name-only <last_chart_sha>...HEAD` 计算受影响服务（注意：由于 `IGNORE_RE` 忽略了 `deploy/helm/`，需在 `deploy-dev.yml` 的 `plan` job 中额外执行一次 `git diff --name-only <last_chart_sha>...HEAD -- deploy/helm/waves/` 检测 Chart 自身变更）：
    1. **存在受影响业务服务**：构建并推送受影响镜像，同步 ACR，发布新版 `waves-dev` OCI Chart。
    2. **仅 `deploy/helm/waves/**` 变更**：0 镜像构建、0 ACR 同步，保留上一版全部服务 `image.tag` 直接发布新版 OCI Chart。
    3. **既无业务变更也无 Chart 变更**（如纯文档 `docs/`、`*.md`）：直接跳过后续构建与 Chart 发布。
- **降级全量重建 9 镜像的 5 个条件**：
  1. 手动触发并勾选 `force_rebuild_all=true`；
  2. 无法拉取上一版 `oci://ghcr.io/3mol/charts/waves-dev` Chart（如首次发布）；
  3. 上一版 `Chart.yaml` 缺失 `annotations["waves.dev/git-sha"]` 或该 SHA 在当前仓库不可达（如被强推改写）；
  4. `affected-modules.py` 命中全局文件（根 `build.gradle.kts`、`settings.gradle.kts`、`gradle/libs.versions.toml`、`.github/scripts/` 等）；
  5. [merge-helm-image-tags.py](../.github/scripts/merge-helm-image-tags.py) `--check-only` 校验基线 Chart 无法解析全部未变更服务的镜像 Tag。
- **Matrix 并行 JVM 构建与缓存优化**：
  - 全部 8 个后端统一走各自 `Dockerfile`（JVM），使用 `strategy.matrix`（`fail-fast: false`）并行构建，而非像当前 `release-images.yml` 的 `release-jvm-and-frontend` 一样串行循环构建。
  - Buildx GHA 缓存使用独立 scope：`dev-jvm-<svc>` 与 `dev-frontend`，避免与正式版缓存互相驱逐。
  - **可选提速优化**：在后端 8 个 JVM `Dockerfile`（及后续按需推广至 `Dockerfile.native`）中引入 BuildKit `--mount=type=cache,target=/root/.gradle` 缓存挂载，进一步降低依赖下载与编译冷耗时。

### 4.3 镜像 Tag、ACR 同步与 OCI Chart 隔离

- **镜像 Tag 规范**：
  - 统一使用 `dev-<7位short_sha>`（如 `dev-e72a7b6`）。
  - **严禁**推送 `:latest` 标签，确保与正式环境 `v*` 镜像彻底隔离。
- **ACR 镜像同步**：
  - 复用现有 [sync-images-acr.yml](../.github/workflows/sync-images-acr.yml)，传入本次重建的服务列表及 `sync_latest: false`（双重保险：`sync-images-acr.yml` 本身仅在匹配 `^v[0-9]+\.[0-9]+\.[0-9]+$` 时才 retag `:latest`）。
  - **运维留意（Tag 数量上限）**：阿里云 ACR 个人版单仓库存在 Tag 数量上限（通常 500–1000 个）。高频合入 `dev` 后需定期清理过期 `dev-*` Tag（或后续评估增加定期保留最近 N 个版本的清理任务 / 独立 `waves-dev` ACR 命名空间）。
- **OCI Chart 仓库与版本策略**：
  - 发布至独立 OCI 仓库：`oci://ghcr.io/3mol/charts/waves-dev`（正式环境为 `oci://ghcr.io/3mol/charts/waves`）。
  - Chart 版本采用单调递增的 **`0.1.${GITHUB_RUN_NUMBER}`**，`appVersion` 为 `dev-<short_sha>`（匹配 Flux `semver: ">=0.1.0 <1.0.0"`，与集群现有 `medusa` Chart 模式一致，避免与正式版 `1.x` 混淆）。

### 4.4 Helm Chart JVM 自洽与零误重启

扩展 [merge-helm-image-tags.py](../.github/scripts/merge-helm-image-tags.py)（新增 `--jvm-all` 可选开关及配套单测 `test_merge_helm_image_tags.py`），仅在打包 `waves-dev` Chart 临时副本时覆写 `values.yaml`，**不改动正式版 `deploy/helm/waves/values.yaml` 默认值**，确保发布的 `waves-dev` OCI Chart 开箱自洽。

JVM 覆写后的资源配额与运行时参数表（统一 `runtime: jvm`、`javaOpts: "-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"`）：

| 服务 | 正式默认 runtime | `waves-dev` runtime | `requests`（CPU / Mem） | `limits`（CPU / Mem） | 启动探针（`period × threshold`） |
| --- | --- | --- | --- | --- | --- |
| `waves-auth` | `native` | **`jvm`** | `100m / 192Mi` | `500m / 512Mi` | `5s × 30`（150s） |
| `waves-base` | `native` | **`jvm`** | `100m / 192Mi` | `500m / 512Mi` | `5s × 30`（150s） |
| `waves-stats` | `native` | **`jvm`** | `100m / 192Mi` | `500m / 512Mi` | `5s × 30`（150s） |
| `waves-trade` | `native` | **`jvm`** | `100m / 256Mi` | `1000m / 640Mi` | `5s × 30`（150s） |
| `waves-supply-chain` | `native` | **`jvm`** | `100m / 256Mi` | `1000m / 640Mi` | `5s × 30`（150s） |
| `waves-connector` | `jvm` | `jvm` | `100m / 256Mi` | `1000m / 512Mi` | `5s × 30`（150s） |
| `waves-task` | `jvm` | `jvm` | `100m / 256Mi` | `1000m / 512Mi` | `5s × 30`（150s） |
| `waves-gateway` | `jvm` | `jvm` | `100m / 256Mi` | `1000m / 512Mi` | `5s × 30`（150s） |
| `waves-frontend` | nginx | nginx | `20m / 32Mi` | `200m / 128Mi` | 默认 |

**零误重启保障**：
- 继续复用 `waves.podLabels`（省略 `helm.sh/chart`，`app.kubernetes.io/version` 绑定该服务自身 `image.tag`）与仅哈希数据内容的 `checksum/common-config`、`checksum/secret`。
- 差异发布时未改动服务保留基线 Chart 中的 `image.tag` 且 `runtime/javaOpts/resources` 不变，PodTemplate 零变化，不会触发无关滚动重启。
- 注意：`waves-dev` 打包时 `helm lint --strict` 与 `helm template` 检查需同样覆盖默认配置和 `values-external.yaml`。

### 4.5 同集群命名空间隔离矩阵（`waves` vs `waves-dev`）

| 隔离维度 | 正式环境（`waves`） | 开发环境（`waves-dev`） |
| --- | --- | --- |
| Namespace / Helm Release | `waves` / `waves` | **`waves-dev` / `waves-dev`** |
| Flux `OCIRepository` | `oci://ghcr.io/3mol/charts/waves` | **`oci://ghcr.io/3mol/charts/waves-dev`** |
| Flux SemVer 范围 | `>=1.0.0 <2.0.0` | **`>=0.1.0 <1.0.0`** |
| 轮询周期（OCI / HelmRelease） | `2m` / `5m` | **`1m`** / `5m`（源更新即对账） |
| 后端运行时 | 5 Native + 3 JVM | **8 JVM** |
| 集群镜像拉取地址 | `registry.cn-hangzhou.aliyuncs.com/waves` (`vX.Y.Z`) | `registry.cn-hangzhou.aliyuncs.com/waves` (**`dev-<sha>`**) |
| 前端访问入口 | `http://192.168.22.167:30080` | **`http://192.168.22.167:30081`** |
| Traefik Ingress（可选） | 未启用 | 可选启用（如 `waves-dev.k8s.local`） |
| PG / Redis / Kafka | `waves` 内独立 StatefulSet + PVC（`5+1+5+1=12Gi`） | `waves-dev` 内独立 StatefulSet + PVC（`5+1+5+1=12Gi`） |
| RustFS S3 Buckets | `waves-public` / `waves-private` | **`waves-dev-public` / `waves-dev-private`** |
| 飞书通知策略 | CI 发布卡片 + Flux `error` 告警 | 待评审确认（推荐：CI 标注 `[waves-dev]` + Flux 仅 `error` 告警） |

**清单维护分工**：
- `waves-projects` 仓库内新增 `deploy/flux-dev/` 作为标准模板（`namespace.yaml`、`ocirepository.yaml`、`helmrelease.yaml`、`notification-provider.yaml`、`notification-alert.yaml`、`kustomization.yaml` 与 `README.md`）。
- 集群运维侧 `192.168.22.167:/home/huyujing/local-k8s/deployment/waves-dev/`（对应独立 Git 仓库 `local-k8s`）存放环境实装清单、RustFS `waves-dev-*` Bucket 自动初始化与 `install.sh` / `uninstall.sh`（严格不将飞书 Webhook 与 S3 Secret 入库）。

---

## 五、分阶段实施清单与验收标准

### Phase 1：仓库改动与单元测试
- [ ] 更新 [ci.yml](../.github/workflows/ci.yml)：纳入 `dev` 分支的 `pull_request` 与 `push`。
- [ ] 增强 [merge-helm-image-tags.py](../.github/scripts/merge-helm-image-tags.py)：支持 `--jvm-all`（切换 5 个双轨服务的 `runtime`、`javaOpts` 与 JVM `resources`），并补充 `.github/scripts/tests/test_merge_helm_image_tags.py` 自测覆盖。
- [ ] 新增 `.github/workflows/deploy-dev.yml`：实现基于 `waves.dev/git-sha` 的增量计算、`strategy.matrix` 并行 JVM 构建、禁打 `:latest`、ACR 同步（`sync_latest: false`）、OCI `waves-dev` Chart 打包推送及可选 `[waves-dev]` 飞书卡片。
- [ ] 统一 [waves-supply-chain/Dockerfile](../waves-supply-chain/Dockerfile) 默认 `JAVA_OPTS`（与其余 4 个双轨服务对齐）；视确认结果补充后端 `Dockerfile` BuildKit `/root/.gradle` 缓存挂载。
- [ ] 新增 `deploy/flux-dev/` 模板目录（适配 Flux `v2.3.0` API 版本与 `waves-dev` 隔离参数）。
- [ ] 本地校验：`python3 .github/scripts/tests/test_affected_modules.py .`、`python3 .github/scripts/tests/test_merge_helm_image_tags.py`、`helm lint deploy/helm/waves --strict` 及 YAML 校验全部通过。

### Phase 2：创建 `dev` 分支与流水线验证
- [ ] 基于合入 Phase 1 后的 `main` 创建并推送 `dev` 分支。
- [ ] **首轮全量场景**：触发 `deploy-dev.yml`，确认 9 个镜像以 `dev-<sha>` 推送至 GHCR/ACR（未改动 `:latest`），`oci://ghcr.io/3mol/charts/waves-dev:0.1.1` 发布成功且 `Chart.yaml` 含 `waves.dev/git-sha`。
- [ ] **二次单服务增量场景**：修改单一领域模块（如 `waves-goods`）合入 `dev`，确认仅重建 `waves-trade` 并更新其 `image.tag`，其余 8 个服务保持基线 Tag。
- [ ] **纯文档跳过场景**：修改 `docs/` 或 `*.md` 合入 `dev`，确认 0 镜像构建且跳过 Chart 发布。

### Phase 3：集群 `waves-dev` 部署与端到端验收
- [ ] 在 `192.168.22.167` 创建/更新 `local-k8s/deployment/waves-dev/`（`waves-dev` 命名空间、`NodePort 30081`、`waves-dev-public` / `waves-dev-private` Bucket、`waves-storage-secrets` 与可选 `feishu-webhook`）。
- [ ] 验收 **12 个 Pod（8 后端 + 1 前端 + PG/Redis/Kafka）全部 `1/1 Running` 且无 OOMKill / Restart**。
- [ ] 验收 **`http://192.168.22.167:30081`** 登录与接口连通正常，上传测试文件落入 **`waves-dev-public`**（不写入 `waves-public`）。
- [ ] 验收 **差异升级零误重启**：单服务发版后仅对应 Deployment 的 Pod 发生重建，其余 Pod `AGE` 保持不变。
- [ ] 验收 **`waves` 正式环境零受影响**：正式命名空间 Pod、`NodePort 30080`、`:latest` 镜像与 `waves-public` 数据均无变化。

---

## 六、待确认决策项（PR 评审勾选清单）

实施前请确认以下 4 项（括号内为推荐默认值）：

- [ ] **1. 命名空间与访问方式**：使用 `waves-dev` + `NodePort 30081` + RustFS `waves-dev-public` / `waves-dev-private`（推荐）；是否需要额外启用 Traefik Ingress 域名（如 `waves-dev.k8s.local`）？
- [ ] **2. 合入 `dev` 后的测试门禁**：
  - 方案 A（推荐）：PR 合入前由 `ci.yml` 把关，合入后 `deploy-dev.yml` 直接构建部署（3–5 分钟）；
  - 方案 B：`deploy-dev.yml` 内再跑一次差异单测再构建（+2–6 分钟）。
- [ ] **3. 飞书通知策略**：保留 CI `[waves-dev]` 卡片 + Flux 仅 `error` 告警（推荐），还是完全关闭 `dev` 飞书通知？
- [ ] **4. 集群落盘与首轮部署范围**：实施阶段除提交 `waves-projects` 代码与创建 `dev` 分支外，是否同步在 `192.168.22.167` 落盘 `/home/huyujing/local-k8s/deployment/waves-dev/` 并完成集群部署验收（推荐）？
