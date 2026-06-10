# 物流模块（waves-logistics）设计文档

## Context

新建独立微服务 waves-logistics（port 8088），支持物流渠道管理、运单/轨迹追踪、运费计算。与订单服务协作：订单服务负责履约和包裹，物流服务负责"运"——选择渠道、创建运单、追踪轨迹、计算运费。

**模块边界**：
```
waves-order（订单服务）          waves-logistics（物流服务）
  ├── 销售订单                     ├── 物流渠道
  ├── 履约单                       ├── 运单 + 轨迹
  └── 包裹 ── packageCode ──►      └── 运费模板
```

---

## 实体设计

### LogisticsChannel（物流渠道）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 渠道编码，全局唯一 |
| name | String | 渠道名称 |
| carrier | String | 承运商（DHL/FedEx/云途/递四方等） |
| type | ChannelType | 渠道类型 |
| supportedLogisticsAttributes | MutableList\<String\> | 支持的物流属性（如 普货/带电/带磁/危险品/液体），空列表=无限制 |
| enabled | Boolean | 是否启用 |

### ChannelType 枚举

| 值 | 说明 |
|----|------|
| INTERNATIONAL_EXPRESS | 国际快递 |
| INTERNATIONAL_PARCEL | 国际小包 |
| FBA_FIRST_LEG | FBA头程 |
| OVERSEAS_WAREHOUSE | 海外仓发货 |
| DOMESTIC_EXPRESS | 国内快递 |

### FreightTemplate（运费模板）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 模板编码，全局唯一 |
| channelCode | String | 关联物流渠道 |
| destinationZone | String | 目的地区域（北美/欧洲/东南亚等） |
| firstWeight | BigDecimal | 首重（kg） |
| firstWeightPrice | BigDecimal | 首重运费 |
| additionalWeight | BigDecimal | 续重单位（kg） |
| additionalWeightPrice | BigDecimal | 续重运费 |

> 联合唯一键：(channelCode, destinationZone)

### Shipment（运单）

| 字段 | 类型 | 说明 |
|------|------|------|
| shipmentCode | String | 运单编码，全局唯一 |
| packageCode | String | 关联包裹编码（来自订单服务） |
| channelCode | String | 物流渠道编码 |
| trackingNo | String | 追踪号（创建时自动生成或指定） |
| status | ShipmentStatus | 运单状态 |
| freight | BigDecimal? | 运费（计算后填入） |
| destinationCountry | String | 目的国家 |
| destinationZone | String | 目的地区域（用于运费计算） |
| weight | BigDecimal? | 包裹重量（kg，用于运费计算） |
| logisticsAttributes | MutableList\<String\> | 包裹物流属性（用于渠道校验） |
| events | MutableList\<ShipmentEvent\> | 物流事件列表 |

### ShipmentEvent（物流事件，不可变）

| 字段 | 类型 | 说明 |
|------|------|------|
| id | Long | 自增ID |
| shipmentCode | String | 运单编码 |
| eventTime | LocalDateTime | 事件时间 |
| location | String | 事件地点 |
| description | String | 事件描述 |
| statusCode | String? | 物流商状态码 |

### ShipmentStatus 枚举

```
CREATED → LABEL_PRINTED → PICKED_UP → IN_TRANSIT → CUSTOMS_CLEARED → OUT_FOR_DELIVERY
    → DELIVERED → COMPLETED
        ↓ (任意阶段)
    EXCEPTION
```

| 值 | 说明 |
|----|------|
| CREATED | 已创建 |
| LABEL_PRINTED | 已打印面单 |
| PICKED_UP | 已揽收 |
| IN_TRANSIT | 运输中 |
| CUSTOMS_CLEARED | 已清关 |
| OUT_FOR_DELIVERY | 派送中 |
| DELIVERED | 已签收 |
| COMPLETED | 已完成 |
| EXCEPTION | 异常（清关失败/丢件/退回等） |

---

## API 设计

