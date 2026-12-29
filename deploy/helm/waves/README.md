# Waves Helm Chart（k3s / amd64）

面向单机或测试 **k3s（amd64）** 集群的一键部署 Chart：
- 默认内置轻量 **PostgreSQL 16**（幂等自动初始化 12 个数据库与受限账号，`max_connections=300`）、**Redis 7**、**Kafka KRaft**；
- 编排 **11 个 GraalVM Native 服务 + 2 个 JVM 服务（`waves-gateway`、`waves-task`）+ 前端（`waves-frontend`）**；
- 默认通过 **`NodePort: 30080`** 暴露前端，并以 ConfigMap 覆写 Nginx 配置去除 Docker 内置 DNS（`127.0.0.11`）依赖，开箱即用；
- 支持一键关闭内置中间件，切换外部托管 PG / Redis / Kafka（见 `values-external.yaml`）。

> **资源建议（k3s 单机）**：建议节点至少 **4 vCPU / 6 GiB 内存**（实际稳态约 2.5–3.5 GiB，11 个 Native 服务合计仅 ~1.1 GiB）。
>
> **命名空间隔离约定**：由于网关与 OpenFeign 默认使用短域名 `http://waves-<svc>:8080`，Chart 中所有 Service / Workload 名称固定为 `waves-*`（不加 Release 前缀）。多套环境请部署在不同 Namespace 中。

---

## 一、快速安装（k3s）

### 方式 A：从 GHCR OCI 仓库直接安装（推荐）

```bash
# 若 GHCR 包为 Private，先登录并创建 imagePullSecret
# helm registry login ghcr.io -u <github-user>
# kubectl create namespace waves
# kubectl create secret docker-registry ghcr-cred \
#   --docker-server=ghcr.io \
#   --docker-username=<github-user> \
#   --docker-password=<PAT> \
#   -n waves

helm upgrade --install waves oci://ghcr.io/3mol/charts/waves \
  --version 1.0.0 \
  -n waves --create-namespace
  # 私有镜像追加：--set 'global.imagePullSecrets[0].name=ghcr-cred'
```

### 方式 B：从本地仓库安装

```bash
helm upgrade --install waves deploy/helm/waves \
  -n waves --create-namespace
```

### 获取访问地址

```bash
kubectl get pods,svc,pvc -n waves
NODE_IP=$(kubectl get nodes -o jsonpath='{.items[0].status.addresses[?(@.type=="InternalIP")].address}')
echo "http://${NODE_IP}:30080"
```

默认首次引导账号（可通过 `secrets.bootstrapPasswords` 覆盖）：
- `admin` / `Admin@123456`
- `operator` / `Operator@123456`
- `viewer` / `Viewer@123456`

---

## 二、常用场景切换

### 1. 升级到新版本（例如 `v1.0.1`）

```bash
helm upgrade waves oci://ghcr.io/3mol/charts/waves --version 1.0.1 -n waves
# 如使用本地 Chart 仅切换镜像 Tag：
helm upgrade waves deploy/helm/waves -n waves --reuse-values --set global.image.tag=v1.0.1
```

### 2. 开启 `waves-order-sync` Mock 拉单或对接 Medusa

```bash
# 开启 Mock 拉单演示数据
helm upgrade waves deploy/helm/waves -n waves --reuse-values \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MOCK_ENABLED='"true"'

# 对接真实 Medusa v2（关闭 Mock）
helm upgrade waves deploy/helm/waves -n waves --reuse-values \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MOCK_ENABLED='"false"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_ENABLED='"true"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_BASE_URL='"http://<medusa-host>:9000"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_API_KEY='"<api-key>"'
```

### 3. 切换外部 PostgreSQL / Redis / Kafka

参考 [`values-external.yaml`](./values-external.yaml)，提前建好 12 库/账号与 `waves-external-secrets` 后执行：

```bash
helm upgrade --install waves deploy/helm/waves \
  -n waves --create-namespace \
  -f deploy/helm/waves/values-external.yaml
```

### 4. 改用 Ingress（如 k3s 内置 Traefik）

```bash
helm upgrade waves deploy/helm/waves -n waves --reuse-values \
  --set frontend.service.type=ClusterIP \
  --set ingress.enabled=true \
  --set ingress.className=traefik \
  --set 'ingress.hosts[0].host=waves.example.com'
# 若启用 HTTPS，同时设置 --set auth.cookieSecure=true
```

### 5. 对接集群已有 RustFS（或任意 S3 协议对象存储）

```bash
helm upgrade waves deploy/helm/waves -n waves --reuse-values \
  --set storage.provider=s3 \
  --set storage.s3.endpoint=http://rustfs-svc.rustfs.svc.cluster.local:9000 \
  --set storage.s3.pathStyleAccess=true \
  --set storage.s3.publicBucket=waves-public \
  --set storage.s3.privateBucket=waves-private \
  --set storage.s3.nginxProxy.enabled=true \
  --set secrets.s3AccessKey='<ak>' \
  --set secrets.s3SecretKey='<sk>'
```

切到 S3 后可按需关闭 `waves-task` 本地 PVC（`--set services.waves-task.persistence.enabled=false`），并支持多副本扩展；若需切换至 Cloudflare R2 / AWS S3 / 阿里云 OSS / 腾讯云 COS，只需调整 `endpoint`、`region`、`pathStyleAccess` 与 `publicBaseUrl`，无需修改代码或刷库（详情见 [`docs/lightweight-object-storage-design.md`](../../../docs/lightweight-object-storage-design.md)）。

### 6. 导出纯 K8s YAML 清单（GitOps / 离线检查）

```bash
helm template waves deploy/helm/waves -n waves > waves-manifests.yaml
```

---

## 三、注意事项与排障

1. **单副本约束**：`waves-task`（本地 PVC 存储导出文件）、`waves-order-sync`（无分布式锁定时拉单）、`waves-inventory`（渠道库存定时对账）在接入 S3 对象存储和分布式锁前请保持 `replicas: 1`。
2. **Kafka 卷权限**：`confluentinc/cp-kafka:7.7.0` 以 UID `1000` 运行，Chart 已内置 `fix-permissions` initContainer 自动修正 k3s `local-path` 卷属主。
3. **PostgreSQL 数据目录**：Chart 已设置 `PGDATA=/var/lib/postgresql/data/pgdata`，避免挂载卷根目录非空导致 `initdb` 失败。
4. **查看启动进度与日志**：
   ```bash
   kubectl get events -n waves --sort-by=.lastTimestamp | tail -n 30
   kubectl logs -f sts/waves-postgres -n waves
   kubectl logs -f sts/waves-kafka -n waves
   kubectl logs -f deploy/waves-goods -n waves -c wait-for-deps
   kubectl logs -f deploy/waves-goods -n waves
   ```
5. **卸载与清理数据**：
   ```bash
   helm uninstall waves -n waves
   # 如需同时清空数据库、Redis、Kafka 和 task PVC 数据：
   kubectl delete pvc -n waves --all
   ```

---

## 四、自动更新与飞书群通知（Flux CD）

如需在发布新 `v*` Tag 后由集群自动拉取升级并将结果推送到飞书群，请参见 [`deploy/flux/README.md`](../../flux/README.md)。
