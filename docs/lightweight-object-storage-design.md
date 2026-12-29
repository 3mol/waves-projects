# 轻量级对象存储与素材中心技术设计方案

> 状态：规划定稿待确认（2026-12-29）
>
> 分支与基准：`lightweight_object_storage`（基于 `1ca129b` / `v1.0.1`）
>
> 覆盖范围：Waves 素材图片、视频、通用文件管理（归属 `waves-base`）+ `waves-task` 异步导入/导出文件存储升级 + 本机 / Docker Compose / `local-k8s`（复用已有 RustFS）三环境无缝适配 + 后续任意 S3 协议对象存储平滑切换。

---

## 1. 背景、现状与核心设计目标

### 1.1 现状盘点

1. **`waves-goods` 商品图片缺少上传与素材库**：
   - `Spu.images`、`SpuChannelListing.imagesJson` 与 [SpuPublishService.kt](../waves-goods/src/main/kotlin/cc/miaooo/waves/goods/publish/SpuPublishService.kt) 强校验刊登图片必须为 `http(s)://` 链接；
   - 前端 [spu-dialog.tsx](../waves-frontend/src/features/goods/spu-dialog.tsx) 与刊登工作台目前仅支持手工粘贴图片 URL，缺乏文件上传、预览、复用与统一管理能力。
2. **`waves-task` 导入/导出文件受限于本地磁盘**：
   - [TaskStorage.kt](../waves-task/src/main/kotlin/cc/miaooo/waves/task/storage/TaskStorage.kt) 已预留 `LocalTaskStorage` / `S3TaskStorage` 契约，但当前仅实现了本地文件版本 [LocalTaskStorage.kt](../waves-task/src/main/kotlin/cc/miaooo/waves/task/storage/LocalTaskStorage.kt)；
   - 因本地 PVC 绑定限制，[values.yaml](../deploy/helm/waves/values.yaml) 中 `waves-task` 目前被迫保持 `replicas: 1` 与 `strategyType: Recreate`。
3. **线上 `local-k8s` 已有 RustFS，且存在多入口访问场景**：
   - `local-k8s` 已在 `rustfs` 命名空间部署 Standalone 模式 RustFS（ClusterIP `rustfs-svc`，暴露 `9000/TCP` S3 API 与 `9001/TCP` Console；另有 `rustfs-nodeport:30900`，`ingress.enabled: false`）；
   - Waves 部署在 `waves` 命名空间，通过前端 `NodePort: 30080` 对外提供服务，并同时存在 **局域网 IP（如 `192.168.x.x:30080`）** 与 **Tailscale 域名（如 `work-pc:30080`）** 两种访问入口。
4. **GraalVM Native Image 架构红线**（见 [AGENTS.md](../AGENTS.md)）：
   - `waves-base` 等 11 个核心服务均采用 GraalVM CE 25 Native Image 构建；
   - **禁止使用 `@ConditionalOnProperty` 切换运行期存储 Bean**（AOT 构建期会固化条件分支，导致线上通过环境变量切 `s3` 失效）；
   - 应避免引入体积庞大且依赖大量反射/Netty 的重型 AWS SDK，保持镜像轻量与低内存占用。

### 1.2 核心设计目标

- **本机零依赖开箱即用**：默认 `local` 模式落盘本地目录，无需额外启动对象存储容器即可完成上传、预览、视频拖动播放与下载。
- **线上零改造直连已有 RustFS**：通过 Helm `values` / 环境变量直接复用 `local-k8s` 集群内现有 RustFS 服务。
- **任意 S3 协议存储配置即切换**：基于标准 AWS SigV4 协议实现，后续可零代码切换至 RustFS、Garage、SeaweedFS、MinIO、Cloudflare R2、AWS S3、阿里云 OSS、腾讯云 COS 等。
- **公有素材与私有文件严格隔离**：公有桶/前缀承载商品图片与详情视频并支持 `Range` 播放与外链；私有桶/前缀承载内部附件与 `waves-task` 导入/导出报表，禁止匿名读取。
- **多入口自适应免写死 IP**：通过「同源相对路径 + 入口 Nginx 反代」与「`X-Forwarded-Host: $http_host` 透传拼装」，自动适配局域网 IP、Tailscale 域名与未来公网域名。

---

## 2. 总体架构与多环境拓扑

### 2.1 架构总图

