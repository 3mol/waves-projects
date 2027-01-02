# Waves 开发环境 Flux CD 模板（`waves-dev`）

本目录是面向 `dev` 分支（全 JVM 自动 CI/CD）的标准 Flux CD 清单模板，适配集群 **Flux `v2.3.0` / Kubernetes `v1.28.2`**：

- **命名空间隔离**：使用独立命名空间 `waves-dev`（避开集群已有的 `dev` 与正式环境 `waves`）。
- **独立 OCI Chart 与版本范围**：跟踪 `oci://ghcr.io/3mol/charts/waves-dev`，SemVer 限定 `>=0.1.0 <1.0.0`（`0.1.${GITHUB_RUN_NUMBER}`），每 `1m` 轮询。
- **独立入口与存储桶**：前端固定 `NodePort: 30081`（正式环境为 `30080`），RustFS 对象存储 Bucket 固定 `waves-dev-public` / `waves-dev-private`。
- **通知策略**：CI（[`.github/workflows/deploy-dev.yml`](../../.github/workflows/deploy-dev.yml)）仅发送「镜像与 Chart 构建完成（待 Flux 部署）」提示卡片；Flux Alert 仅监听 `HelmRelease`（`eventSeverity: info`），在集群真实完成 Helm 安装/升级、失败或回滚后推送「Flux 实际部署结果」通知（不监听 `OCIRepository` 避免 `ghcr.io` 轮询抖动刷屏）。

---

## 一、前置准备（命名空间与密钥）

先创建命名空间（或在应用 `kustomization.yaml` 后补齐 Secret）：

```bash
kubectl create namespace waves-dev
```

### 1. 飞书告警 Webhook（可选）

```bash
kubectl create secret generic feishu-webhook \
  -n waves-dev \
  --from-literal=address='https://open.feishu.cn/open-apis/bot/v2/hook/<YOUR-TOKEN>'
```

### 2. Private GHCR 拉取凭据（仅私有包需要）

```bash
kubectl create secret docker-registry ghcr-auth \
  -n waves-dev \
  --docker-server=ghcr.io \
  --docker-username=<github-user> \
  --docker-password=<PAT-with-read:packages>
```

同时取消 [ocirepository.yaml](./ocirepository.yaml) 中 `secretRef.name: ghcr-auth` 的注释。

### 3. RustFS 独立 Bucket 初始化与 ACR 覆写（推荐）

请确保共享 RustFS（`http://rustfs-svc.rustfs.svc.cluster.local:9000`）已创建隔离 Bucket `waves-dev-public` 与 `waves-dev-private`（或在启用 `autoCreateBuckets: true` 时由应用启动自动创建，并提前准备包含 S3 凭据的 Secret）。

通过 `waves-dev-values-override` ConfigMap 覆写阿里云 ACR 镜像源与 RustFS 配置（不改动 Git）：

```bash
kubectl create configmap waves-dev-values-override -n waves-dev --from-literal=values.yaml='
global:
  image:
    registry: "<ACR_REGISTRY>"
    owner: "<ACR_NAMESPACE>"
storage:
  provider: "s3"
  s3:
    endpoint: "http://rustfs-svc.rustfs.svc.cluster.local:9000"
    publicBaseUrl: "/storage/waves-dev-public"
    publicBucket: "waves-dev-public"
    privateBucket: "waves-dev-private"
    autoCreateBuckets: true
    nginxProxy:
      enabled: true
      pathPrefix: "/storage"
      upstreamUrl: "http://rustfs-svc.rustfs.svc.cluster.local:9000"
' --dry-run=client -o yaml | kubectl apply -f -
```

> 注意：如启用 `storage.provider: "s3"`，请提前在 `waves-dev` 命名空间准备好包含 `WAVES_STORAGE_S3_ACCESS_KEY` / `WAVES_STORAGE_S3_SECRET_KEY` 的 Secret（可通过 `secrets.existingSecret` 引用，或直接设置 `secrets.s3AccessKey` / `secrets.s3SecretKey`——切勿将真实密钥提交至 Git）。

---

## 二、部署与常用运维命令

```bash
# 应用全部清单
kubectl apply -k deploy/flux-dev

# 查看 OCI Source 与 HelmRelease 状态
flux get sources oci -n waves-dev
flux get helmreleases -n waves-dev
flux get alert-providers,alerts -n waves-dev

# 立即触发对账升级
flux reconcile source oci waves-dev-chart -n waves-dev
flux reconcile helmrelease waves-dev -n waves-dev

# 临时暂停 / 恢复自动升级
flux suspend helmrelease waves-dev -n waves-dev
flux resume helmrelease waves-dev -n waves-dev

# 查看 Pod 状态与事件
kubectl get pods,svc,pvc -n waves-dev
kubectl get events -n waves-dev --sort-by=.lastTimestamp | tail -n 30
```

访问入口：`http://<NODE_IP>:30081`。

---

## 三、环境清单分工说明

- 本目录（`waves-projects/deploy/flux-dev/`）维护标准模板。
- 集群运维侧建议在独立仓库 `local-k8s/deployment/waves-dev/` 存放环境实装清单、RustFS `waves-dev-*` 桶初始化脚本与 `install.sh` / `uninstall.sh`（严格不将任何 Secret / Webhook 入库）。
