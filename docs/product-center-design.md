# 产品中心模块设计文档

## Context

waves-goods 模块升级为完整产品中心，包含产品定义（SPU/SKU）和平台上架商品（Goods）两层。

## 设计原则

- **产品中心只管商品信息**，SPU/SKU/Goods 均不记录库存
- **所有编码全局唯一**：spuCode、skuCode、分类code、属性code
- **属性由定义驱动**：先定义属性 → 组装属性组 → 产品引用 → 得到初始化属性列表
- **分类先定义再引用**：SPU 通过 categoryCode 引用预定义分类
- **Goods 是平台上架商品**：关联产品 SKU（可选）、携带商品属性和平台属性

---

## 整体架构

```
┌─────────────────── 产品定义层 ───────────────────┐
│                                                   │
│  Category ──→ SPU ──→ 单品SKU                     │
│  (分类)       (产品)    (产品规格)                  │
│                     └→ 组合品SKU ──→ 引用单品SKU   │
│                                                   │
│  AttributeDef ──→ AttributeGroup ──→ 被产品引用    │
│  (属性定义)       (属性组)                          │
└───────────────────────────────────────────────────┘
                        │
                        │ 平台上架时关联（可选）
                        ▼
┌─────────────────── 平台上架层 ───────────────────┐
│                                                   │
│  Goods (平台上架商品)                              │
│  ├── platformSku: 平台SKU                         │
│  ├── relatedSkuCode: 关联产品SKU（可为空）          │
│  ├── salesId: 销售ID                              │
│  ├── name: 名称                                   │
│  ├── salesStatus: 销售状态                        │
│  ├── salesPlatform: 销售平台                      │
│  ├── productAttributes[]: 商品属性（三元组，同SKU） │
│  └── platformAttributes[]: 平台属性（三元组）       │
│       ASIN, 父ASIN, FNSKU, ProductId, ItemNumber  │
│                                                   │
└───────────────────────────────────────────────────┘
```

---

## 属性体系设计

### 核心概念

```
┌─────────────────────────────────────────────────────────┐
│  AttributeDef (属性定义)                                  │
│  全局属性注册表：CODE / NAME / VALUE_TYPE / UNIT / OPTIONS │
└──────────────────────┬──────────────────────────────────┘
                       │ 被属性组引用
                       ▼
┌─────────────────────────────────────────────────────────┐
│  AttributeGroup (属性组)                                  │
│  预设一组属性 + 每个属性的 required 标记                    │
│  items: [{attributeCode, required}, ...]                 │
└──────────────────────┬──────────────────────────────────┘
                       │ 被 SPU / Goods 引用
                       ▼
┌─────────────────────────────────────────────────────────┐
│  SPU / Goods 引用属性组 → 解析出属性定义 + required 信息    │
│  创建 SKU / Goods 时按定义生成属性列表，校验 required 填值  │
└─────────────────────────────────────────────────────────┘
```

### AttributeDef（属性定义）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 属性编码，全局唯一（@NotBlank） |
| name | String | 显示名称（@NotBlank） |
| valueType | AttributeValueType | TEXT / NUMBER / ENUM |
| unit | String | 默认单位（如 `kg`、`cm`、`""`） |
| options | MutableList\<String\> | ENUM 类型的可选值列表 |

> AttributeDef 只定义属性的结构（类型、单位、可选值），不定义是否必填。required 由属性组在使用时按场景决定。

### AttributeValueType 枚举

| 值 | 说明 | 示例 |
|----|------|------|
| TEXT | 文本 | code=`MATERIAL`, name="材质", value="铝合金" |
| NUMBER | 数值（配合 unit） | code=`WEIGHT`, name="重量", value="0.2", unit="kg" |
| ENUM | 枚举（配合 options） | code=`LOGISTICS_TYPE`, name="物流类型", options=["带电","普货","液体"] |

### AttributeGroup（属性组）

| 字段 | 类型 | 说明 |
|------|------|------|
| groupCode | String | 组编码，全局唯一（@NotBlank） |
| name | String | 显示名称（@NotBlank） |
| items | MutableList\<AttributeGroupItem\> | 属性定义列表（含 required 标记） |

**AttributeGroupItem**（数据类）：

