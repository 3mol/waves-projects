import type { TemplateColumn } from "@/lib/schemas/task"
import * as XLSX from "@e965/xlsx"

/**
 * 导入 xlsx 的前端解析/生成（与后端 POI 解析规则对齐，防预览与执行漂移）：
 * - 表头 = 第 1 行（按模板 header 名取列，顺序无关）；数据从第 2 行起
 * - 跳过模板示例行：第 2 行且所有配置了 example 的列与 example 全一致（同后端 isExampleRow）
 * - 表头缺列/多列直接抛错（文案对齐后端 headersMatch）
 * - 值一律 toString 归一（NUMBER→"12.5"，与表格字符串键语义闭合）
 */

export type ParsedRow = Record<string, string>

export type SheetColumn = TemplateColumn & {
  kind: "api" | "custom"
  width?: number
}

export type ParsedSheet = {
  columns: SheetColumn[]
  rows: ParsedRow[]
  extraHeaders: string[]
  missingHeaders: string[]
}

export type SheetEditableRow = {
  key: number
  values: Record<string, string>
}

/** 与后端 headersMatch 同语义：缺列/多列 fatal，顺序不一致忽略（按列名读取）。 */
function assertHeadersMatch(actual: string[], columns: TemplateColumn[]): void {
  const expected = columns.map((c) => c.header)
  const expectedSet = new Set(expected)
  const actualSet = new Set(actual.map((h) => String(h ?? "").trim()))
  const missing = expected.filter((h) => !actualSet.has(h))
  const extra = actual.map(String).filter((h) => h && !expectedSet.has(h))
  if (missing.length > 0 || extra.length > 0) {
    const parts: string[] = []
    if (missing.length > 0) parts.push(`缺少必填列：${missing.join(", ")}`)
    if (extra.length > 0) parts.push(`多余列：${extra.join(", ")}（疑似旧模板或用错模板）`)
    throw new Error(`表头与模板不符：${parts.join("；")}`)
  }
}

/** 与后端 isExampleRow 同规则：第 2 行且所有 example 列与 example 全一致。 */
function isExampleRow(cells: string[], rowIndex: number, columns: TemplateColumn[]): boolean {
  const exampleColumns = columns.filter((c) => c.example.length > 0)
  if (exampleColumns.length === 0 || rowIndex !== 2) return false
  const headerIndex = new Map(columns.map((c, i) => [c.header, i]))
  return exampleColumns.every((c) => cells[headerIndex.get(c.header) as number] === c.example)
}

function cellToString(v: unknown): string {
  if (v == null) return ""
  if (v instanceof Date) return v.toISOString().slice(0, 10)
  return String(v)
}

/** 解析 xlsx（ArrayBuffer 或 File）为 header→value 行数组；表头不符抛错。 */
export async function parseImportBuffer(
  input: ArrayBuffer | File,
  columns: TemplateColumn[],
): Promise<ParsedRow[]> {
  const buffer = input instanceof File ? await input.arrayBuffer() : input
  const workbook = XLSX.read(buffer, { type: "array" })
  const sheet = workbook.Sheets[workbook.SheetNames[0]]
  if (!sheet) throw new Error("文件中没有工作表")

  // header:1 → 二维数组（单元格原值），rowIndex 对齐 xlsx 物理行号（1-based）
  const matrix = XLSX.utils.sheet_to_json<unknown[]>(sheet, { header: 1, raw: true, defval: null })
  if (matrix.length === 0) throw new Error("文件内容为空")

  const headers = (matrix[0] ?? []).map(cellToString)
  assertHeadersMatch(headers, columns)
  const headerIndex = new Map(columns.map((c, i) => [c.header, i]))

  const rows: ParsedRow[] = []
  for (let i = 1; i < matrix.length; i++) {
    const cells = (matrix[i] ?? []).map(cellToString)
    const rowIndex = i + 1 // xlsx 物理行号
    if (isExampleRow(cells, rowIndex, columns)) continue
    if (cells.every((c) => c === "")) continue // 空行忽略
    const row: ParsedRow = {}
    for (const c of columns) {
      row[c.header] = cells[headerIndex.get(c.header) as number] ?? ""
    }
    rows.push(row)
  }
  return rows
}

