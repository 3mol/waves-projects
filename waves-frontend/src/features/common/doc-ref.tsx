import { cn } from "@/lib/utils"
import { Link } from "@tanstack/react-router"

/**
 * 单据互导航规范（记忆 doc-ref-navigation）：
 * 单据间的引用统一为 {type, code} pair，DocRef 是唯一跳转出口——
 * 内部查 DOC_ROUTES 注册表得到路由与单据中文名；无路由的类型渲染为纯文本
 * （未来在注册表加行后自动升级为链接，引用处零改动）。
 *
 * 新域上线：在 DOC_ROUTES 加一行即可让全站引用获得跳转能力。
 */

export interface DocRouteDef {
  /** 详情路由模板（$code 为占位） */
  route: string
  /** 单据中文名（title 提示用） */
  label: string
}

/** 类型 = 网关资源前缀（与后端路由一致），按现有详情页路由盘点注册。 */
export const DOC_ROUTES: Record<string, DocRouteDef> = {
  "transfer-plan": { route: "/transfers/transfer-plans/$code", label: "调拨计划" },
  "transfer-order": { route: "/transfers/transfer-orders/$code", label: "调拨单" },
  "transfer-fulfillment": { route: "/transfers/fulfillments/$code", label: "调拨履约" },
  "outbound-order": { route: "/inventory/outbound-orders/$code", label: "出库单" },
  "inbound-order": { route: "/inventory/inbound-orders/$code", label: "入库单" },
  shipment: { route: "/logistics/shipments/$code", label: "运单" },
  "multi-package-shipment": {
    route: "/logistics/multi-package-shipments/$code",
    label: "多包裹货件",
  },
  "sales-order": { route: "/orders/sales-orders/$code", label: "销售订单" },
  "fulfillment-order": { route: "/orders/fulfillment-orders/$code", label: "履约订单" },
  package: { route: "/orders/packages/$code", label: "包裹" },
  "purchase-order": { route: "/purchase/purchase-orders/$code", label: "采购单" },
  "receive-order": { route: "/purchase/receive-orders/$code", label: "收货单" },
  "purchase-return": { route: "/purchase/returns/$code", label: "采购退货" },
  "settlement-order": { route: "/settlements/settlement-orders/$code", label: "结算单" },
  spu: { route: "/goods/spus/$code", label: "SPU" },
  sku: { route: "/goods/skus/$code", label: "SKU" },
}

/**
 * 字段名约定：存量 DTO 的裸 xxxCode 字段 → 单据类型（前端识别用，后端暂不破坏性改造）。
 * 新代码优先直接传 type；这个映射服务于旧 DTO 的包装。
 */
export const CODE_FIELD_TYPES: Record<string, string> = {
  transferPlanCode: "transfer-plan",
  transferOrderCode: "transfer-order",
  fulfillmentCode: "transfer-fulfillment",
  outboundOrderCode: "outbound-order",
  inboundOrderCode: "inbound-order",
  shipmentCode: "shipment",
  salesOrderCode: "sales-order",
  fulfillmentOrderCode: "fulfillment-order",
  packageCode: "package",
  purchaseOrderCode: "purchase-order",
  receiveOrderCode: "receive-order",
  returnCode: "purchase-return",
  settlementOrderCode: "settlement-order",
  spuCode: "spu",
  skuCode: "sku",
}

/**
 * 将库存入/出库单或库存流水的 (sourceType/referenceType, code) 映射为 DocRef 单据类型。
 * 未知或手工类型（如 MANUAL / ADJUSTMENT）返回 null，DocRef 按纯编码文本渲染。
 */
export function resolveSourceDocType(
  sourceType: string,
  sourceCode?: string | null,
): string | null {
  switch (sourceType) {
    case "PURCHASE_RECEIVE":
    case "RECEIVE_ORDER":
      return "receive-order"
    case "PURCHASE_INBOUND":
      return "inbound-order"
    case "PURCHASE_ORDER":
      return "purchase-order"
    case "PURCHASE_RETURN":
      return "purchase-return"
    case "SALES_ORDER":
      return "sales-order"
    case "FULFILLMENT_ORDER":
      return "fulfillment-order"
    case "INBOUND_ORDER":
      return "inbound-order"
    case "OUTBOUND_ORDER":
      return "outbound-order"
    case "SHIPMENT":
      return "shipment"
    case "SHIPMENT_FREIGHT":
      return sourceCode?.startsWith("MPS") ? "multi-package-shipment" : "shipment"
    case "TRANSFER": {
      if (!sourceCode) return null
      if (sourceCode.startsWith("TF-")) return "transfer-fulfillment"
      if (sourceCode.startsWith("MPS")) return "multi-package-shipment"
      if (sourceCode.startsWith("TO-")) return "transfer-order"
      return null
    }
    default:
      return null
  }
}

/** 可导航单据引用。空值渲染 em dash；无路由类型渲染纯编码。 */
export function DocRef({
  type,
  code,
  className,
}: {
  type: string | null
  code: string | null | undefined
  className?: string
}) {
  if (!code) return <span className="text-muted-foreground">—</span>
  const def = type ? DOC_ROUTES[type] : undefined
  if (!def) {
    // 无路由的类型：纯文本编码（注册表加行后自动升级）
    return <span className={cn("font-mono text-xs", className)}>{code}</span>
  }
  return (
    <Link
      to={def.route}
      params={{ code }}
      title={`查看${def.label} ${code}`}
      onClick={(e) => e.stopPropagation()}
      className={cn("text-primary font-mono text-xs underline-offset-2 hover:underline", className)}
    >
      {code}
    </Link>
  )
}