```mermaid
flowchart TB
    subgraph Clients["访问端与外部渠道"]
        WEB["Waves 前端浏览器\n(LAN IP / Tailscale work-pc / 公网域名)"]
        MED["Medusa v2 / 外部电商平台\n(按 http(s):// 外链拉取商品图)"]
    end

    subgraph Edge["入口层（waves-frontend Nginx）"]
        NGX_API["location /api/\n透传 X-Forwarded-Host $http_host"]
        NGX_ST["location /storage/ (K8s 可选开启)\n直连 RustFS 公有桶 · 支持 Range · 零跨域"]
    end

    subgraph Gateway["网关层"]
        GW["waves-gateway :8080\n鉴权 / 公开路径白名单 / 透传 Forwarded 头"]
    end

    subgraph Services["业务服务层"]
        BASE["waves-base (:8084 / 容器 :8080 · Native)\n素材中心元数据 · 上传/预览/下载 API"]
        TASK["waves-task (:8091 / 容器 :8080 · JVM)\n导入导出任务文件（私有桶）"]
        PG[("PostgreSQL 16\nwaves_base.media_asset")]
    end

    subgraph StorageLib["waves-common: cc.miaooo.waves.common.storage（零第三方 SDK）"]
        ROUTER["RoutingObjectStorage\n(运行期按 waves.storage.provider 路由)"]
        LOCAL["LocalObjectStorage\n(本地目录 · 原子写 · Range 读取)"]
        S3["S3ObjectStorage\n(JDK HttpClient + AwsSigV4Signer)"]
    end

    subgraph Backends["底层存储后端（配置切换）"]
        FS[("本地磁盘 / PVC\n./data/storage")]
        RFS[("local-k8s 已有 RustFS\n(waves-public / waves-private)")]
        CLOUD[("Cloudflare R2 / AWS S3 /\n阿里云 OSS / 腾讯云 COS")]
    end

    WEB --> NGX_API
    WEB --> NGX_ST
    MED -. "publicBaseUrl 或绝对 URL" .-> NGX_ST
    MED -. "直连公网 CDN/R2" .-> CLOUD

    NGX_API --> GW
    GW --> BASE
    GW --> TASK
    BASE --> PG
    BASE --> ROUTER
    TASK --> ROUTER
    ROUTER --> LOCAL
    ROUTER --> S3

    LOCAL --> FS
    S3 --> RFS
    S3 --> CLOUD
    NGX_ST --> RFS
```

### 2.2 三套运行环境对比

| 环境 | `WAVES_STORAGE_PROVIDER` | 底层存储 | 公有素材读取路径 | 适用说明 |
| :--- | :--- | :--- | :--- | :--- |
| **本机裸跑（默认）** | `local` | `./data/storage` | `/api/base/assets/public/{assetCode}`（流式 + `Range`） | 零外部依赖，适合日常开发与单测 |
| **本机 Compose 联调（可选）** | `s3` | `deploy/docker-compose.storage.yml` 单容器 RustFS | `/storage/{objectKey}` 或 `http://localhost:9000/waves-public/{objectKey}` | 本机 100% 复现线上 S3 与 Bucket 策略 |
| **线上 `local-k8s`** | `s3` | 集群 `rustfs` 命名空间已有 RustFS ClusterIP `rustfs-svc:9000` | `/storage/{objectKey}`（由 `waves-frontend` Nginx 同源反代） | 复用既有运维资产，零跨域、自动适配多入口 |

> **可选模式**：未来配置独立域名 / Cloudflare R2 / 云 OSS 后，只需设置 `WAVES_STORAGE_PUBLIC_BASE_URL`，即可让公有图片/视频直连对象存储或 CDN，彻底卸载前端 Nginx 带宽。

---

## 3. 任意 S3 协议存储兼容与切换能力

**结论：后续可以无缝切换到任何兼容标准 S3 协议（AWS Signature Version 4）的对象存储，仅修改环境变量或 Helm `values`，零代码改动。**

### 3.1 统一配置抽象（`waves.storage.*`）