### 物流渠道 `/api/logistics-channel`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/logistics-channel` | 创建渠道 |
| PUT | `/api/logistics-channel/code/{channelCode}` | 更新渠道 |
| GET | `/api/logistics-channel/code/{channelCode}` | 查询渠道 |
| GET | `/api/logistics-channel` | 列出所有渠道 |
| GET | `/api/logistics-channel/code/{code}` | 按code查询 |

### 运费模板 `/api/freight-template`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/freight-template` | 创建运费模板 |
| PUT | `/api/freight-template/code/{freightTemplateCode}` | 更新运费模板 |
| GET | `/api/freight-template/code/{freightTemplateCode}` | 查询运费模板 |
| GET | `/api/freight-template` | 列出所有运费模板 |
| GET | `/api/freight-template/by-channel/{channelCode}` | 按渠道查询模板 |

### 运单 `/api/shipment`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/shipment` | 创建运单（指定渠道+包裹，生成追踪号） |
| GET | `/api/shipment/code/{shipmentCode}` | 查询运单详情（含事件列表） |
| GET | `/api/shipment` | 列出所有运单 |
| GET | `/api/shipment/code/{shipmentCode}` | 按编码查询 |
| GET | `/api/shipment/by-package/{packageCode}` | 按包裹查询运单 |
| PUT | `/api/shipment/code/{shipmentCode}/print-label` | 打印面单（CREATED→LABEL_PRINTED） |
| PUT | `/api/shipment/code/{shipmentCode}/pick-up` | 提交揽收（LABEL_PRINTED→PICKED_UP） |
| PUT | `/api/shipment/code/{shipmentCode}/complete` | 完成运单（DELIVERED→COMPLETED） |
| PUT | `/api/shipment/code/{shipmentCode}/exception` | 标记异常（任意状态→EXCEPTION） |

### 物流事件 `/api/shipment/code/{shipmentCode}/event`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/shipment/code/{shipmentCode}/event` | 添加物流事件（手动录入） |
| GET | `/api/shipment/code/{shipmentCode}/events` | 查询运单事件列表 |

### 运费计算 `/api/freight`

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/freight/calculate` | 计算运费（传入渠道、目的区域、重量） |

---

## 核心业务逻辑

### 创建运单
1. shipmentCode 全局唯一
2. channelCode 必须存在且 enabled=true
3. 校验物流属性：如果渠道的 supportedLogisticsAttributes 非空，则包裹的 logisticsAttributes 必须全部在渠道支持范围内
4. packageCode 不能重复关联（一个包裹只能有一个运单）
5. 自动生成追踪号（格式：`{carrier前缀}-{timestamp}-{4位随机数}`）
6. 状态初始化为 CREATED
7. 如果提供了 destinationZone + weight，自动计算运费

### 打印面单
1. 仅 CREATED 状态可操作
2. 状态变更为 LABEL_PRINTED

### 提交揽收
1. 仅 LABEL_PRINTED 状态可操作
2. 状态变更为 PICKED_UP
3. 自动添加一条事件："已揽收"

### 完成运单
1. 仅 DELIVERED 状态可操作
2. 状态变更为 COMPLETED

### 标记异常
1. 除 COMPLETED 和 EXCEPTION 外，任意状态可操作
2. 状态变更为 EXCEPTION

### 添加物流事件
1. 运单必须存在
2. 不可变记录，添加后不可修改/删除
3. 根据 statusCode 自动更新运单状态：
   - "PICKED_UP" → PICKED_UP
   - "IN_TRANSIT" → IN_TRANSIT
   - "CUSTOMS_CLEARED" → CUSTOMS_CLEARED
   - "OUT_FOR_DELIVERY" → OUT_FOR_DELIVERY
   - "DELIVERED" → DELIVERED
   - "EXCEPTION" → EXCEPTION

### 运费计算
```
如果 weight <= firstWeight:
    freight = firstWeightPrice
否则:
    additionalCount = ceil((weight - firstWeight) / additionalWeight)
    freight = firstWeightPrice + additionalCount × additionalWeightPrice