| 字段 | 类型 | 说明 |
|------|------|------|
| attributeCode | String | 引用的属性定义 CODE（@NotBlank） |
| required | Boolean | 在此属性组中是否必填（默认 false） |

> 同一个属性定义在不同属性组中可以有不同的 required 设置。例如 `WEIGHT` 在"物流属性组"中 required=true，在"基础属性组"中 required=false。

### AttributeTriple（属性三元组，SKU/Goods 共用）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 属性定义 CODE（从 AttributeDef 继承） |
| name | String | 显示名称（从 AttributeDef 继承） |
| value | String | 属性值（如"黑色"、"0.171"），创建时可为空 |
| unit | String | 单位（从 AttributeDef 继承） |
| valueType | AttributeValueType | 值类型（从 AttributeDef 继承） |

### 预置属性定义示例

**产品属性**：

| code | name | valueType | unit | options |
|------|------|-----------|------|---------|
| COLOR | 颜色 | TEXT | | |
| STORAGE | 存储容量 | TEXT | | |
| WEIGHT | 重量 | NUMBER | kg | |
| LENGTH | 长度 | NUMBER | cm | |
| WIDTH | 宽度 | NUMBER | cm | |
| HEIGHT | 高度 | NUMBER | cm | |
| LOGISTICS_TYPE | 物流类型 | ENUM | | 带电,普货,液体 |
| ORIGIN | 产地 | TEXT | | |

**平台属性**（以 Amazon 为例）：

| code | name | valueType | unit |
|------|------|-----------|------|
| ASIN | ASIN | TEXT | |
| PARENT_ASIN | 父ASIN | TEXT | |
| FNSKU | FNSKU | TEXT | |
| PRODUCT_ID | ProductId | TEXT | |
| ITEM_NUMBER | ItemNumber | TEXT | |

### 预置属性组示例

**产品属性组**：

| groupCode | name | items |
|-----------|------|-------|
| PHONE_SPECS | 手机规格 | COLOR(required=false), STORAGE(required=false) |
| LOGISTICS | 物流属性 | WEIGHT(required=true), LENGTH(required=false), WIDTH(required=false), HEIGHT(required=false), LOGISTICS_TYPE(required=true) |
| BASIC | 基础属性 | ORIGIN(required=false) |

**平台属性组**：

| groupCode | name | items |
|-----------|------|-------|
| AMAZON_ATTRS | Amazon平台属性 | ASIN(required=true), PARENT_ASIN(required=false), FNSKU(required=false), PRODUCT_ID(required=false), ITEM_NUMBER(required=false) |

---

## 分类体系

### Category（分类定义）

SPU 通过 `categoryCode` 引用预定义分类。

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 分类编码，全局唯一（@NotBlank） |
| name | String | 分类名称（@NotBlank） |

### 预置分类示例

| code | name |
|------|------|
| PHONE | 手机 |
| EARPHONE | 耳机 |
| TABLET | 平板 |
| ACCESSORY | 配件 |
| LAPTOP | 笔记本电脑 |

---

## 数据模型

### 实体总览

```
Category          AttributeDef         AttributeGroup
(分类)             (属性定义)            (属性组: items[{code,required}])
     │                   │                    │
     │ spuCode引用        │ items引用           │ groupCode引用
     ▼                   ▼                    ▼
     ┌──── SPU (产品) ────────────────────────┐
     │  categoryCode                          │
     │  attributeGroupCodes[]                 │
     │  extraAttributeCodes[]                 │
     └────────────┬──────────────────────────┘
                  │ spuCode关联
                  ▼
          ┌── SKU (产品规格) ──────────┐
          │  type: SINGLE / BUNDLE     │
          │  attributes: AttributeTriple│
          │  bundleComponents[]        │
          └────────────┬───────────────┘
                       │ relatedSkuCode（可选关联）
                       ▼
          ┌── Goods (平台上架商品) ──────────────────┐
          │  platformSku                             │
          │  relatedSkuCode                          │
          │  salesId, name                           │
          │  salesStatus, salesPlatform              │
          │  productAttributeGroupCodes[]            │
          │  extraProductAttributeCodes[]            │
          │  platformAttributeGroupCodes[]           │
          │  extraPlatformAttributeCodes[]           │
          │  → productAttributes: AttributeTriple[]  │
          │  → platformAttributes: AttributeTriple[] │
          └──────────────────────────────────────────┘
```