| 配置项（环境变量） | 默认值 | 说明 |
| :--- | :--- | :--- |
| `provider` (`WAVES_STORAGE_PROVIDER`) | `local` | 运行期路由开关：`local` \| `s3` |
| `local.dir` (`WAVES_STORAGE_LOCAL_DIR`) | `./data/storage` | `local` 模式根目录 |
| `s3.endpoint` (`WAVES_STORAGE_S3_ENDPOINT`) | `""` | 后端 Pod 访问 S3 的内网/API Endpoint |
| `s3.public-endpoint` (`WAVES_STORAGE_S3_PUBLIC_ENDPOINT`) | 同 `endpoint` | 用于生成浏览器 `Presigned URL` 签名的对外 Endpoint（避免内网地址签完无法替换 Host） |
| `s3.public-base-url` (`WAVES_STORAGE_PUBLIC_BASE_URL`) | `""` | 公有素材固定外链前缀（如 `https://cdn.example.com`）；留空则走同源相对路径 |
| `s3.region` (`WAVES_STORAGE_S3_REGION`) | `us-east-1` | SigV4 签名 Region（R2 用 `auto`，公有云填对应区域） |
| `s3.access-key` (`WAVES_STORAGE_S3_ACCESS_KEY`) | `""` | S3 Access Key（通过 Secret 注入，禁止入库） |
| `s3.secret-key` (`WAVES_STORAGE_S3_SECRET_KEY`) | `""` | S3 Secret Key（通过 Secret 注入，禁止入库） |
| `s3.public-bucket` (`WAVES_STORAGE_S3_PUBLIC_BUCKET`) | `waves-public` | 公有素材桶名（商品图、详情视频、品牌素材） |
| `s3.private-bucket` (`WAVES_STORAGE_S3_PRIVATE_BUCKET`) | `waves-private` | 私有文件桶名（`waves-task` 导入导出、内部文档） |
| `s3.path-style-access` (`WAVES_STORAGE_S3_PATH_STYLE_ACCESS`) | `true` | **关键兼容开关**：`true` 为 `http://host/bucket/key`，`false` 为 `https://bucket.host/key` |
| `s3.upload-mode` (`WAVES_STORAGE_UPLOAD_MODE`) | `PROXY` | `PROXY`（经后端流式直写，免 CORS）\| `PRESIGNED`（浏览器直传 S3） |
| `s3.nginx-proxy-prefix` (`WAVES_STORAGE_NGINX_PROXY_PREFIX`) | `""` | 开启入口 Nginx 同源反代时设为 `/storage`，留空则由 `/api/base/assets/public/{assetCode}` 代理 |
| `s3.auto-create-buckets` (`WAVES_STORAGE_S3_AUTO_CREATE_BUCKETS`) | `true` | 启动/首次写入时自动检测并创建缺失桶（云存储账号权限受限时可设为 `false`） |

### 3.2 主流 S3 兼容存储切换矩阵

| 目标存储 | `pathStyleAccess` | `region` | `endpoint` 示例 | `autoCreateBuckets` | 典型场景 |
| :--- | :---: | :--- | :--- | :---: | :--- |
| **RustFS（当前线上）** | `true` | `us-east-1` | `http://rustfs-svc.rustfs.svc.cluster.local:9000` | `true` | `local-k8s` 自建主力、本机 Compose 联调 |
| **Garage** | `true` | `garage` | `http://garage:3900` | `false`（CLI 预建桶） | 极致低内存（~40MB）边缘/小集群 |
| **SeaweedFS** | `true` | `us-east-1` | `http://seaweedfs-s3:8333` | `true` | 海量小文件图片自建场景 |
| **MinIO（存量兼容）** | `true` | `us-east-1` | `http://minio:9000` | `true` | 存量环境兼容（新部署不推荐） |
| **Cloudflare R2** | `true` | `auto` | `https://<account_id>.r2.cloudflarestorage.com` | `false` | 跨境独立站/Medusa 图床（零出口流量费 + CDN） |
| **AWS S3** | `false` | 如 `ap-southeast-1` | `https://s3.ap-southeast-1.amazonaws.com` | `false` | 海外标准云生产环境 |
| **阿里云 OSS** | `false` | 如 `cn-hangzhou` | `https://oss-cn-hangzhou.aliyuncs.com` | `false` | 国内低延迟访问（S3 兼容 Endpoint） |
| **腾讯云 COS** | `false` | 如 `ap-shanghai` | `https://cos.ap-shanghai.myqcloud.com` | `false` | 国内低延迟访问（S3 兼容 Endpoint） |
| **七牛 Kodo** | `false` | 如 `cn-east-1` | `https://s3.cn-east-1.qiniucs.com` | `false` | 国内对象存储兼容切换 |

### 3.3 历史数据平滑迁移

数据库 `media_asset` 表与 `waves-task` 记录**只保存相对 `object_key`（不写死 IP、域名或 Endpoint）**。未来若从 RustFS 迁移到 Cloudflare R2 / AWS S3 / 阿里云 OSS，只需 3 步：

1. 用 `rclone sync` 或 `mc mirror` 将 `waves-public` 与 `waves-private` 桶全量同步至目标存储；
2. 更新 Helm `values` / 环境变量中的 `endpoint`、`region`、`pathStyleAccess`、`publicBaseUrl` 与 AK/SK；
3. 滚动重启 `waves-base` 与 `waves-task`，历史全部素材链接与文件下载即自动切换生效，无需刷库。

---

## 4. 局域网 IP / Tailscale 域名自动适配机制

> 本节明确说明入口 Nginx 与 `waves-gateway` 如何分工，自动适配 `192.168.x.x:30080`、Tailscale `work-pc:30080` 以及未来公网域名，而无需人工维护 IP/域名映射表。

### 4.1 第一层（默认核心）：站内预览与下载采用「同源相对路径」

未配置固定 `WAVES_STORAGE_PUBLIC_BASE_URL` 时，后端接口统一返回站内相对路径 `accessPath`：