```
根据 channelCode + destinationZone 查找匹配的 FreightTemplate 进行计算。

---

## 错误码

| 错误码 | 常量 | 说明 |
|--------|------|------|
| 6001 | CHANNEL_NOT_FOUND | 物流渠道不存在 |
| 6002 | CHANNEL_CODE_DUPLICATE | 渠道code已存在 |
| 6003 | CHANNEL_DISABLED | 渠道已停用 |
| 6004 | SHIPMENT_NOT_FOUND | 运单不存在 |
| 6005 | SHIPMENT_CODE_DUPLICATE | 运单code已存在 |
| 6006 | SHIPMENT_STATUS_INVALID | 运单状态不允许此操作 |
| 6007 | PACKAGE_ALREADY_SHIPPED | 包裹已关联运单 |
| 6008 | LOGISTICS_ATTR_NOT_SUPPORTED | 物流属性不在渠道支持范围内 |
| 6009 | FREIGHT_TEMPLATE_NOT_FOUND | 运费模板不存在 |
| 6010 | FREIGHT_TEMPLATE_CODE_DUPLICATE | 运费模板code已存在 |
| 6011 | FREIGHT_ZONE_DUPLICATE | 同一渠道+区域模板重复 |

---

## 文件结构

```
waves-logistics/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/logistics/
    │   ├── WavesLogisticsApplication.kt
    │   ├── entity/
    │   │   ├── LogisticsChannel.kt
    │   │   ├── FreightTemplate.kt
    │   │   ├── Shipment.kt                # + ShipmentEvent
    │   │   └── Enums.kt                   # ChannelType, ShipmentStatus
    │   ├── dto/
    │   │   ├── LogisticsChannelDto.kt
    │   │   ├── FreightTemplateDto.kt
    │   │   ├── ShipmentDto.kt
    │   │   └── FreightCalculationDto.kt
    │   ├── service/
    │   │   ├── LogisticsChannelService.kt
    │   │   ├── FreightTemplateService.kt
    │   │   ├── ShipmentService.kt         # 运单 + 事件管理
    │   │   └── FreightCalculationService.kt
    │   ├── controller/
    │   │   ├── LogisticsChannelController.kt
    │   │   ├── FreightTemplateController.kt
    │   │   ├── ShipmentController.kt      # 运单 + 事件
    │   │   └── FreightController.kt
    │   └── exception/
    │       └── GlobalExceptionHandler.kt
    └── resources/
        └── application.properties
