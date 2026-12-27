# Medusa v2 独立 Kubernetes / k3s 部署清单

将 Medusa v2 商城部署在独立的 `medusa` Namespace 中，与 Waves 主 ERP 生命周期完全解耦。

**关键设计：**
- 内置轻量 PostgreSQL 16（`5Gi` PVC）+ Redis 7（`1Gi` PVC）；
- `medusa` 与 `storefront` 以**双容器同 Pod** 部署，通过 `emptyDir` 共享 `/shared/publishable.env`（无需 RWX 存储），Storefront 服务端经 `http://127.0.0.1:9000` 回环调用后端；
- 默认通过 NodePort 暴露：`31900`（Medusa API / Admin）、`31800`（Storefront 前台）；
- 依赖 `3mol/medusa-dtc-starter`（提交 `bbf3d27` 及之后镜像）支持的 `ADMIN_ALLOWED_HOSTS=true`、`MEDUSA_ADMIN_HMR=false`、`DATABASE_SSL=false`；
- `STORE_CORS` / `ADMIN_CORS` / `AUTH_CORS` 联调期使用 Medusa 原生 `/regex/` 匹配任意 HTTP/HTTPS 来源（生产请收敛为具体域名）。

---

## 一、一键部署与注入节点 IP

```bash
# 1. 部署到独立 medusa 命名空间
kubectl apply -k deploy/medusa/k8s

# 2. 将浏览器端访问地址替换为实际节点 IP（或外部域名）
export NODE_IP=$(kubectl get nodes -o jsonpath='{.items[0].status.addresses[?(@.type=="InternalIP")].address}')
kubectl patch configmap medusa-config -n medusa --type merge -p "{
  \"data\": {
    \"NEXT_PUBLIC_MEDUSA_BACKEND_URL\": \"http://${NODE_IP}:31900\",
    \"NEXT_PUBLIC_BASE_URL\": \"http://${NODE_IP}:31800\"
  }
}"
kubectl rollout restart deploy/medusa -n medusa

# 3. 观察启动进度（首次冷启动含迁移与种子数据，约 1–3 分钟）
kubectl get pods,svc,pvc -n medusa -w
```

### 访问入口

| 服务 | 地址 | 说明 |
|------|------|------|
| Storefront 前台 | `http://<NODE_IP>:31800` | Next.js 商城前台（首次打开页面会触发 dev 编译） |
| Medusa Admin 后台 | `http://<NODE_IP>:31900/app` | 默认账号 `admin@medusa.local` / `supersecret` |
| Health 检查 | `http://<NODE_IP>:31900/health` | 返回 `OK` |
| 集群内网 API 地址 | `http://medusa.medusa.svc.cluster.local:9000` | 供 `waves` 命名空间的 `waves-order-sync` 直连 |

---

## 二、可选：导入 50 条演示商品

```bash
kubectl exec -n medusa deploy/medusa -c medusa -- \
  sh -c "cd /server/apps/backend && pnpm medusa exec ./src/scripts/seed-demo-products.ts"
```

---

## 三、跨 Namespace 对接 Waves `waves-order-sync`

1. 登录 `http://<NODE_IP>:31900/app` → **Settings → Secret API Keys** 创建一个 `sk_...` 密钥；
2. 在 Waves 基础数据中确保存在店铺 `MEDUSA`（平台 `INDEPENDENT`），并在商品中心建立对应 `ON_SALE` 刊登；
3. 开启 `waves-order-sync` 真实拉单（二选一）：

### 方式 A：通过 Flux `waves-values-override` ConfigMap（推荐）

```bash
kubectl create configmap waves-values-override -n waves --from-literal=values.yaml='
services:
  waves-order-sync:
    extraEnv:
      WAVES_SYNC_MOCK_ENABLED: "false"
      WAVES_SYNC_MEDUSA_ENABLED: "true"
      WAVES_SYNC_MEDUSA_BASE_URL: "http://medusa.medusa.svc.cluster.local:9000"
      WAVES_SYNC_MEDUSA_API_KEY: "sk_YOUR_SECRET_API_KEY"
      WAVES_SYNC_MEDUSA_SHOP_CODE: "MEDUSA"
' --dry-run=client -o yaml | kubectl apply -f -

flux reconcile helmrelease waves -n waves
```

### 方式 B：通过 Helm CLI 直接升级

```bash
helm upgrade waves oci://ghcr.io/3mol/charts/waves --version <ver> -n waves --reuse-values \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MOCK_ENABLED='"false"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_ENABLED='"true"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_BASE_URL='"http://medusa.medusa.svc.cluster.local:9000"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_API_KEY='"sk_YOUR_SECRET_API_KEY"' \
  --set services.waves-order-sync.extraEnv.WAVES_SYNC_MEDUSA_SHOP_CODE='"MEDUSA"'
```

---

## 四、常用运维命令

```bash
# 更新到 latest 最新镜像（imagePullPolicy 已设为 Always）
kubectl rollout restart deploy/medusa -n medusa

# 查看两个容器日志
kubectl logs -f deploy/medusa -n medusa -c medusa
kubectl logs -f deploy/medusa -n medusa -c storefront

# 彻底卸载（含清空数据库与 Redis PVC）
kubectl delete -k deploy/medusa/k8s
# kubectl delete namespace medusa   # 上一步已删除 Namespace 及其 PVC
```