- **K8s 开启 Nginx 反代时**：`/storage/{objectKey}`
  - 请求流向：浏览器 → `waves-frontend` Nginx `location /storage/` → 集群内网 `http://rustfs-svc.rustfs.svc.cluster.local:9000/waves-public/{objectKey}`。
  - **优势**：绕过 `waves-gateway` 与 `waves-base`（大视频不占网关与 JVM/Native 内存）、**零 CORS 跨域**、原生透传 HTTP `Range`（视频拖拽播放正常）。
- **本机 `local` 模式（或未开启 Nginx 反代）时**：`/api/base/assets/public/{assetCode}`
  - 请求流向：浏览器 → `waves-gateway`（公开路径白名单）→ `waves-base` 流式读取并返回（支持 `Range`）。

由于使用相对路径，浏览器用哪个入口打开 Waves，就自动请求同一个 Origin：
- 用 `http://192.168.1.50:30080` 打开 → 图片/视频自动走 `http://192.168.1.50:30080/storage/...`
- 用 `http://work-pc:30080` 打开 → 图片/视频自动走 `http://work-pc:30080/storage/...`
- 用 `https://waves.example.com` 打开 → 图片/视频自动走 `https://waves.example.com/storage/...`

**无需在后端或网关写死任何 IP/域名转换规则表。**

### 4.2 第二层（绝对 URL 场景）：Nginx + 网关透传 `X-Forwarded-Host` 自动拼装

商品刊登（[SpuPublishService.kt](../waves-goods/src/main/kotlin/cc/miaooo/waves/goods/publish/SpuPublishService.kt) 校验 `http(s)://`）、一键复制完整链接等场景需要完整的绝对地址 `accessUrl`。通过以下链路自动生成与当前请求入口完全匹配的 URL：

1. **入口 Nginx（[waves-frontend/nginx.conf](../waves-frontend/nginx.conf) 与 Helm [frontend.yaml](../deploy/helm/waves/templates/frontend.yaml)）**：
   在 `location /api/` 中补充：
   ```nginx
   proxy_set_header Host $http_host;
   proxy_set_header X-Forwarded-Host $http_host;
   proxy_set_header X-Forwarded-Proto $scheme;
   ```
   > **关键细节**：Nginx 默认的 `$host` 会**丢弃 `:30080` 端口**，必须使用 `$http_host` 才能保留完整的 `work-pc:30080` 或 `192.168.1.50:30080`。
2. **`waves-gateway` 透传**：
   网关原样向下游透传 `X-Forwarded-Proto` 与 `X-Forwarded-Host` 请求头（不在网关层做域名硬编码改写；若未来经 TLS Ingress 终止 HTTPS，由 Ingress 注入原始 `X-Forwarded-Proto: https`）。
3. **`waves-base` 按优先级解析 `accessUrl`**：
   - **优先级 1（最高）**：若配置了固定 `publicBaseUrl` → `${publicBaseUrl}/${objectKey}`（用于公网域名、Cloudflare R2 或 CDN）；
   - **优先级 2（自动适配）**：若未配置 `publicBaseUrl` 且请求存在 `X-Forwarded-Host`（或回退 `Host`）→ `${proto}://${forwardedHost}${accessPath}`（自动产出 `http://work-pc:30080/storage/...` 或 `http://192.168.1.50:30080/storage/...`）；
   - **优先级 3（兜底）**：回退相对路径 `accessPath`，前端在需要绝对 URL（如复制外链、填入 SPU 刊登图片）时按 `window.location.origin + accessPath` 补全。

### 4.3 Medusa / 外部渠道跨网络访问提醒

刊登到 Medusa 的商品图片 URL 会被持久化到外部商城数据库，由**买家的浏览器**直接加载：
- **内网/联调阶段**：若测试端都在 Tailscale 网络内，用 `http://work-pc:30080/storage/...` 即可；若测试端在纯局域网（无 Tailscale DNS），则无法解析 `work-pc`，建议通过局域网 IP 入口刊登或配置局域网可达的固定 `publicBaseUrl`。
- **正式面向公网买家时**：只需配置公网域名或 Cloudflare R2 作为 `publicBaseUrl`，无需改动业务代码即可一劳永逸。

---

## 5. 底层存储引擎详细设计（`waves-common`）

### 5.1 包结构与零重型依赖原则

直接放在 `waves-common` 下新增独立包 `cc.miaooo.waves.common.storage`：
- **不新增 Maven 模块**：无需修改 [affected-modules.py](../.github/scripts/affected-modules.py)、CI 共享模块循环与 `deploy/docker/Dockerfile.base`；
- **零第三方 S3 SDK / Netty 依赖**：完全基于 JDK 21+ 内置 `java.net.http.HttpClient`、`javax.crypto.Mac`（`HmacSHA256`）与 `java.security.MessageDigest`（`SHA-256`），GraalVM Native 镜像体积几乎零增长，无需额外大量反射 hints。