```

---

## 配置

### application.properties
```properties
server.port=8088
spring.application.name=waves-logistics
order.service.url=http://localhost:8082
```

### pom.xml 依赖
- waves-common
- spring-boot-starter-web
- spring-boot-starter-validation
- kotlin + jackson-module-kotlin

### BOM 新增
waves-logistics 模块声明

### Gateway 新增路由
```
/api/logistics-channel/**  → 8088
/api/freight-template/**   → 8088
/api/shipment/**           → 8088
/api/freight/**            → 8088
```

---

## 示例流程

```bash
# 1. 创建物流渠道
curl -X POST http://localhost:8088/api/logistics-channel \
  -H "Content-Type: application/json" \
  -d '{"code":"YTO-INTL","name":"云途国际快递","carrier":"YTO","type":"INTERNATIONAL_EXPRESS","supportedLogisticsAttributes":["普货","带电"],"enabled":true}'

# 2. 创建运费模板
curl -X POST http://localhost:8088/api/freight-template \
  -H "Content-Type: application/json" \
  -d '{
    "code":"YTO-NA","channelCode":"YTO-INTL","destinationZone":"北美",
    "firstWeight":0.5,"firstWeightPrice":80,
    "additionalWeight":0.5,"additionalWeightPrice":25
  }'

curl -X POST http://localhost:8088/api/freight-template \
  -H "Content-Type: application/json" \
  -d '{
    "code":"YTO-EU","channelCode":"YTO-INTL","destinationZone":"欧洲",
    "firstWeight":0.5,"firstWeightPrice":95,
    "additionalWeight":0.5,"additionalWeightPrice":30
  }'

# 3. 计算运费
curl -X POST http://localhost:8088/api/freight/calculate \
  -H "Content-Type: application/json" \
  -d '{"channelCode":"YTO-INTL","destinationZone":"北美","weight":1.2}'

# 4. 创建运单（包裹已由订单服务创建）
curl -X POST http://localhost:8088/api/shipment \
  -H "Content-Type: application/json" \
  -d '{
    "shipmentCode":"SHP-20260609-001",
    "packageCode":"PKG-001",
    "channelCode":"YTO-INTL",
    "destinationCountry":"US",
    "destinationZone":"北美",
    "weight":1.2,
    "logisticsAttributes":["带电"]
  }'

# 5. 打印面单
curl -X PUT http://localhost:8088/api/shipment/1/print-label

# 6. 提交揽收
curl -X PUT http://localhost:8088/api/shipment/1/pick-up

# 7. 添加物流事件（手动录入轨迹）
curl -X POST http://localhost:8088/api/shipment/1/event \
  -H "Content-Type: application/json" \
  -d '{"eventTime":"2026-06-09T10:00:00","location":"深圳","description":"已揽收","statusCode":"PICKED_UP"}'

curl -X POST http://localhost:8088/api/shipment/1/event \
  -H "Content-Type: application/json" \
  -d '{"eventTime":"2026-06-10T08:00:00","location":"香港转运中心","description":"运输中","statusCode":"IN_TRANSIT"}'

curl -X POST http://localhost:8088/api/shipment/1/event \
  -H "Content-Type: application/json" \
  -d '{"eventTime":"2026-06-12T14:00:00","location":"洛杉矶海关","description":"清关完成","statusCode":"CUSTOMS_CLEARED"}'

curl -X POST http://localhost:8088/api/shipment/1/event \
  -H "Content-Type: application/json" \
  -d '{"eventTime":"2026-06-13T09:00:00","location":"洛杉矶","description":"派送中","statusCode":"OUT_FOR_DELIVERY"}'

curl -X POST http://localhost:8088/api/shipment/1/event \
  -H "Content-Type: application/json" \
  -d '{"eventTime":"2026-06-13T15:00:00","location":"洛杉矶","description":"已签收","statusCode":"DELIVERED"}'

# 8. 完成运单
curl -X PUT http://localhost:8088/api/shipment/1/complete

# 9. 查看运单详情（含事件列表）
curl http://localhost:8088/api/shipment/1

# 10. 查看运单事件
curl http://localhost:8088/api/shipment/1/events

# 11. 按包裹查询运单
curl http://localhost:8088/api/shipment/by-package/PKG-001

# 12. 异常场景：标记异常
curl -X POST http://localhost:8088/api/shipment \
  -H "Content-Type: application/json" \
  -d '{"shipmentCode":"SHP-20260609-002","packageCode":"PKG-002","channelCode":"YTO-INTL","destinationCountry":"UK","destinationZone":"欧洲","weight":0.8}'

curl -X PUT http://localhost:8088/api/shipment/2/exception \
  -H "Content-Type: application/json" \
  -d '{"description":"清关失败，退回发件地"}'
```

---

## 实施步骤

1. waves-common 新增枚举（ChannelType, ShipmentStatus）+ 错误码 6001-6011
2. waves-bom 新增 waves-logistics 模块声明
3. 创建 waves-logistics 模块骨架（pom.xml、Application、application.properties）
4. 创建实体：LogisticsChannel、FreightTemplate、Shipment + ShipmentEvent
5. 创建所有 DTO
6. 创建 Service：LogisticsChannelService、FreightTemplateService、ShipmentService、FreightCalculationService
7. 创建所有 Controller + GlobalExceptionHandler
8. 更新 Gateway 路由
9. 编写测试脚本验证
