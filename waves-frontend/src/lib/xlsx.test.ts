import type { TemplateColumn } from "@/lib/schemas/task"
import { describe, expect, it } from "vitest"
import { buildImportXlsx, parseImportBuffer } from "./xlsx"

const columns: TemplateColumn[] = [
  {
    order: 1,
    header: "skuCode",
    required: true,
    dataType: "TEXT",
    example: "SKU-RED-XL",
    dataSource: null,
    enumValues: null,
  },
  {
    order: 2,
    header: "name",
    required: true,
    dataType: "TEXT",
    example: "红色加厚 XL",
    dataSource: null,
    enumValues: null,
  },
  {
    order: 3,
    header: "spuCode",
    required: true,
    dataType: "DICT",
    example: "SPU-001",
    dataSource: "/api/spu/options",
    enumValues: null,
  },
  {
    order: 4,
    header: "price",
    required: true,
    dataType: "NUMBER",
    example: "199.00",
    dataSource: null,
    enumValues: null,
  },
]

describe("parseImportBuffer", () => {
  it("round-trip：buildImportXlsx 生成 → 解析回读数据一致", async () => {
    const rows = [
      { skuCode: "SKU-A", name: "甲", spuCode: "SPU-1", price: "12.5" },
      { skuCode: "SKU-B", name: "乙", spuCode: "SPU-2", price: "20" },
    ]
    const file = buildImportXlsx(rows, columns, "test.xlsx")

    const parsed = await parseImportBuffer(file, columns)

    expect(parsed).toEqual(rows)
  })

  it("跳过与模板 example 全一致的第 2 行（同后端 isExampleRow）", async () => {
    const example = {
      skuCode: "SKU-RED-XL",
      name: "红色加厚 XL",
      spuCode: "SPU-001",
      price: "199.00",
    }
    const file = buildImportXlsx(
      [example, { skuCode: "SKU-A", name: "甲", spuCode: "SPU-1", price: "1" }],
      columns,
      "t.xlsx",
    )

    const parsed = await parseImportBuffer(file, columns)

    // 生成的 xlsx 中示例行在第 2 行 → 被跳过
    expect(parsed).toEqual([{ skuCode: "SKU-A", name: "甲", spuCode: "SPU-1", price: "1" }])
  })

  it("表头缺列时抛出对齐后端文案的错误", async () => {
    const partialColumns = columns.slice(0, 3)
    const file = buildImportXlsx(
      [{ skuCode: "A", name: "a", spuCode: "S", price: "1" }],
      columns,
      "t.xlsx",
    )

    await expect(parseImportBuffer(file, partialColumns)).rejects.toThrow(
      "表头与模板不符：多余列：price",
    )
  })
})