### 5.2 核心类清单

| 类 / 接口 | 职责 |
| :--- | :--- |
| `ObjectStorage` | 统一存储端口：`ensureBucket`、`putObject`（流式）、`getObject`（支持 `ByteRange`）、`headObject`、`deleteObject`、`presignPut`、`presignGet` |
| `StoredObjectMeta` / `ObjectStream` / `ByteRange` / `PresignedUrl` | 轻量不可变值对象，封装 ETag、Content-Type、Content-Length、Last-Modified 与流式响应 |
| `WavesStorageProperties` | `@ConfigurationProperties(prefix = "waves.storage")` 统一配置属性类 |
| `LocalObjectStorage` | 本机目录实现：路径规范化校验防 `..` 穿越、写临时文件再原子 `Files.move`、`FileChannel` / `RandomAccessFile` 支持 HTTP `Range` 分段读取 |
| `AwsSigV4Signer` | 纯 JDK AWS SigV4 签名器：支持 Header 签名（`UNSIGNED-PAYLOAD` 流式上传，大视频不入堆内存）与 Query String 预签名（`X-Amz-Algorithm` / `X-Amz-Signature`）；同时支持 path-style 与 virtual-hosted-style URI 规范化 |
| `S3ObjectStorage` | 基于 `java.net.http.HttpClient` 实现标准 S3 REST API：`HEAD/PUT /{bucket}`、`PUT`（流式）、`GET`（透传 `Range`）、`HEAD`、`DELETE` 及 `presignPut`/`presignGet`；预留 Multipart 分片上传扩展点 |
| `RoutingObjectStorage` | 运行期按 `properties.provider` 动态委派至 `LocalObjectStorage` 或 `S3ObjectStorage`，**彻底规避 Native AOT 固化 `@ConditionalOnProperty`** |

### 5.3 安全与健壮性细节

- **流式上传不 OOM**：`HttpRequest.BodyPublishers.ofInputStream` 或已知长度 `ofInputStream`/流包装 + `x-amz-content-sha256: UNSIGNED-PAYLOAD`，大视频不会整文件读入 JVM/Native 堆内存。
- **URI 规范编码**：`AwsSigV4Signer` 严格遵循 AWS SigV4 RFC3986 编码规则（保留 `/` 分隔符、空格编为 `%20` 而非 `+`），确保中文文件名或特殊字符对象键在各厂商 S3 上签名一致。
- **`waves-task` 改造要点**：
  - 新增 `S3TaskStorage`，复用 `S3ObjectStorage`，统一将导入源文件、导出结果、失败报告写入私有桶 `private/task/{yyyy}/{MM}/{taskCode}-{suffix}.xlsx`；
  - 将 [LocalTaskStorage.kt](../waves-task/src/main/kotlin/cc/miaooo/waves/task/storage/LocalTaskStorage.kt) 的 `@ConditionalOnProperty` 替换为运行期路由 `RoutingTaskStorage`；
  - URL 契约向后兼容：`file://` 走本地读取，`s3://{bucket}/{key}` 走 S3 读取（历史本地任务记录不失效）。

---

## 6. 素材中心领域与 API 设计（`waves-base` + `waves-gateway`）

### 6.1 归属选择

将素材中心放在 **`waves-base`**，理由：
- 复用已有 `waves_base` PostgreSQL 数据库、GraalVM Native 镜像与网关 `/api/base/**` 路由；
- 无需新增第 14 个微服务、第 13 个独立数据库与额外的部署运维成本；
- 素材属于跨商品、跨渠道的通用基础数据，与数据字典、店铺、汇率定位完全一致。

### 6.2 数据库迁移（`db/migration/waves-base/V5__media_asset.sql`）

```sql
CREATE TABLE media_asset (
    id                BIGSERIAL    PRIMARY KEY,
    asset_code        VARCHAR(64)  NOT NULL,
    original_name     VARCHAR(255) NOT NULL,
    asset_type        VARCHAR(16)  NOT NULL, -- IMAGE | VIDEO | FILE
    biz_scope         VARCHAR(32)  NOT NULL DEFAULT 'GENERAL', -- GOODS | GENERAL | TASK
    visibility        VARCHAR(16)  NOT NULL DEFAULT 'PUBLIC',  -- PUBLIC | PRIVATE
    storage_provider  VARCHAR(16)  NOT NULL, -- local | s3
    bucket            VARCHAR(128) NOT NULL,
    object_key        VARCHAR(512) NOT NULL,
    content_type      VARCHAR(128) NOT NULL,
    size_bytes        BIGINT       NOT NULL,
    sha256            VARCHAR(64),
    tags              VARCHAR(512) NOT NULL DEFAULT '',
    created_by        VARCHAR(64)  NOT NULL DEFAULT 'system',
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    deleted_at        TIMESTAMPTZ,
    CONSTRAINT uk_media_asset_code UNIQUE (asset_code),
    CONSTRAINT uk_media_asset_object UNIQUE (bucket, object_key)
);

CREATE INDEX idx_media_asset_biz_type ON media_asset (biz_scope, asset_type, visibility)
    WHERE deleted_at IS NULL;
CREATE INDEX idx_media_asset_sha256 ON media_asset (sha256)
    WHERE deleted_at IS NULL AND sha256 IS NOT NULL;
CREATE INDEX idx_media_asset_created_at ON media_asset (created_at DESC)
    WHERE deleted_at IS NULL;
```