### Category（继承 BaseEntity）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 分类编码，全局唯一（@NotBlank） |
| name | String | 分类名称（@NotBlank） |

### AttributeDef（继承 BaseEntity）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 属性编码，全局唯一（@NotBlank） |
| name | String | 显示名称（@NotBlank） |
| valueType | AttributeValueType | TEXT / NUMBER / ENUM |
| unit | String | 默认单位 |
| options | MutableList\<String\> | ENUM 类型的可选值列表 |

### AttributeGroup（继承 BaseEntity）

| 字段 | 类型 | 说明 |
|------|------|------|
| groupCode | String | 组编码，全局唯一（@NotBlank） |
| name | String | 显示名称（@NotBlank） |
| items | MutableList\<AttributeGroupItem\> | 属性定义列表（含 required 标记） |

### AttributeGroupItem（数据类）

| 字段 | 类型 | 说明 |
|------|------|------|
| attributeCode | String | 引用的属性定义 CODE（@NotBlank） |
| required | Boolean | 在此组中是否必填（默认 false） |

### Spu（继承 BaseEntity）

| 字段 | 类型 | 说明 |
|------|------|------|
| spuCode | String | SPU编码，全局唯一（@NotBlank） |
| name | String | 产品名称（@NotBlank） |
| description | String | 产品描述 |
| categoryCode | String | 分类编码，引用 Category.code（@NotBlank） |
| brand | String | 品牌（@NotBlank） |
| images | String | 图片URL，逗号分隔 |
| status | Int | 1=上架, 0=下架 |
| attributeGroupCodes | MutableList\<String\> | 引用的属性组编码列表 |
| extraAttributeCodes | MutableList\<String\> | 额外引用的属性定义 CODE |

> **resolvedAttributeCodes** 不存储，运行时计算 = 属性组展开 ∪ 额外属性

### Sku（继承 BaseEntity，用 SkuType 区分类型）

| 字段 | 类型 | 说明 |
|------|------|------|
| spuCode | String | 关联的 SPU 编码（@NotBlank） |
| skuCode | String | SKU编码，全局唯一（@NotBlank） |
| name | String | 显示名称（@NotBlank） |
| type | SkuType | SINGLE 或 BUNDLE |
| price | BigDecimal | 售价（@NotNull, @Min(0)） |
| status | Int | 1=上架, 0=下架 |
| attributes | MutableList\<AttributeTriple\> | SKU属性实例（从 SPU 属性定义初始化，用户填值） |
| bundleComponents | MutableList\<BundleComponent\> | 仅组合品，引用单品SKU |

### Goods（继承 BaseEntity，平台上架商品）

| 字段 | 类型 | 说明 |
|------|------|------|
| platformSku | String | 平台SKU编码，全局唯一（@NotBlank） |
| relatedSkuCode | String? | 关联的产品SKU编码（可为空，表示尚未关联产品） |
| salesId | String | 销售ID（@NotBlank） |
| name | String | 商品名称（@NotBlank） |
| salesStatus | SalesStatus | 销售状态 |
| salesPlatform | String | 销售平台（@NotBlank）。如 `AMAZON`、`SHOPIFY` |
| productAttributeGroupCodes | MutableList\<String\> | 商品属性引用的属性组 |
| extraProductAttributeCodes | MutableList\<String\> | 额外商品属性 CODE |
| productAttributes | MutableList\<AttributeTriple\> | 商品属性实例（三元组，同 SKU 机制） |
| platformAttributeGroupCodes | MutableList\<String\> | 平台属性引用的属性组 |
| extraPlatformAttributeCodes | MutableList\<String\> | 额外平台属性 CODE |
| platformAttributes | MutableList\<AttributeTriple\> | 平台属性实例（三元组） |

> 商品属性和平台属性都通过属性组机制初始化，复用同一套 AttributeDef / AttributeGroup 体系。

### SalesStatus 枚举

| 值 | 说明 |
|----|------|
| DRAFT | 草稿 |
| ON_SALE | 在售 |
| OFF_SALE | 下架 |

### SkuType 枚举

| 值 | 说明 |
|----|------|
| SINGLE | 单品SKU |
| BUNDLE | 组合品SKU |

