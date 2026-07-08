#!/usr/bin/env bash
# Happy path 端到端测试：采购 → 入库 → 销售订单 → 履约单 → 出库
# 全程通过 gateway (localhost:8080) 调用，验证完整业务链路。
#
# 期望的库存变化：
#   初始: available=0, locked=0
#   采购入库后: available=100, locked=0
#   创建履约单后: available=90, locked=10  (锁定 10)
#   包裹交接后: available=90, locked=0    (从 locked 扣除 10)
#
# 用法: ./scripts/happy-path.sh

set -euo pipefail

GW="http://localhost:8080"
PASS=0; FAIL=0

step() { echo; echo "── $* ──"; }

# 调 API，同时检查 HTTP 200 和业务 code=200
# $1 = method, $2 = path, $3 = json body (optional)
call() {
  local method="$1" path="$2" body="${3:-}"
  local resp code biz_code biz_msg
  if [[ -n "$body" ]]; then
    resp=$(curl -s -w '\n__HTTP_%{http_code}__' -X "$method" "$GW$path" \
            -H 'Content-Type: application/json' -d "$body")
  else
    resp=$(curl -s -w '\n__HTTP_%{http_code}__' -X "$method" "$GW$path")
  fi
  local http_code=$(echo "$resp" | grep -oE '__HTTP_[0-9]+__' | tr -d '_HTTP')
  local body_out=$(echo "$resp" | sed '/__HTTP_/d')
  biz_code=$(echo "$body_out" | jq -r '.code // "?"')
  biz_msg=$(echo "$body_out" | jq -r '.message // ""')

  printf "  %s %-32s → HTTP %s, code=%s" "$method" "$path" "$http_code" "$biz_code"
  if [[ "$biz_msg" != "" && "$biz_msg" != "success" ]]; then
    printf " (%s)" "$biz_msg"
  fi
  echo

  if [[ "$http_code" != "200" || "$biz_code" != "200" ]]; then
    FAIL=$((FAIL+1)); return 1
  fi
  PASS=$((PASS+1))
}

# 查库存并打印
inv() {
  local resp=$(curl -s "$GW/api/inventory/WH-001/SKU-001")
  local avail=$(echo "$resp" | jq -r '.data.availableQty // "null"')
  local locked=$(echo "$resp" | jq -r '.data.lockedQty // "null"')
  local total=$(echo "$resp" | jq -r '.data.totalQty // "null"')
  printf "  库存 WH-001/SKU-001: available=%s locked=%s total=%s\n" "$avail" "$locked" "$total"
}

echo "=============================="
echo "  Waves Happy Path 端到端测试"
echo "=============================="

# ── 准备：分类、仓库、供应商、SPU、SKU ──
step "1. 准备基础数据"
call POST /api/category       '{"code":"CAT-PHONE","name":"手机"}'
call POST /api/warehouse      '{"code":"WH-001","name":"北京仓","address":"北京市朝阳区"}'
call POST /api/supplier       '{"code":"SUPP-001","name":"华为供应商","contactName":"张三","contactPhone":"13800000000","address":"深圳市"}'
call POST /api/spu            '{"spuCode":"SPU-001","name":"测试手机","categoryCode":"CAT-PHONE","brand":"HUAWEI"}'
call POST /api/sku/single     '{"spuCode":"SPU-001","skuCode":"SKU-001","name":"P60 Pro 256G 黑色","price":99.99}'
call POST /api/logistics-channel '{"code":"CH-001","name":"顺丰国际","carrier":"SF","type":"INTERNATIONAL_EXPRESS","enabled":true}'

# ── 采购 ──
step "2. 采购单：建单 → 提交 → 确认 → 发货"
call POST /api/purchase-order '{"purchaseOrderCode":"PO-001","supplierCode":"SUPP-001","items":[{"skuCode":"SKU-001","quantity":100,"unitPrice":25.50}]}'
call PUT  /api/purchase-order/code/PO-001/submit
call PUT  /api/purchase-order/code/PO-001/confirm
call PUT  /api/purchase-order/code/PO-001/ship

# ── 入库 ──
step "3. 收货单：建单 → 确认（触发库存 +100）"
call POST /api/receive-order  '{"receiveOrderCode":"RO-001","supplierCode":"SUPP-001","warehouseCode":"WH-001","items":[{"purchaseOrderCode":"PO-001","skuCode":"SKU-001","quantity":100}]}'
call PUT  /api/receive-order/code/RO-001/confirm
echo "  期望：available=100, locked=0"
inv

# ── 销售订单 ──
step "4. 销售订单：建单 → 确认"
call POST /api/sales-order    '{"salesOrderCode":"SO-001","salesPlatform":"INDEPENDENT","items":[{"skuCode":"SKU-001","quantity":10,"unitPrice":99.99}]}'
call PUT  /api/sales-order/code/SO-001/confirm

# ── 履约单 ──
step "5. 履约单：建单（自动创建出库单 + 锁定 10）→ 拣货"
call POST /api/fulfillment-order '{"fulfillmentOrderCode":"FO-001","salesOrderCode":"SO-001","warehouseCode":"WH-001","items":[{"skuCode":"SKU-001","quantity":10}]}'
call PUT  /api/fulfillment-order/code/FO-001/pick
echo "  期望：available=90, locked=10"
inv

# ── 包裹 + 出库 ──
step "6. 包裹：建单 → 打包 → 交接（自动建运单 + 确认出库扣减 locked）"
call POST /api/package        '{"packageCode":"PKG-001","fulfillmentOrderCode":"FO-001","items":[{"skuCode":"SKU-001","quantity":10}]}'
call PUT  /api/package/code/PKG-001/pack
call PUT  /api/package/code/PKG-001/handover '{"channelCode":"CH-001","destinationCountry":"CN","destinationZone":"CN-110000"}'
echo "  期望：available=90, locked=0"
inv

# ── 验证运单 ──
step "7. 验证：运单已生成"
shipment_count=$(curl -s "$GW/api/shipment" | jq -r '.data | length')
echo "  运单总数: $shipment_count (期望 ≥ 1)"

# ── 汇总 ──
echo
echo "=============================="
echo "  通过 $PASS / 失败 $FAIL"
echo "=============================="
[[ $FAIL -eq 0 ]] && exit 0 || exit 1