同时提供双 Profile 仓储实现：`MediaAssetRepository`、`InMemoryMediaAssetRepository`、`JpaMediaAssetRepository`。

### 6.3 权限、公开路径与上传安全

1. **权限枚举**（扩展 [BaseDomainPermission.kt](../waves-base/src/main/kotlin/cc/miaooo/waves/base/security/BaseDomainPermission.kt)）：
   - `ASSET_READ("base:asset:read", "查看素材资产", group = "素材管理")`
   - `ASSET_WRITE("base:asset:write", "上传与管理素材资产", group = "素材管理")`
2. **公开读取白名单**：
   - `GET/HEAD /api/base/assets/public/{assetCode}` 标注 `@PublicEndpoint`；
   - 同步加入 `waves-gateway` 的 [GatewayAuthProperties.kt](../waves-gateway/src/main/kotlin/cc/miaooo/waves/gateway/security/GatewayAuthProperties.kt) `whiteListPaths`（限定 `/api/base/assets/public/**` 且仅放行 `GET`/`HEAD`）与 `waves-base` `waves.auth.public-paths`；
   - 后端强校验 `visibility == PUBLIC && deletedAt == null`，对 `PRIVATE` 或已删除记录一律返回 `404`。
3. **响应安全头**：
   - 下发 `Cache-Control: public, max-age=31536000, immutable`（因 `objectKey` 含 UUID 不可变）、`ETag`、`Accept-Ranges: bytes`、`X-Content-Type-Options: nosniff`；
   - 禁止内联渲染 `text/html` / `image/svg+xml`（防存储型 XSS），SVG 首期不列入白名单（或强制 `Content-Disposition: attachment`）。
4. **上传校验与防穿越**：
   - 扩展名 + MIME 双重白名单：
     - 图片：`jpg` / `jpeg` / `png` / `webp` / `gif`
     - 视频：`mp4` / `webm` / `mov`
     - 文件：`pdf` / `xlsx` / `xls` / `csv` / `docx` / `txt` / `zip`
   - 按分类配置单文件大小上限（默认建议：图片 `20MB`、文件 `100MB`、视频 `256MB`，可经环境变量覆盖）；
   - `objectKey` 由服务端生成：`{visibilityLower}/{bizScopeLower}/{yyyy}/{MM}/{uuid}.{ext}`，绝不使用用户输入文件名拼装存储路径。

### 6.4 REST API 契约

| 方法与路径 | 鉴权 | 说明 |
| :--- | :--- | :--- |
| `POST /api/base/assets/upload` | `ASSET_WRITE` | `multipart/form-data` 流式上传（`PROXY` 模式，默认），支持传 `bizScope`、`visibility`、`tags` |
| `POST /api/base/assets/presign-upload` | `ASSET_WRITE` | `PRESIGNED` 模式下签发直传票据（返回 `assetCode`、`uploadUrl`、`method`、`headers`、`expiresAt`） |
| `POST /api/base/assets/confirm` | `ASSET_WRITE` | 浏览器直传完成后确认，`HEAD` 校验对象存在及大小一致后正式激活元数据 |
| `GET /api/base/assets` | `ASSET_READ` | 分页列表（支持 `assetType`、`bizScope`、`visibility`、`keyword` 筛选） |
| `GET /api/base/assets/{assetCode}` | `ASSET_READ` | 详情（同时返回 `accessPath` 相对路径与自动解析的 `accessUrl` 绝对地址） |
| `DELETE /api/base/assets/{assetCode}` | `ASSET_WRITE` | 软删元数据并尽力删除底层对象（失败记告警日志不阻塞业务响应） |
| `GET / HEAD /api/base/assets/public/{assetCode}` | `@PublicEndpoint` | 公有素材流式读取 + HTTP `Range`（206 Partial Content），仅限 `PUBLIC` |
| `GET /api/base/assets/{assetCode}/download` | `ASSET_READ` | 私有文件鉴权下载（`PROXY` 下流式代理；`PRESIGNED` 下可返回短时签名链接或 302 跳转） |

### 6.5 GraalVM Native 适配

