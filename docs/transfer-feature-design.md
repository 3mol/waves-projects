# 调拨功能（waves-transfer）设计文档

> 仓库间货物调拨功能的设计已拆分为 4 个子文档，便于分模块实现与并行开发。

## 子文档导航

| 文档                                                | 范围                                                                         | 适用读者                            |
|---------------------------------------------------|----------------------------------------------------------------------------|---------------------------------|
| [00 · 公共契约](./transfer-feature/00-contracts.md)   | 事件、错误码、枚举、Feign DTO（多服务共享）                                                 | 改 waves-common 与 *-client 模块时先看 |
| [01 · 库存服务改动](./transfer-feature/01-inventory.md) | waves-inventory：OutboundOrder/InboundOrder 的 TRANSFER 分支、新原语、异步消费          | 实现 waves-inventory 侧            |
| [02 · 物流服务改动](./transfer-feature/02-logistics.md) | waves-logistics：新增 `MultiPackageShipment` 实体/服务/控制器、发布 `ShipmentCompleted` | 实现 waves-logistics 侧            |
| [03 · 调拨服务](./transfer-feature/03-transfer.md)    | waves-transfer（新模块）：状态机、领域模型、操作、API、测试                                     | 实现新服务                           |

## 实施顺序

```
[00 契约] ──┬─▶ [01 库存] ──┐
           └─▶ [02 物流] ──┴─▶ [03 调拨] ──▶ [集成测试]
```

1. **00 契约**先落地（waves-common 枚举/事件/错误码、各 client 的 Feign DTO）。
2. **01 库存**与 **02 物流**并行实现（互不依赖）。
3. **03 调拨**依赖前两者就绪。
4. 最后在 waves-test 加端到端集成测试。

## 核心约定

- 所有库存变动**通过 `OutboundOrder` / `InboundOrder` 驱动**，写入 `InventoryTransaction` 流水，不直接改
  `Inventory`。
- 调拨一单分多箱、一箱可多 SKU；同目的仓的箱可跨调拨合并到一笔 `MultiPackageShipment`。
- 货件签收通过 Kafka 事件 `ShipmentCompleted` 异步通知 waves-inventory（回写库存）与 waves-transfer（更新
  Box 状态）。
- 调拨完成时发布 `TransferCompleted`（当前无消费者，为财务/审计预留）。