/** 便捷入口：File → 行数组。 */
export function parseImportFile(input: File, columns: TemplateColumn[]): Promise<ParsedRow[]> {
  return parseImportBuffer(input, columns)
}

function uniqueExtraHeader(rawHeader: string, used: Set<string>): string {
  if (!used.has(rawHeader)) return rawHeader
  let suffix = 2
  while (used.has(`${rawHeader}_${suffix}`)) suffix++
  return `${rawHeader}_${suffix}`
}

/**
 * 宽容模式解析 xlsx（在线 Sheet 编辑器用）：
 * - 匹配到的模板列标记为 `kind: "api"`；
 * - 文件缺失的模板列记入 `missingHeaders` 并补空列（不直接抛错，可在在线表格补齐或映射）；
 * - 文件多余的非模板列保留为 `kind: "custom"` 辅助列，提交导入时由 `buildImportXlsx` 自动剥离。
 */
export async function parseImportSheetBuffer(
  input: ArrayBuffer | File,
  templateColumns: TemplateColumn[],
): Promise<ParsedSheet> {
  const buffer = input instanceof File ? await input.arrayBuffer() : input
  const workbook = XLSX.read(buffer, { type: "array" })
  const sheet = workbook.Sheets[workbook.SheetNames[0]]
  if (!sheet) throw new Error("文件中没有工作表")

  const matrix = XLSX.utils.sheet_to_json<unknown[]>(sheet, { header: 1, raw: true, defval: null })
  if (matrix.length === 0) throw new Error("文件内容为空")

  const rawHeaders = (matrix[0] ?? []).map((cell) => cellToString(cell).trim())
  const templateHeaderSet = new Set(templateColumns.map((c) => c.header))
  const usedHeaders = new Set<string>(templateColumns.map((c) => c.header))
  const matchedHeaderToColIdx = new Map<string, number>()
  const extraEntries: Array<{ header: string; colIdx: number }> = []

  rawHeaders.forEach((h, idx) => {
    if (!h) return
    if (templateHeaderSet.has(h) && !matchedHeaderToColIdx.has(h)) {
      matchedHeaderToColIdx.set(h, idx)
      return
    }
    const uniqueName = uniqueExtraHeader(h, usedHeaders)
    usedHeaders.add(uniqueName)
    extraEntries.push({ header: uniqueName, colIdx: idx })
  })

  const missingHeaders: string[] = []
  const apiColumns: SheetColumn[] = templateColumns.map((c) => {
    if (!matchedHeaderToColIdx.has(c.header)) missingHeaders.push(c.header)
    return { ...c, kind: "api" }
  })

  const customColumns: SheetColumn[] = extraEntries.map((entry, idx) => ({
    order: templateColumns.length + idx + 1,
    header: entry.header,
    required: false,
    dataType: "TEXT",
    example: "",
    dataSource: null,
    enumValues: null,
    kind: "custom",
  }))

  const matchedExampleCols = templateColumns.filter(
    (c) => c.example.length > 0 && matchedHeaderToColIdx.has(c.header),
  )

  const rows: ParsedRow[] = []
  for (let i = 1; i < matrix.length; i++) {
    const rawCells = matrix[i] ?? []
    const cells = rawCells.map(cellToString)
    const rowIndex = i + 1
    if (
      rowIndex === 2 &&
      matchedExampleCols.length > 0 &&
      matchedExampleCols.every((c) => {
        const colIdx = matchedHeaderToColIdx.get(c.header) as number
        return (cells[colIdx] ?? "") === c.example
      })
    ) {
      continue
    }
    if (cells.every((c) => c === "")) continue

    const row: ParsedRow = {}
    for (const c of apiColumns) {
      const colIdx = matchedHeaderToColIdx.get(c.header)
      row[c.header] = colIdx !== undefined ? (cells[colIdx] ?? "") : ""
    }
    for (const entry of extraEntries) {
      row[entry.header] = cells[entry.colIdx] ?? ""
    }
    rows.push(row)
  }

  return {
    columns: [...apiColumns, ...customColumns],
    rows,
    extraHeaders: extraEntries.map((e) => e.header),
    missingHeaders,
  }
}

