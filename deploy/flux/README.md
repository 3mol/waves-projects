# Flux CD 自动更新与飞书群通知（k3s / amd64）

本目录提供一套**同 Namespace（`waves`）单点收敛**的 Flux v2.10+ GitOps 清单，实现：
1. 自动监听 GHCR OCI 仓库中的 Waves Helm Chart（`oci://ghcr.io/3mol/charts/waves`）；
2. 发现符合 SemVer 范围（默认 `>=1.0.0 <2.0.0`）的新版本后，自动触发 `HelmRelease` 原子升级（失败自动回滚）；
3. 通过 Flux 原生飞书/Lark Notification（`type: lark`）将真实 Helm 安装/升级成功、失败与回滚事件实时推送到飞书群。

```mermaid
flowchart LR
    Tag["git tag vX.Y.Z"] --> CI["release-images.yml<br/>推送 14 镜像 + OCI Chart"]
    CI -. "可选：CI 构建完成卡片<br/>（待 Flux 部署）" .-> FS["飞书群自定义机器人"]
    CI --> GHCR["GHCR OCI<br/>charts/waves"]
    GHCR -- "每 2m 轮询 SemVer" --> OCI["Flux OCIRepository<br/>waves-chart"]
    OCI --> HR["Flux HelmRelease<br/>waves (失败自动回滚)"]
    HR --> K3S["k3s Namespace: waves<br/>(14 服务 + 内置中间件)"]
    HR --> Alert["Flux Alert + Provider<br/>(type: lark)"]
    Alert -- "部署结果/回滚卡片" --> FS
```

---

## 一、前置准备

### 1. 在 k3s 安装 Flux CLI 与控制器

```bash
# 安装 Flux CLI
curl -s https://fluxcd.io/install.sh | sudo bash

# 检查集群兼容性（k3s 需指定 kubeconfig，如 export KUBECONFIG=/etc/rancher/k3s/k3s.yaml）
flux check --pre

# 安装 Flux 控制器（仅需 source/helm/notification 即可覆盖本方案）
flux install --components=source-controller,helm-controller,notification-controller
flux check
```

> **版本提示**：
> - 本目录使用 Flux v2.10+ 正式 GA 的 `notification.toolkit.fluxcd.io/v1`。若集群运行的是 Flux v2.6–v2.9，请将 [notification-provider.yaml](./notification-provider.yaml) 与 [notification-alert.yaml](./notification-alert.yaml) 的 `apiVersion` 改为 `notification.toolkit.fluxcd.io/v1beta3`，并将 `Alert.spec.eventMetadata.summary` 改为 `Alert.spec.summary`。
> - 若集群为较老的 **Kubernetes `v1.28`**（如旧版 kubeadm），请固定安装 **Flux `v2.3.0`**（`curl -s https://fluxcd.io/install.sh | sudo FLUX_VERSION=2.3.0 bash` 与 `flux install --version=v2.3.0 ...`），并额外将 [ocirepository.yaml](./ocirepository.yaml) 的 `apiVersion` 改为 `source.toolkit.fluxcd.io/v1beta2`、`Provider`/`Alert` 改为 `notification.toolkit.fluxcd.io/v1beta3`（`Alert.spec.summary`）。

### 2. 创建飞书群自定义机器人

1. 在目标飞书群打开 **设置 → 群机器人 → 添加机器人 → 自定义机器人**。
2. **安全设置（重要）**：
   - Flux 原生 `type: lark` Provider **不支持飞书「签名校验」**；
   - 请选择 **「自定义关键词」** 并填入 `waves`（Flux `Alert` 事件元数据及资源名均包含 `waves`），或选择 **「IP 白名单」** 填入 k3s 节点出口 IP。
   - 若同时开启 CI 发布通知（见下方第六节），可另建支持签名校验的机器人，或共用填写 `waves` 关键词的机器人。
3. 复制生成的 Webhook URL：`https://open.feishu.cn/open-apis/bot/v2/hook/<YOUR-TOKEN>`。

---

## 二、创建密钥 Secret（不入库）

先创建命名空间与飞书 Webhook Secret（模板参考 [secret-templates/](./secret-templates/)）：

```bash
kubectl create namespace waves --dry-run=client -o yaml | kubectl apply -f -

kubectl create secret generic feishu-webhook \
  -n waves \
  --from-literal=address='https://open.feishu.cn/open-apis/bot/v2/hook/<YOUR-TOKEN>'
```

**（仅 Private GHCR 包需要）** 创建拉取凭据：

```bash
kubectl create secret docker-registry ghcr-auth \
  -n waves \
  --docker-server=ghcr.io \
  --docker-username=<github-user> \
  --docker-password=<PAT-with-read:packages>
```

然后：
1. 取消 [ocirepository.yaml](./ocirepository.yaml) 中 `secretRef.name: ghcr-auth` 的注释；
2. 创建覆写 ConfigMap 传入 `imagePullSecrets`（无需改动 Chart 默认值）：
   ```bash
   kubectl create configmap waves-values-override -n waves --from-literal=values.yaml='
   global:
     imagePullSecrets:
       - name: ghcr-auth
   '
   ```

