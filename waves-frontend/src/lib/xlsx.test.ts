import type { TemplateColumn } from "@/lib/schemas/task"
import { describe, expect, it } from "vitest"
import {
  type SheetColumn,
  applySheetPaste,
  buildImportXlsx,
  parseImportBuffer,
  parseImportSheetBuffer,
} from "./xlsx"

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

describe("parseImportSheetBuffer & applySheetPaste", () => {
  it("宽容解析含多余非接口列（如 costPrice / remark）时不抛错，并保留 custom 列数据", async () => {
    const fileColumns: TemplateColumn[] = [
      ...columns,
      {
        order: 5,
        header: "costPrice",
        required: false,
        dataType: "NUMBER",
        example: "",
        dataSource: null,
        enumValues: null,
      },
      {
        order: 6,
        header: "remark",
        required: false,
        dataType: "TEXT",
        example: "",
        dataSource: null,
        enumValues: null,
      },
    ]
    const rows = [
      {
        skuCode: "SKU-A",
        name: "甲",
        spuCode: "SPU-001",
        price: "99",
        costPrice: "45",
        remark: "首单",
      },
    ]
    const file = buildImportXlsx(rows, fileColumns, "with-extra.xlsx")

    const sheet = await parseImportSheetBuffer(file, columns)

    expect(sheet.extraHeaders).toEqual(["costPrice", "remark"])
    expect(sheet.missingHeaders).toEqual([])
    expect(sheet.columns.map((c) => [c.header, c.kind])).toEqual([
      ["skuCode", "api"],
      ["name", "api"],
      ["spuCode", "api"],
      ["price", "api"],
      ["costPrice", "custom"],
      ["remark", "custom"],
    ])
    expect(sheet.rows).toEqual(rows)
  })

  it("缺少某模板列时记录 missingHeaders 并自动补空字符串列", async () => {
    const partialCols = columns.slice(0, 3)
    const file = buildImportXlsx(
      [{ skuCode: "SKU-1", name: "测试", spuCode: "SPU-001" }],
      partialCols,
      "missing.xlsx",
    )

    const sheet = await parseImportSheetBuffer(file, columns)

    expect(sheet.missingHeaders).toEqual(["price"])
    expect(sheet.rows).toEqual([{ skuCode: "SKU-1", name: "测试", spuCode: "SPU-001", price: "" }])
  })

  it("含自定义列的行数据传给 buildImportXlsx 后仅保留接口列，可通过严格 parseImportBuffer", async () => {
    const rowsWithCustom = [
      {
        skuCode: "SKU-A",
        name: "甲",
        spuCode: "SPU-001",
        price: "199",
        costPrice: "88",
        remark: "内部备注",
      },
    ]
    const cleanFile = buildImportXlsx(rowsWithCustom, columns, "clean.xlsx")

    const strictParsed = await parseImportBuffer(cleanFile, columns)
    expect(strictParsed).toEqual([
      { skuCode: "SKU-A", name: "甲", spuCode: "SPU-001", price: "199" },
    ])
  })

  it("applySheetPaste 在粘贴超宽、超高二维数据时自动新增自定义列与行", () => {
    const customCols: SheetColumn[] = []
    const rows = [
      { key: 1, values: { skuCode: "SKU-001", name: "旧", spuCode: "SPU-001", price: "10" } },
    ]

    const result = applySheetPaste({
      templateColumns: columns,
      customColumns: customCols,
      rows,
      target: [2, 0],
      values: [
        ["SPU-002", "199", "供应商A", "批次1"],
        ["SPU-003", "299", "供应商B", "批次2"],
      ],
      keySeed: 100,
    })

    expect(result.addedColumns.map((c) => c.header)).toEqual(["自定义列_1", "自定义列_2"])
    expect(result.addedRowCount).toBe(1)
    expect(result.rows).toEqual([
      {
        key: 1,
        values: {
          skuCode: "SKU-001",
          name: "旧",
          spuCode: "SPU-002",
          price: "199",
          自定义列_1: "供应商A",
          自定义列_2: "批次1",
        },
      },
      {
        key: 100,
        values: {
          spuCode: "SPU-003",
          price: "299",
          自定义列_1: "供应商B",
          自定义列_2: "批次2",
        },
      },
    ])
  })
})