### BundleComponent（数据类）

| 字段 | 类型 | 说明 |
|------|------|------|
| componentSkuId | Long | 组件单品SKU的ID |
| quantity | Int | 组件数量（@Min(1)） |

### AttributeTriple（数据类，SKU/Goods 共用）

| 字段 | 类型 | 说明 |
|------|------|------|
| code | String | 属性定义 CODE |
| name | String | 属性显示名称（从 AttributeDef 继承） |
| value | String | 属性值，创建时可为空 |
| unit | String | 单位（从 AttributeDef 继承） |
| valueType | AttributeValueType | 值类型（从 AttributeDef 继承） |

---

## API 设计

### 分类端点（CategoryController）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/category` | 创建分类 |
| PUT | `/api/category/{id}` | 更新分类 |
| GET | `/api/category/{id}` | 获取分类 |
| GET | `/api/category` | 列出所有分类 |
| GET | `/api/category/code/{code}` | 按 code 查询 |

### 属性定义端点（AttributeDefController）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/attr-def` | 创建属性定义 |
| PUT | `/api/attr-def/{id}` | 更新属性定义 |
| GET | `/api/attr-def/{id}` | 获取属性定义 |
| GET | `/api/attr-def` | 列出所有属性定义 |
| GET | `/api/attr-def/code/{code}` | 按 code 查询 |

### 属性组端点（AttributeGroupController）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/attr-group` | 创建属性组（校验 items 中的 attributeCode 都存在） |
| PUT | `/api/attr-group/{id}` | 更新属性组 |
| GET | `/api/attr-group/{id}` | 获取属性组（含展开后的属性定义详情） |
| GET | `/api/attr-group` | 列出所有属性组 |

### SPU 端点（SpuController）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/spu` | 创建 SPU（引用分类 + 属性组 + 额外属性） |
| PUT | `/api/spu/{id}` | 更新 SPU |
| GET | `/api/spu/{id}` | 获取 SPU 详情（含解析后的属性定义列表 + SKU列表） |
| GET | `/api/spu` | 列出所有 SPU |
| PUT | `/api/spu/{id}/status` | 上下架 |

### SKU 端点（SkuController）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/sku/single` | 创建单品SKU（从 SPU 属性定义初始化，用户填值） |
| POST | `/api/sku/bundle` | 创建组合品SKU（校验组件必须是单品） |
| GET | `/api/sku/{id}` | 获取 SKU 详情 |
| GET | `/api/sku` | 列出所有 SKU |
| GET | `/api/sku/by-spu/{spuCode}` | 按 spuCode 查询 SKU 列表 |
| PUT | `/api/sku/{id}/price` | 更新价格 |

### Goods 端点（GoodsController）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/goods` | 创建平台上架商品（初始化商品属性 + 平台属性） |
| PUT | `/api/goods/{id}` | 更新商品信息 |
| GET | `/api/goods/{id}` | 获取商品详情（含展开的属性） |
| GET | `/api/goods` | 列出所有商品 |
| GET | `/api/goods/by-sku/{skuCode}` | 按关联SKU查询商品列表 |
| PUT | `/api/goods/{id}/status` | 更新销售状态 |
| PUT | `/api/goods/{id}/link-sku` | 关联/更换产品SKU |

---

## 核心业务逻辑

### 属性定义创建校验
1. code 全局唯一

### 属性组创建校验
1. groupCode 全局唯一
2. items 中的每个 attributeCode 都必须在 AttributeDef 中存在

### SPU 创建校验
1. spuCode 全局唯一
2. categoryCode 必须在分类定义中存在
3. attributeGroupCodes 中的每个 groupCode 都必须存在
4. extraAttributeCodes 中的每个 code 都必须在 AttributeDef 中存在
5. **解析 attributeCodes** = 组内展开 ∪ 额外属性（去重）

### 单品SKU 创建流程
1. skuCode 全局唯一
2. spuCode 对应的 SPU 必须存在
3. **初始化 attributes**：根据 SPU 解析后的 attributeCodes，从 AttributeDef 查出定义，生成 `AttributeTriple` 列表（value 为空，等用户填入）
4. 校验填入的 attributes：required 属性必须有 value，ENUM 类型 value 必须在 options 中

