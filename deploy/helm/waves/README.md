# Waves Helm Chart（k3s / amd64）

面向单机或测试 **k3s（amd64）** 集群的一键部署 Chart：
- 默认内置轻量 **PostgreSQL 16**（幂等自动初始化 7 个数据库与受限账号，`max_connections=300`）、**Redis 7**、**Kafka KRaft**；
- 编排 **5 个 GraalVM Native 服务（`waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-stats`）+ 3 个 JVM 服务（`waves-gateway`、`waves-task`、`waves-connector`）+ 前端（`waves-frontend`）**；
- 支持按服务独立锁定 `image.tag`（配合 `release-images.yml` 差异化发布，未改动服务 PodTemplate 零变化、不触发无关滚动重启）；
- 默认通过 **`NodePort: 30080`** 暴露前端，并以 ConfigMap 覆写 Nginx 配置去除 Docker 内置 DNS（`127.0.0.11`）依赖，开箱即用；
- 支持一键关闭内置中间件，切换外部托管 PG / Redis / Kafka（见 `values-external.yaml`）。

> **命名空间隔离约定**：由于网关与 OpenFeign 默认使用短域名 `http://waves-<svc>:8080`，Chart 中所有 Service / Workload 名称固定为 `waves-*`（不加 Release 前缀）。多套环境请部署在不同 Namespace 中。

---

## 一、快速安装（k3s）

```bash
helm upgrade --install waves oci://ghcr.io/3mol/charts/waves \
  --version 2.0.0 \
  -n waves --create-namespace
```

从本地仓库安装：

```bash
helm upgrade --install waves deploy/helm/waves -n waves --create-namespace
```

## 二、常用场景切换

### 1. 开启 `waves-connector` Mock 拉单或对接 Medusa

```bash
# 开启 Mock 拉单演示数据
helm upgrade waves deploy/helm/waves -n waves --reuse-values \
  --set services.waves-connector.extraEnv.WAVES_SYNC_MOCK_ENABLED='"true"'

# 对接真实 Medusa v2（关闭 Mock）
helm upgrade waves deploy/helm/waves -n waves --reuse-values \
  --set services.waves-connector.extraEnv.WAVES_SYNC_MOCK_ENABLED='"false"' \
  --set services.waves-connector.extraEnv.WAVES_SYNC_MEDUSA_ENABLED='"true"' \
  --set services.waves-connector.extraEnv.WAVES_SYNC_MEDUSA_BASE_URL='"http://<medusa-host>:9000"' \
  --set services.waves-connector.extraEnv.WAVES_SYNC_MEDUSA_API_KEY='"<api-key>"'
```

### 2. 切换外部 PostgreSQL / Redis / Kafka

参考 [`values-external.yaml`](./values-external.yaml)，提前建好 7 库/账号与 `waves-external-secrets` 后执行：

```bash
helm upgrade --install waves deploy/helm/waves \
  -n waves --create-namespace \
  -f deploy/helm/waves/values-external.yaml
```

## 三、注意事项

1. **副本与多副本扩缩容**：`waves-connector`（定时拉单）与 `waves-supply-chain`（渠道库存定时对账）已接入 Redis 分布式锁，默认保持 `replicas: 1`，可按需调高至 `2+` 实现多副本高可用；`waves-task` 在使用本地 PVC 存储（`storage.provider=local`）时请保持 `replicas: 1`。
2. **查看日志**：`kubectl logs -f deploy/waves-trade -n waves`、`kubectl logs -f deploy/waves-supply-chain -n waves`。
3. **自动更新与飞书通知**：请参见 [`deploy/flux/README.md`](../../flux/README.md)。
