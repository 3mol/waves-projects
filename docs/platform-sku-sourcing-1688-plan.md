# 平台 SKU 采集方案（1688 · Apify `scrapewise/alibaba-1688-scraper` + 素材中心归档）

> **状态**：已迁移至 `dev`（Gradle 架构 · `waves-trade/goods`）并复用 `waves-base` 素材中心 + RustFS/S3
>
> **核心目标**：在不改动 `spu` / `sku` / `goods` / `attribute_def` / `category` 存量表、不重复造 S3 客户端或独立素材库的前提下，落地「**1688 `offerId` / 链接异步采集 → 图片经 `waves-base` 素材中心 `/api/base/assets/upload` 落盘 RustFS/S3（`tags` 集合名：`{platform}-{offerId}-{title}`）→ 货源采集草稿箱（`sourcing_draft`）→ 人工清洗编辑与显式确认 → 单事务生成正式 `SPU + SKU`（使用素材中心相对路径）→ 无缝衔接既有 SPU 刊登工作台**」闭环。

## 架构对齐（`dev` 分支）

| 模块 / 能力 | 归属位置 | 说明 |
|---|---|---|
| **错误码 `1025–1030`** | `waves-common/.../BusinessException.kt` | 采集通道不可用、任务/草稿不存在、状态非法、超限、上游异常 |
| **Flyway 迁移 `V4`** | `db/migration/waves-goods/V4__sourcing_job_and_draft.sql` | 仅新增 `sourcing_job` 与 `sourcing_draft`（含 `media_collection_name` 与 `media_assets_json`），存量表零改动 |
| **1688 采集后端** | `waves-trade/goods/.../sourcing/` | Apify `offerUrls` 通道（自动开启 `includeDetails` + `includeSkuDetails`）+ Mock 通道、真实样本 `1016049101328` 解析器（兼容 `variantOptions` 展开、`supplier.*` 扁平键、`skuDetails[].options` 对象/数组双形态）、双 Profile 仓储、人工确认 8 项阻断校验入库 |
| **图片落 RustFS 与归档** | `waves-trade/goods/.../sourcing/media/` | SSRF 防护拉取器 + `BaseAssetMediaUploader`（带 `X-Waves-Internal-Token` 调 `POST {base.service.url}/api/base/assets/upload`，`bizScope=GOODS`、`visibility=PUBLIC`、`tags="{platform}-{offerId}-{title}"`）+ `LocalMockMediaUploader`；草稿内按 `sourceUrlHash` 去重，单图失败降级 `FAILED` 并支持一键重试 |
| **Helm / `dev` 密钥注入** | `deploy/helm/waves/templates/backend-services.yaml` | `waves-trade` 挂载可选 `secretKeyRef` `WAVES_SOURCING_APIFY_TOKEN`（`optional: true`），从独立非托管 Secret `waves-sourcing-secrets`（可通过 `secrets.sourcingExistingSecret` 覆盖）注入，不受 Flux `driftDetection` 影响 |
| **前端工作台** | `waves-frontend/src/routes/_authed/goods/sourcing/` | 采集箱列表、新建采集弹窗（含费用估算/翻译开关/详情图开关）、清洗确认工作台（一键公式算价/属性映射/直达 `/base/assets?bizScope=GOODS&keyword={mediaCollectionName}` 与重试失败图片） |

## `waves-dev` 环境配置 Apify Token

```bash
kubectl create secret generic waves-sourcing-secrets -n waves-dev \
  --from-literal=WAVES_SOURCING_APIFY_TOKEN="apify_api_你的Token" \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl rollout restart deploy/waves-trade -n waves-dev
```

- 默认 Actor ID：`yHe7GnwvfbSjFsGfW`（`scrapewise/alibaba-1688-scraper`）
- 默认单次上限：`WAVES_SOURCING_APIFY_MAX_URLS_PER_JOB=20`、`WAVES_SOURCING_APIFY_MAX_CHARGE_USD=0.20`
- 图片存储直接复用 `waves-dev` 现有 `waves-base` RustFS 配置（`waves-dev-public` / `/storage/waves-dev-public`），无需额外配置 S3 环境变量。

## 下游闭环延伸：供应商与采购单直连

确认入库生成 `SPU + SKU` 后，系统会通过 `EventPublisher` 发布 `SourcingDraftImported` 领域事件，由 `waves-supply-chain/purchase` 幂等消费并自动完成供应商建档与 `SkuSupplier` 货源绑定（含 1688 链接、采购价/阶梯价、MOQ 与默认供应商），从而支撑销售订单一键按默认供应商分单生成采购单草稿。详细架构、表结构、API 契约与前端交互见 [sourcing-supplier-purchase-design.md](./sourcing-supplier-purchase-design.md)。