### 组合品创建校验
1. skuCode 全局唯一
2. spuCode 对应的 SPU 必须存在
3. 组件 SKU 必须存在且为 SINGLE 类型
4. 不允许嵌套组合品
5. 不允许重复组件

### Goods 创建流程
1. platformSku 全局唯一
2. 如果 relatedSkuCode 非空，对应的 SKU 必须存在
3. **初始化商品属性**：根据 productAttributeGroupCodes + extraProductAttributeCodes 解析，从 AttributeDef 生成 `AttributeTriple` 列表
4. **初始化平台属性**：根据 platformAttributeGroupCodes + extraPlatformAttributeCodes 解析，从 AttributeDef 生成 `AttributeTriple` 列表
5. 校验填入的属性值：required 属性必须有 value，ENUM 类型 value 必须在 options 中
6. 如果关联了 SKU，商品属性的 attributeCodes 应与 SKU 的属性定义兼容

### 错误码

| 错误码 | 常量 | 说明 |
|--------|------|------|
| 1001 | GOODS_NOT_FOUND | 商品不存在 |
| 1002 | PLATFORM_SKU_DUPLICATE | platformSku已存在 |
| 1003 | SPU_NOT_FOUND | SPU不存在 |
| 1004 | SKU_NOT_FOUND | SKU不存在 |
| 1005 | SPU_CODE_DUPLICATE | spuCode已存在 |
| 1006 | SKU_CODE_DUPLICATE | skuCode已存在 |
| 1007 | BUNDLE_COMPONENT_NOT_FOUND | 组合品组件SKU不存在 |
| 1008 | BUNDLE_CANNOT_CONTAIN_BUNDLE | 不允许嵌套组合品 |
| 1009 | BUNDLE_COMPONENT_DUPLICATE | 组合品组件重复 |
| 1010 | ATTR_DEF_NOT_FOUND | 属性定义不存在 |
| 1011 | ATTR_DEF_CODE_DUPLICATE | 属性定义code已存在 |
| 1012 | ATTR_GROUP_NOT_FOUND | 属性组不存在 |
| 1013 | ATTR_GROUP_CODE_DUPLICATE | 属性组groupCode已存在 |
| 1014 | ATTR_REQUIRED_MISSING | 必填属性值缺失 |
| 1015 | ATTR_ENUM_VALUE_INVALID | 枚举属性值不在可选范围内 |
| 1016 | CATEGORY_NOT_FOUND | 分类不存在 |
| 1017 | CATEGORY_CODE_DUPLICATE | 分类code已存在 |

---

## 文件结构

### 新增文件

```
waves-common/src/main/kotlin/cc/miaooo/waves/common/enum/
    ├── SkuType.kt                           # SkuType 枚举
    ├── AttributeValueType.kt                # AttributeValueType 枚举
    └── SalesStatus.kt                       # SalesStatus 枚举

waves-goods/src/main/kotlin/cc/miaooo/waves/goods/
    ├── entity/
    │   ├── Category.kt                      # 分类实体
    │   ├── AttributeDef.kt                  # 属性定义实体
    │   ├── AttributeGroup.kt                # 属性组实体 + AttributeGroupItem
    │   ├── Spu.kt                           # SPU 实体
    │   ├── Sku.kt                           # SKU 实体 + AttributeTriple + BundleComponent
    │   └── Goods.kt                         # Goods 实体（平台上架商品）
    ├── dto/
    │   ├── CategoryDto.kt                   # 分类 DTO
    │   ├── AttributeDefDto.kt               # 属性定义 DTO
    │   ├── AttributeGroupDto.kt             # 属性组 DTO
    │   ├── SpuDto.kt                        # SPU DTO
    │   ├── SkuDto.kt                        # SKU DTO
    │   └── GoodsDto.kt                      # Goods DTO
    ├── service/
    │   ├── CategoryService.kt               # 分类 CRUD
    │   ├── AttributeDefService.kt           # 属性定义 CRUD
    │   ├── AttributeGroupService.kt         # 属性组 CRUD
    │   ├── SpuService.kt                    # SPU CRUD + 属性解析
    │   ├── SkuService.kt                    # SKU CRUD + 组合品逻辑
    │   └── GoodsService.kt                  # Goods CRUD + 双属性初始化
    └── controller/
        ├── CategoryController.kt            # /api/category
        ├── AttributeDefController.kt        # /api/attr-def
        ├── AttributeGroupController.kt      # /api/attr-group
        ├── SpuController.kt                 # /api/spu
        ├── SkuController.kt                 # /api/sku
        └── GoodsController.kt              # /api/goods（新定义，替换旧版）
```