---

## 三、部署 Flux 清单

### 方式 A：直接应用本目录（推荐快速接入）

```bash
kubectl apply -k deploy/flux
```

> **接管已有 Helm Release**：如果你之前已经执行过 `helm install waves ... -n waves`，由于本清单使用相同的 `releaseName: waves` 与 `targetNamespace: waves`，Flux `HelmRelease` 会自动识别并平滑接管现有 Release。

### 方式 B：完整 GitOps Bootstrap（可选）

若希望连 `deploy/flux` 本身的改动也自动从 Git 同步，可使用 `flux bootstrap github` 将本目录纳入集群 `GitRepository` + `Kustomization` 管理：

```bash
export GITHUB_TOKEN=<PAT>
flux bootstrap github \
  --owner=3mol \
  --repository=waves-projects \
  --branch=main \
  --path=deploy/flux \
  --personal
```

---

## 四、常用运维与排障命令

```bash
# 1. 查看 OCI Chart 拉取版本、HelmRelease 状态与通知配置
flux get sources oci -n waves
flux get helmreleases -n waves
flux get alert-providers,alerts -n waves

# 2. 不等轮询周期，立即触发检查与升级
flux reconcile source oci waves-chart -n waves
flux reconcile helmrelease waves -n waves

# 3. 排查飞书通知是否发送成功
kubectl logs -n flux-system deploy/notification-controller --tail=100

# 4. 临时暂停 / 恢复自动升级（例如变更窗口冻结）
flux suspend helmrelease waves -n waves
flux resume helmrelease waves -n waves

# 5. 查看 Kubernetes 事件
kubectl get events -n waves --sort-by=.lastTimestamp | tail -n 30
```

---

## 五、可选：覆写 Chart 配置（不改 Git）

[helmrelease.yaml](./helmrelease.yaml) 已挂载可选 ConfigMap `waves-values-override`。例如开启 `waves-connector` Mock 拉单或切换外部数据库时，只需更新该 ConfigMap 并触发 `reconcile`：

```bash
kubectl create configmap waves-values-override -n waves --from-literal=values.yaml='
services:
  waves-connector:
    extraEnv:
      WAVES_SYNC_MOCK_ENABLED: "true"
' --dry-run=client -o yaml | kubectl apply -f -

flux reconcile helmrelease waves -n waves
```

---

## 六、可选：开启 CI 构建完成飞书通知（待 Flux 部署）

[`.github/workflows/release-images.yml`](../../.github/workflows/release-images.yml) 的 `release-helm-chart` 任务已内置可选的飞书卡片通知步骤（仅表示镜像与 Helm Chart 已构建并推送至 GHCR，**真实集群部署结果以 Flux `HelmRelease` Alert 通知为准**）：
- 在 GitHub 仓库 **Settings → Secrets and variables → Actions** 中新增：
  - `FEISHU_WEBHOOK_URL`：飞书群机器人 Webhook 地址（未配置时自动跳过，不影响发布）；
  - `FEISHU_WEBHOOK_SECRET`：可选，若机器人开启了「签名校验」，填写签名密钥后 CI 会自动计算 HMAC-SHA256 `timestamp` 与 `sign`。
- 发布卡片标题包含 `waves` 关键词，同时兼容飞书「自定义关键词」校验。

---

## 七、可选：同步 Waves 镜像到阿里云 ACR

若集群节点拉取 `ghcr.io` 较慢或需减少代理流量，可将 14 个 Waves 业务/前端镜像同步至阿里云 ACR（基础设施镜像与 Helm Chart 保持默认不变）：

1. 在阿里云 ACR 命名空间中开启「自动创建仓库」，并在 GitHub 仓库 **Settings → Secrets and variables → Actions** 中配置以下 4 个 Secret：
   - `ACR_REGISTRY`：例如 `<ACR_REGISTRY>`
   - `ACR_NAMESPACE`：例如 `<ACR_NAMESPACE>`
   - `ACR_USERNAME`：ACR 访问凭证用户名
   - `ACR_PASSWORD`：ACR 固定密码
2. **同步历史版本（无需重编译）**：在 GitHub Actions 中手动触发 [`.github/workflows/sync-images-acr.yml`](../../.github/workflows/sync-images-acr.yml) 并填入目标 `tag`（如 `v1.0.1`）。
3. **新版本自动同步**：[`release-images.yml`](../../.github/workflows/release-images.yml) 会在推送 GHCR 镜像后、发布 OCI Helm Chart 前自动调用 `sync-images-acr.yml`（未配置上述 4 个 Secret 时自动跳过，不影响默认发布流程）。
4. **集群侧仅替换 Waves 镜像源**：在 `HelmRelease.spec.values`（或 `waves-values-override` ConfigMap）中覆写 `global.image.registry` 与 `global.image.owner` 即可，PostgreSQL / Redis / Kafka / busybox 保持 Chart 默认值：
   ```yaml
   values:
     global:
       image:
         registry: "<ACR_REGISTRY>"
         owner: "<ACR_NAMESPACE>"
   ```
