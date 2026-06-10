# Waves 产品路线图

## 已完成

### 产品中心（waves-goods, port 8081）
- SPU / 单品SKU / 组合品SKU
- 分类、属性定义、属性组（required 在属性组中定义）
- 平台上架商品（Goods）：关联产品SKU、商品属性 + 平台属性
- 双属性体系：商品属性（三元组）、平台属性（ASIN/FNSKU等）
- API Gateway 路由

---

## 设计已完成

### 库存中心（waves-inventory, port 8086）
- 仓库管理（自有仓/第三方仓/海外仓/退货仓）
- SKU 库存：可用库存 / 待发库存 / 不可用库存（三量模型）
- 入库单 / 出库单（PROCESSING → CONFIRMED / CANCELLED）
- 库存流水（不可变，含变更前后余额）
- 出库单驱动库存变动：SALES_ORDER 类型创建即锁定，确认扣减，取消释放
- 错误码 5001-5010

### 采购模块（waves-purchase, port 8085）
- 供应商管理
- 采购单（DRAFT → SUBMITTED → CONFIRMED → SHIPPED → PARTIAL_RECEIVED → FULLY_RECEIVED → CLOSED）
- 采购发运（SHIPPED 状态，在途由采购单追踪）
- 收货单（支持多采购单，指定仓库，确认时自动创建并确认入库单）
- 采购退货
- 成本分析（按供应商 / 按 SKU / 总览）
- 错误码 4001-4010

### 订单模块（waves-order, port 8082）
- 销售订单（PENDING → CONFIRMED → FULFILLING → SHIPPED → COMPLETED / CANCELLED）
- 履约单（按仓库拆分，创建时在库存模块创建出库单锁定库存）
- 包裹（履约单 1:N 包裹，打包→交接物流）
- 跨模块联动：创建履约单→库存出库单锁定，取消履约单→库存出库单释放，包裹交接→库存出库单确认+物流创建运单
- 错误码 2001-2010

### 物流模块（waves-logistics, port 8088）
- 物流渠道管理（支持物流属性过滤：普货/带电/带磁/危险品）
- 运费模板（首重/续重阶梯计费）
- 运单管理（CREATED → LABEL_PRINTED → PICKED_UP → IN_TRANSIT → CUSTOMS_CLEARED → OUT_FOR_DELIVERY → DELIVERED → COMPLETED / EXCEPTION）
- 物流事件（手动录入轨迹，根据 statusCode 自动更新运单状态）
- 运费计算
- 错误码 6001-6011

---

## 模块依赖关系

```
                     ┌──────────────┐
                     │ waves-goods  │ 产品中心
                     │ (SPU/SKU/    │
                     │  Goods/属性) │
                     └──────┬───────┘
                            │
              ┌─────────────┼─────────────┐
              ▼             ▼             ▼
      ┌──────────┐  ┌──────────┐  ┌──────────┐
      │ purchase │  │inventory │  │  order   │ 销售订单
      │  采购    │  │  库存    │  │ 履约+包裹│
      └─────┬────┘  └────┬─────┘  └─────┬────┘
            │            │              │
            │ 收货→入库单 │ 出库单驱动   │ 创建履约单→出库单
            └───────────►│◄─────────────┘
                         │              │
                    出库单确认           │ 包裹交接物流
                         │              ▼
                         │      ┌──────────┐
                         └─────►│logistics │ 物流
                                │ 渠道+运单 │
                                │ 运费+轨迹 │
                                └──────────┘
```

## 服务与端口

| 模块 | 端口 | 说明 |
|------|------|------|
| waves-gateway | 8080 | API 网关 |
| waves-goods | 8081 | 产品中心 |
| waves-order | 8082 | 销售订单 + 履约 + 包裹 |
| waves-settlement | 8083 | 结算服务（待改造） |
| waves-base | 8084 | 基础服务 |
| waves-purchase | 8085 | 采购服务 |
| waves-inventory | 8086 | 库存服务 |
| waves-logistics | 8088 | 物流服务 |

## 关键设计原则

- **单据驱动库存**：所有跨模块库存变动通过入库单/出库单驱动，不直接操作库存
- **单据编码引用**：模块间通过单据编码（purchaseOrderCode、outboundOrderCode 等）关联，不使用数据库 ID
- **在途由采购单追踪**：采购发运后 SHIPPED 状态追踪在途，库存模块不维护在途量
- **履约单驱动出库**：创建履约单时创建出库单锁定库存，包裹交接后确认出库单
- **统一响应格式**：所有 API 返回 ResponseDto\<T\>

## 实施优先级

| 优先级 | 模块 | 前置依赖 | 状态 |
|--------|------|----------|------|
| P0 | waves-inventory | waves-goods | 设计完成，待实现 |
| P0 | waves-purchase | waves-goods, waves-inventory | 设计完成，待实现 |
| P1 | waves-order 改造 | waves-goods, waves-inventory | 设计完成，待实现 |
| P2 | waves-logistics | waves-order | 设计完成，待实现 |
| P3 | waves-settlement 改造 | waves-order | 待设计 |