### 修改文件

```
waves-common/.../exception/BusinessException.kt    # 新增错误码 1001-1017
waves-gateway/.../application.properties            # 新增路由
```

### 删除文件（旧 Goods 体系）

```
waves-goods/.../entity/Goods.kt           # 旧 Goods 实体 → 被 entity/Goods.kt 替代
waves-goods/.../dto/GoodsDto.kt           # 旧 DTO → 被 dto/GoodsDto.kt 替代
waves-goods/.../dto/StockRequest.kt        # 库存相关，产品中心不记录库存
waves-goods/.../service/GoodsService.kt    # 旧 Service → 被 service/GoodsService.kt 替代
waves-goods/.../controller/GoodsController.kt  # 旧 Controller → 被 controller/GoodsController.kt 替代
```

---

## DTO 设计

### 分类 DTO

```kotlin
data class CreateCategoryRequest(
    @field:NotBlank val code: String,
    @field:NotBlank val name: String
)

data class CategoryResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)
```

### 属性定义 DTO

```kotlin
data class CreateAttributeDefRequest(
    @field:NotBlank val code: String,
    @field:NotBlank val name: String,
    val valueType: AttributeValueType = AttributeValueType.TEXT,
    val unit: String = "",
    val options: List<String> = emptyList()
)

data class AttributeDefResponse(
    val id: Long?,
    val code: String,
    val name: String,
    val valueType: AttributeValueType,
    val unit: String,
    val options: List<String>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)
```

### 属性组 DTO

```kotlin
data class CreateAttributeGroupRequest(
    @field:NotBlank val groupCode: String,
    @field:NotBlank val name: String,
    val items: List<AttributeGroupItemRequest> = emptyList()
)

data class AttributeGroupItemRequest(
    @field:NotBlank val attributeCode: String,    // "WEIGHT"
    val required: Boolean = false                 // 在此组中是否必填
)

data class AttributeGroupResponse(
    val id: Long?,
    val groupCode: String,
    val name: String,
    val items: List<AttributeGroupItemResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)

data class AttributeGroupItemResponse(
    val attributeCode: String,
    val attributeName: String,                    // 从 AttributeDef 解析
    val valueType: AttributeValueType,
    val unit: String,
    val options: List<String>,
    val required: Boolean
)
```

### SPU DTO

```kotlin
data class CreateSpuRequest(
    @field:NotBlank val spuCode: String,
    @field:NotBlank val name: String,
    val description: String = "",
    @field:NotBlank val categoryCode: String,
    @field:NotBlank val brand: String,
    val images: String = "",
    val attributeGroupCodes: List<String> = emptyList(),
    val extraAttributeCodes: List<String> = emptyList()
)

data class SpuResponse(
    val id: Long?,
    val spuCode: String,
    val name: String,
    val description: String,
    val categoryCode: String,
    val categoryName: String,
    val brand: String,
    val images: String,
    val status: Int,
    val attributeGroupCodes: List<String>,
    val extraAttributeCodes: List<String>,
    val resolvedAttributes: List<ResolvedAttributeResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)

data class SpuDetailResponse(
    val id: Long?,
    val spuCode: String,
    val name: String,
    val description: String,
    val categoryCode: String,
    val categoryName: String,
    val brand: String,
    val images: String,
    val status: Int,
    val attributeGroupCodes: List<String>,
    val extraAttributeCodes: List<String>,
    val resolvedAttributes: List<ResolvedAttributeResponse>,
    val skus: List<SkuSummaryResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)

data class ResolvedAttributeResponse(
    val code: String,
    val name: String,
    val valueType: AttributeValueType,
    val unit: String,
    val options: List<String>,
    val required: Boolean                          // 从属性组 items 中解析
)

data class SkuSummaryResponse(
    val id: Long?,
    val skuCode: String,
    val name: String,
    val type: SkuType,
    val price: BigDecimal,
    val status: Int
)
```

### SKU DTO