- 更新 [BaseNativeConfiguration.kt](../waves-base/src/main/kotlin/cc/miaooo/waves/base/config/BaseNativeConfiguration.kt) 的 `BaseRuntimeHints`，注册新增 DTO / 枚举反射绑定；
- 校验 `waves-base` 的 `-Pnative` AOT 处理无反射缺失与 `@ConditionalOnProperty` 固化问题。

---

## 7. 前端素材中心与商品管理接入设计（`waves-frontend`）

1. **新增 `/base/assets`「素材中心」（B2 风格）**：
   - 顶部筛选与工具栏：类型 Tab（全部 / 图片 / 视频 / 文件）、业务域 / 可见性筛选、文件名/标签搜索、上传按钮（`<PermissionGate>` 守卫 `base:asset:write`）；
   - 上传交互：支持拖拽与多文件选择，显示上传进度与格式/大小前置校验提示；
   - 资产视图：图片网格缩略图 + 灯箱预览；视频弹窗 `<video controls>` 支持进度条拖动（依赖 HTTP `Range`）；文件展示图标与大小；支持一键复制相对路径 / 绝对 URL、删除确认。
2. **通用组件 `<AssetUploadPicker />`**：
   - 两个 Tab：「本地上传」（直接上传并自动选中）与「素材库选择」（分页筛选已有 `PUBLIC` 图片/视频，支持多选）；
   - 接入 [spu-dialog.tsx](../waves-frontend/src/features/goods/spu-dialog.tsx) 与 SPU 刊登工作台 `spu-publish-workbench.tsx`，**同时保留手动输入外部 `http(s)://` URL 的能力**。
3. **契约与单测**：
   - 新增 `src/lib/schemas/asset.ts`（Zod `.strict()`）、`src/lib/api/assets.ts`；
   - 在 Node-only Vitest 环境下补齐 Schema 与纯辅助函数单测。

---

## 8. 部署编排（本机 Compose + Helm Chart + `local-k8s`）

### 8.1 本机可选 RustFS Compose（`deploy/docker-compose.storage.yml`）

提供一个独立可叠加的轻量 Compose 文件，仅含单容器 `rustfs`（暴露 `:9000` S3 API 与 `:9001` 控制台、挂载命名卷），本机想联调 S3 行为时通过 `docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.storage.yml up -d` 启动。

### 8.2 Waves Helm Chart（`deploy/helm/waves/`）

1. **`values.yaml` 新增 `storage` 配置块**（默认 `provider: "local"` 保持完全向后兼容）：
   ```yaml
   storage:
     provider: "local" # local | s3
     localDir: "/app/data/storage"
     s3:
       endpoint: "" # 如 http://rustfs-svc.rustfs.svc.cluster.local:9000
       publicEndpoint: "" # PRESIGNED 模式签名用，可留空
       publicBaseUrl: "" # 固定外链/CDN 前缀，留空则同源自适应
       region: "us-east-1"
       pathStyleAccess: true
       publicBucket: "waves-public"
       privateBucket: "waves-private"
       uploadMode: "PROXY" # PROXY | PRESIGNED
       autoCreateBuckets: true
       nginxProxy:
         enabled: false
         pathPrefix: "/storage"
         # 留空时默认取 s3.endpoint
         upstreamUrl: ""
   secrets:
     s3AccessKey: ""
     s3SecretKey: ""
   ```
2. **`templates/secret.yaml`**：新增 `WAVES_STORAGE_S3_ACCESS_KEY` 与 `WAVES_STORAGE_S3_SECRET_KEY`（使用 `existingSecret` 时由外部 Secret 提供）。
3. **`templates/backend-services.yaml`**：向 `waves-base` 与 `waves-task` 注入 `WAVES_STORAGE_*` 环境变量；当 `storage.provider == "s3"` 时，`waves-task` 可关闭本地 PVC 挂载，解除单副本限制。
4. **`templates/frontend.yaml` Nginx ConfigMap**：
   - 在 `location /api/` 增加 `proxy_set_header Host $http_host;` 与 `proxy_set_header X-Forwarded-Host $http_host;`；
   - 按需放宽 `frontend.clientMaxBodySize`（如 `"256m"`，配合 `proxy_request_buffering off;` 实现大视频零缓冲流式直传）；
   - 当 `storage.s3.nginxProxy.enabled == true` 时渲染：
     ```nginx
     location /storage/ {
         proxy_pass {{ $upstream }}/{{ $publicBucket }}/;
         proxy_http_version 1.1;
         proxy_set_header Host $proxy_host;
         proxy_buffering off;
         proxy_read_timeout 300s;
         add_header Cache-Control "public, max-age=31536000, immutable";
     }
     ```
     > Nginx 在 `proxy_pass` 后跟 `/{publicBucket}/` 并透传 `Range` 头，浏览器请求 `/storage/public/goods/...` 会被精确反代到 RustFS 的 `/waves-public/public/goods/...`。