/**
 * 在线表格矩阵粘贴纯函数：
 * - 以 target = [col, row] 为左上锚点批量写入；
 * - 宽度超出当前列数时，自动创建不重名的 `自定义列_N` 承接；
 * - 高度超出当前行数时，自动在末尾追加空行。
 */
export function applySheetPaste(params: {
  templateColumns: TemplateColumn[]
  customColumns: SheetColumn[]
  rows: SheetEditableRow[]
  target: readonly [col: number, row: number]
  values: readonly (readonly string[])[]
  keySeed?: number
}): {
  customColumns: SheetColumn[]
  rows: SheetEditableRow[]
  addedColumns: SheetColumn[]
  addedRowCount: number
} {
  const { templateColumns, customColumns, rows, target, values, keySeed } = params
  if (values.length === 0) {
    return {
      customColumns,
      rows,
      addedColumns: [],
      addedRowCount: 0,
    }
  }

  const [startCol, startRow] = target
  const maxWidth = values.reduce((max, r) => Math.max(max, r.length), 0)
  const existingCols: SheetColumn[] = [
    ...templateColumns.map((c) => ({ ...c, kind: "api" as const })),
    ...customColumns,
  ]
  const usedHeaders = new Set(existingCols.map((c) => c.header))
  const neededTotalCols = startCol + maxWidth
  const addedColumns: SheetColumn[] = []

  let seq = 1
  while (existingCols.length + addedColumns.length < neededTotalCols) {
    while (usedHeaders.has(`自定义列_${seq}`)) seq++
    const header = `自定义列_${seq}`
    usedHeaders.add(header)
    addedColumns.push({
      order: existingCols.length + addedColumns.length + 1,
      header,
      required: false,
      dataType: "TEXT",
      example: "",
      dataSource: null,
      enumValues: null,
      kind: "custom",
    })
  }

  const allCols = [...existingCols, ...addedColumns]
  const nextRows = rows.map((r) => ({ key: r.key, values: { ...r.values } }))
  const baseKey = Math.max(keySeed ?? Date.now(), ...nextRows.map((r) => r.key + 1), 1)
  let addedRowCount = 0

  while (nextRows.length < startRow + values.length) {
    nextRows.push({ key: baseKey + addedRowCount, values: {} })
    addedRowCount++
  }

  for (let dr = 0; dr < values.length; dr++) {
    const rowValues = values[dr]
    for (let dc = 0; dc < rowValues.length; dc++) {
      const col = allCols[startCol + dc]
      if (!col) continue
      nextRows[startRow + dr].values[col.header] = rowValues[dc] ?? ""
    }
  }

  return {
    customColumns: [...customColumns, ...addedColumns],
    rows: nextRows,
    addedColumns,
    addedRowCount,
  }
}

/**
 * 由表格行数据生成导入 xlsx 文件（统一走 multipart 上传的审计要求）：
 * 第 1 行表头、数据从第 2 行起、不带示例行（与后端 parse 的行号语义对齐）。
 */
export function buildImportXlsx(
  rows: ParsedRow[],
  columns: TemplateColumn[],
  fileName: string,
): File {
  const headers = columns.map((c) => c.header)
  const aoa: string[][] = [headers, ...rows.map((row) => headers.map((h) => row[h] ?? ""))]
  const sheet = XLSX.utils.aoa_to_sheet(aoa)
  const workbook = XLSX.utils.book_new()
  XLSX.utils.book_append_sheet(workbook, sheet, "import")
  const buffer = XLSX.write(workbook, { bookType: "xlsx", type: "array" }) as ArrayBuffer
  return new File([buffer], fileName, {
    type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  })
}