```kotlin
data class CreateSingleSkuRequest(
    @field:NotBlank val spuCode: String,
    @field:NotBlank val skuCode: String,
    @field:NotBlank val name: String,
    @field:NotNull @field:Min(0) val price: BigDecimal,
    val attributes: List<AttributeRequest> = emptyList()
)

data class CreateBundleSkuRequest(
    @field:NotBlank val spuCode: String,
    @field:NotBlank val skuCode: String,
    @field:NotBlank val name: String,
    @field:NotNull @field:Min(0) val price: BigDecimal,
    @field:NotEmpty val components: List<BundleComponentRequest>
)

data class AttributeRequest(
    @field:NotBlank val code: String,
    val value: String = ""
)

data class BundleComponentRequest(
    @field:NotNull val componentSkuId: Long,
    @field:NotNull @field:Min(1) val quantity: Int
)

data class SkuResponse(
    val id: Long?,
    val spuCode: String,
    val skuCode: String,
    val name: String,
    val type: SkuType,
    val price: BigDecimal,
    val status: Int,
    val attributes: List<AttributeTripleResponse>,
    val components: List<BundleComponentResponse>?
)

data class AttributeTripleResponse(
    val code: String,
    val name: String,
    val value: String,
    val unit: String,
    val valueType: AttributeValueType
)

data class BundleComponentResponse(
    val componentSkuId: Long,
    val componentSkuCode: String,
    val componentSkuName: String,
    val quantity: Int
)
```

### Goods DTO

```kotlin
data class CreateGoodsRequest(
    @field:NotBlank val platformSku: String,
    val relatedSkuCode: String? = null,                   // 可选关联产品SKU
    @field:NotBlank val salesId: String,
    @field:NotBlank val name: String,
    val salesStatus: SalesStatus = SalesStatus.DRAFT,
    @field:NotBlank val salesPlatform: String,             // "AMAZON", "SHOPIFY"
    // 商品属性（同 SKU 机制，引用属性组）
    val productAttributeGroupCodes: List<String> = emptyList(),
    val extraProductAttributeCodes: List<String> = emptyList(),
    val productAttributes: List<AttributeRequest> = emptyList(),
    // 平台属性（引用平台属性组）
    val platformAttributeGroupCodes: List<String> = emptyList(),
    val extraPlatformAttributeCodes: List<String> = emptyList(),
    val platformAttributes: List<AttributeRequest> = emptyList()
)

data class LinkSkuRequest(
    @field:NotBlank val relatedSkuCode: String
)

data class GoodsResponse(
    val id: Long?,
    val platformSku: String,
    val relatedSkuCode: String?,
    val relatedSkuName: String?,                          // 从 SKU 解析
    val salesId: String,
    val name: String,
    val salesStatus: SalesStatus,
    val salesPlatform: String,
    val productAttributes: List<AttributeTripleResponse>,
    val platformAttributes: List<AttributeTripleResponse>,
    val createdAt: LocalDateTime,
    val updatedAt: LocalDateTime
)
```

---

## 示例流程