### 8.3 `local-k8s` 接入示例（`deployment/waves/helmrelease.yaml`）

```yaml
# 1. 提前在 waves 命名空间创建 Secret（或并入 existingSecret），避免 AK/SK 入库：
#    kubectl -n waves create secret generic waves-storage-secrets \
#      --from-literal=WAVES_STORAGE_S3_ACCESS_KEY=root \
#      --from-literal=WAVES_STORAGE_S3_SECRET_KEY=<your-secret-key>

values:
  storage:
    provider: "s3"
    s3:
      # 集群 rustfs 命名空间 ClusterIP Service：rustfs-svc（9000/TCP S3 API, 9001/TCP Console）
      endpoint: "http://rustfs-svc.rustfs.svc.cluster.local:9000"
      publicBaseUrl: "" # 留空：自动适配局域网 IP 与 Tailscale work-pc
      region: "us-east-1"
      pathStyleAccess: true
      publicBucket: "waves-public"
      privateBucket: "waves-private"
      uploadMode: "PROXY"
      nginxProxy:
        enabled: true
        pathPrefix: "/storage"
  frontend:
    clientMaxBodySize: "256m"
```

一次性初始化公有桶只读策略（如使用 `mc`）：

```bash
kubectl run mc-init --rm -it --restart=Never --image=minio/mc --command -- sh -lc \
  "mc alias set local http://rustfs-svc.rustfs.svc.cluster.local:9000 <AK> <SK> && \
   mc mb --ignore-existing local/waves-public && \
   mc mb --ignore-existing local/waves-private && \
   mc anonymous set download local/waves-public"
```

---

## 9. 分阶段实施计划与待确认项

### 9.1 分阶段实施路线（4 步，每步独立可测）

| 阶段 | 主要交付物 | 关键验证 |
| :--- | :--- | :--- |
| **Step 1：轻量双驱动存储底座 + `waves-task` 切 S3** | `waves-common` `cc.miaooo.waves.common.storage`（`ObjectStorage` / `LocalObjectStorage` / `AwsSigV4Signer` / `S3ObjectStorage` / `RoutingObjectStorage`）；`waves-task` 新增 `S3TaskStorage` 与运行期路由 | 单测覆盖 SigV4 签名向量、中文 key 编码、流式上传、`Range` 分段读取、本地 Mock HTTP S3 交互、`file://` 与 `s3://` 兼容解析；JaCoCo 门禁通过 |
| **Step 2：`waves-base` 素材中心 + 网关/Native 适配** | `V5__media_asset.sql`、双仓储、`MediaAssetService`、`MediaAssetController`、`BaseDomainPermission` 扩展、`BaseRuntimeHints`、`waves-gateway` 白名单与 `X-Forwarded-Host` 透传 | 单测 + `@DataJpaTest` 覆盖上传白名单/防穿越/公开与私有隔离/`Range` 响应/`X-Forwarded-Host` 拼装；`waves-base` `-Pnative` AOT 构建通过 |
| **Step 3：前端素材中心 + SPU 选图接入** | `/base/assets` 页面、`<AssetUploadPicker />`、接入 `spu-dialog.tsx` 与 `spu-publish-workbench.tsx`、Zod `.strict()` Schema | `pnpm typecheck && pnpm lint && pnpm test` 全绿 |
| **Step 4：部署编排打通** | `deploy/docker-compose.storage.yml`、Helm Chart（`values.yaml` / `secret.yaml` / `backend-services.yaml` / `frontend.yaml`）与 `deploy/helm/waves/README.md` 补充说明 | `helm template` 校验渲染结果；本机 Compose RustFS 联调与 `local-k8s` 实机验收 |

### 9.2 开工前待确认事项

1. **视频单文件大小预期**：日常视频素材是否在 **100MB～256MB 以内**（首期用流式 `PROXY` + `proxy_request_buffering off` 足够轻量）？若需支持 **500MB～GB 级视频**，首期同步纳入 S3 Multipart 分片上传。
2. **~~`local-k8s` 中 `rustfs` 命名空间的 ClusterIP Service 名称~~（已确认）**：已确认 `rustfs` 命名空间 ClusterIP Service 为 **`rustfs-svc`**（S3 API `9000/TCP`，Console `9001/TCP`），本文档中所有内网地址已对齐为 `http://rustfs-svc.rustfs.svc.cluster.local:9000`。
3. **推进节奏**：按 **Step 1 → Step 4 一次连续完成**，还是先完成 **Step 1 + Step 2 + Step 4**（后端 + `waves-task` + 部署编排先跑通 RustFS 联调），再推进 **Step 3**（前端素材库与 SPU 选图）？
