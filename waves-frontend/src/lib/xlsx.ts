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