```bash
# ===== 0. 定义分类 =====

curl -X POST http://localhost:8080/api/category \
  -H "Content-Type: application/json" \
  -d '{"code": "PHONE", "name": "手机"}'

# ===== 1. 定义属性 =====

# 产品属性
curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "COLOR", "name": "颜色", "valueType": "TEXT"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "STORAGE", "name": "存储容量", "valueType": "TEXT"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "WEIGHT", "name": "重量", "valueType": "NUMBER", "unit": "kg"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "LOGISTICS_TYPE", "name": "物流类型", "valueType": "ENUM", "options": ["带电","普货","液体"]}'

# 平台属性（Amazon）
curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "ASIN", "name": "ASIN", "valueType": "TEXT"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "PARENT_ASIN", "name": "父ASIN", "valueType": "TEXT"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "FNSKU", "name": "FNSKU", "valueType": "TEXT"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "PRODUCT_ID", "name": "ProductId", "valueType": "TEXT"}'

curl -X POST http://localhost:8080/api/attr-def \
  -H "Content-Type: application/json" \
  -d '{"code": "ITEM_NUMBER", "name": "ItemNumber", "valueType": "TEXT"}'

# ===== 2. 组装属性组 =====

curl -X POST http://localhost:8080/api/attr-group \
  -H "Content-Type: application/json" \
  -d '{
    "groupCode": "PHONE_SPECS",
    "name": "手机规格",
    "items": [
      {"attributeCode": "COLOR", "required": false},
      {"attributeCode": "STORAGE", "required": false}
    ]
  }'

curl -X POST http://localhost:8080/api/attr-group \
  -H "Content-Type: application/json" \
  -d '{
    "groupCode": "AMAZON_ATTRS",
    "name": "Amazon平台属性",
    "items": [
      {"attributeCode": "ASIN", "required": true},
      {"attributeCode": "PARENT_ASIN", "required": false},
      {"attributeCode": "FNSKU", "required": false},
      {"attributeCode": "PRODUCT_ID", "required": false},
      {"attributeCode": "ITEM_NUMBER", "required": false}
    ]
  }'

# ===== 3. 创建 SPU =====

curl -X POST http://localhost:8080/api/spu \
  -H "Content-Type: application/json" \
  -d '{
    "spuCode": "IP15",
    "name": "iPhone 15",
    "description": "Apple iPhone 15",
    "categoryCode": "PHONE",
    "brand": "Apple",
    "attributeGroupCodes": ["PHONE_SPECS"]
  }'

# ===== 4. 创建单品 SKU =====

curl -X POST http://localhost:8080/api/sku/single \
  -H "Content-Type: application/json" \
  -d '{
    "spuCode": "IP15",
    "skuCode": "IP15-BLK-128",
    "name": "iPhone 15, 黑色, 128GB",
    "price": 5999,
    "attributes": [
      {"code": "COLOR", "value": "黑色"},
      {"code": "STORAGE", "value": "128GB"}
    ]
  }'

# ===== 5. 创建平台上架商品（关联产品SKU） =====

curl -X POST http://localhost:8080/api/goods \
  -H "Content-Type: application/json" \
  -d '{
    "platformSku": "AMZ-IP15-BLK-128-001",
    "relatedSkuCode": "IP15-BLK-128",
    "salesId": "SELL-001",
    "name": "Apple iPhone 15, 128GB, Black",
    "salesStatus": "DRAFT",
    "salesPlatform": "AMAZON",
    "productAttributeGroupCodes": ["PHONE_SPECS"],
    "productAttributes": [
      {"code": "COLOR", "value": "Black"},
      {"code": "STORAGE", "value": "128GB"}
    ],
    "platformAttributeGroupCodes": ["AMAZON_ATTRS"],
    "platformAttributes": [
      {"code": "ASIN", "value": "B0CJ1K8XYZ"},
      {"code": "PARENT_ASIN", "value": "B0CJ1K8PARENT"},
      {"code": "FNSKU", "value": "X001ABCDEF"},
      {"code": "PRODUCT_ID", "value": "194252912345"},
      {"code": "ITEM_NUMBER", "value": "IP15-BLK-128-US"}
    ]
  }'

# ===== 6. 也可创建未关联产品的商品 =====

curl -X POST http://localhost:8080/api/goods \
  -H "Content-Type: application/json" \
  -d '{
    "platformSku": "AMZ-NEW-PRODUCT-001",
    "salesId": "SELL-002",
    "name": "New Product TBD",
    "salesStatus": "DRAFT",
    "salesPlatform": "AMAZON",
    "productAttributeGroupCodes": ["PHONE_SPECS"],
    "platformAttributeGroupCodes": ["AMAZON_ATTRS"],
    "platformAttributes": [
      {"code": "ASIN", "value": "B0CJ1K8NEW"}
    ]
  }'

# ===== 7. 后续关联产品SKU =====

curl -X PUT http://localhost:8080/api/goods/2/link-sku \
  -H "Content-Type: application/json" \
  -d '{"relatedSkuCode": "IP15-BLK-128"}'

# ===== 8. 查询 =====

# 查看商品详情
curl http://localhost:8080/api/goods/1

# 按产品SKU查询上架商品
curl http://localhost:8080/api/goods/by-sku/IP15-BLK-128

# 更新销售状态
curl -X PUT http://localhost:8080/api/goods/1/status \
  -H "Content-Type: application/json" \
  -d '{"salesStatus": "ON_SALE"}'
```
