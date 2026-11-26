import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover"
import { useDatasourceSearch } from "@/lib/queries/use-task"
import type { DatasourceOption, TemplateColumn } from "@/lib/schemas/task"
import { type SheetColumn, applySheetPaste } from "@/lib/xlsx"
import {
  CompactSelection,
  type CustomCell,
  type CustomRenderer,
  DataEditor,
  type EditListItem,
  type GridCell,
  GridCellKind,
  type GridColumn,
  GridColumnIcon,
  type GridSelection,
  type Item,
  type Rectangle,
  type Theme,
} from "@glideapps/glide-data-grid"
import "@glideapps/glide-data-grid/dist/index.css"
import {
  ArrowRightLeftIcon,
  Columns3Icon,
  LockIcon,
  PlusIcon,
  Redo2Icon,
  Trash2Icon,
  Undo2Icon,
  XIcon,
} from "lucide-react"
import { useCallback, useEffect, useMemo, useRef, useState } from "react"
import { toast } from "sonner"
import { type EditableRow, useDatasourceValidation } from "./import-rows-table"

type DatasourceCellData = {
  readonly kind: "datasource-cell"
  readonly column: TemplateColumn
  readonly value: string
  readonly resolvedName?: string
  readonly invalid?: boolean
}

type DatasourceCell = CustomCell<DatasourceCellData>

type SheetSnapshot = {
  rows: EditableRow[]
  customColumns: SheetColumn[]
}

const MAX_HISTORY = 40

const GLIDE_THEME: Partial<Theme> = {
  accentColor: "#2456d6",
  accentFg: "#ffffff",
  accentLight: "rgba(36, 86, 214, 0.1)",
  bgCell: "#ffffff",
  bgCellMedium: "#f7f8fa",
  bgHeader: "#f7f8fa",
  bgHeaderHasFocus: "#eef2fc",
  bgHeaderHovered: "#eef0f3",
  textDark: "#1c1e21",
  textMedium: "#4b5563",
  textLight: "#6b7078",
  textHeader: "#1c1e21",
  textHeaderSelected: "#2456d6",
  borderColor: "#e4e6ea",
  horizontalBorderColor: "#eef0f3",
  headerBottomBorderColor: "#e4e6ea",
  fontFamily:
    'ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif',
  baseFontStyle: "13px",
  headerFontStyle: "600 12px",
  editorFontSize: "13px",
}

const INVALID_CELL_THEME: Partial<Theme> = {
  bgCell: "#fef2f2",
  textDark: "#dc2626",
}

function drawRoundedRectPath(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number,
) {
  const radius = Math.min(r, w / 2, h / 2)
  ctx.beginPath()
  ctx.moveTo(x + radius, y)
  ctx.lineTo(x + w - radius, y)
  ctx.quadraticCurveTo(x + w, y, x + w, y + radius)
  ctx.lineTo(x + w, y + h - radius)
  ctx.quadraticCurveTo(x + w, y + h, x + w - radius, y + h)
  ctx.lineTo(x + radius, y + h)
  ctx.quadraticCurveTo(x, y + h, x, y + h - radius)
  ctx.lineTo(x, y + radius)
  ctx.quadraticCurveTo(x, y, x + radius, y)
  ctx.closePath()
}

/** 单元格内浮层选择器：支持远程数据源模糊搜索（/api/task/datasource）与枚举过滤。 */
function DatasourceCellEditor({
  value,
  initialValue,
  onFinishedEditing,
}: {
  value: DatasourceCell
  initialValue?: string
  onFinishedEditing: (
    newValue?: DatasourceCell,
    movement?: readonly [-1 | 0 | 1, -1 | 0 | 1],
  ) => void
}) {
  const { column, value: currentValue } = value.data
  const isEnum = column.enumValues != null
  const [keyword, setKeyword] = useState(initialValue ?? "")
  const [activeIndex, setActiveIndex] = useState(0)
  const inputRef = useRef<HTMLInputElement>(null)

  const remote = useDatasourceSearch(isEnum ? undefined : column, keyword)
  const options: DatasourceOption[] = useMemo(() => {
    if (isEnum) {
      const q = keyword.trim().toLowerCase()
      return (column.enumValues ?? []).filter(
        (o) => o.code.toLowerCase().includes(q) || o.name.toLowerCase().includes(q),
      )
    }
    return remote.data ?? []
  }, [column.enumValues, isEnum, keyword, remote.data])

  useEffect(() => {
    inputRef.current?.focus()
    if (initialValue) {
      const len = initialValue.length
      inputRef.current?.setSelectionRange(len, len)
    }
  }, [initialValue])

  // biome-ignore lint/correctness/useExhaustiveDependencies: 选项集合变化即重置键盘选中索引，effect 无须读取 options
  useEffect(() => {
    setActiveIndex(0)
  }, [options.length])

  function commitOption(
    code: string,
    name?: string,
    movement: readonly [-1 | 0 | 1, -1 | 0 | 1] = [0, 1],
  ) {
    onFinishedEditing(
      {
        ...value,
        copyData: code,
        data: {
          ...value.data,
          value: code,
          resolvedName: name,
          invalid: false,
        },
      },
      movement,
    )
  }

  function commitCurrentOrActive(movement: readonly [-1 | 0 | 1, -1 | 0 | 1]) {
    const picked = options[activeIndex]
    if (picked) {
      commitOption(picked.code, picked.name, movement)
      return
    }
    const typed = keyword.trim()
    if (typed) {
      commitOption(typed, undefined, movement)
      return
    }
    onFinishedEditing(undefined, movement)
  }

  return (
    <div className="bg-popover text-popover-foreground border-border w-72 rounded-md border p-2 shadow-lg">
      <div className="text-muted-foreground mb-1.5 flex items-center justify-between text-xs">
        <span>{isEnum ? "枚举选项" : "远程数据源搜索"}</span>
        {currentValue ? (
          <button
            type="button"
            className="text-muted-foreground hover:text-foreground inline-flex items-center gap-0.5 text-xs"
            onMouseDown={(e) => {
              e.preventDefault()
              commitOption("", undefined, [0, 0])
            }}
          >
            <XIcon className="size-3" /> 清空
          </button>
        ) : null}
      </div>
      <Input
        ref={inputRef}
        value={keyword}
        onChange={(e) => setKeyword(e.target.value)}
        placeholder={isEnum ? "筛选枚举值…" : "输入编码或名称搜索…"}
        className="mb-2 h-8 text-xs"
        onKeyDown={(e) => {
          if (e.key === "ArrowDown") {
            e.preventDefault()
            e.stopPropagation()
            setActiveIndex((idx) => (options.length > 0 ? (idx + 1) % options.length : 0))
          } else if (e.key === "ArrowUp") {
            e.preventDefault()
            e.stopPropagation()
            setActiveIndex((idx) =>
              options.length > 0 ? (idx - 1 + options.length) % options.length : 0,
            )
          } else if (e.key === "Enter") {
            e.preventDefault()
            e.stopPropagation()
            commitCurrentOrActive([0, 1])
          } else if (e.key === "Tab") {
            e.preventDefault()
            e.stopPropagation()
            commitCurrentOrActive([e.shiftKey ? -1 : 1, 0])
          } else if (e.key === "Escape") {
            e.preventDefault()
            e.stopPropagation()
            onFinishedEditing(undefined)
          }
        }}
      />
      <div className="max-h-48 space-y-0.5 overflow-y-auto">
        {!isEnum && remote.isLoading ? (
          <div className="text-muted-foreground px-2 py-1.5 text-xs">搜索中…</div>
        ) : null}
        {options.length === 0 && (isEnum || !remote.isLoading) ? (
          <div className="text-muted-foreground px-2 py-1.5 text-xs">
            {keyword.trim() ? `无匹配项，按 Enter 写入「${keyword.trim()}」` : "无匹配选项"}
          </div>
        ) : null}
        {options.map((opt, idx) => (
          <button
            type="button"
            key={opt.code}
            onMouseDown={(e) => {
              e.preventDefault()
              commitOption(opt.code, opt.name)
            }}
            className={`flex w-full items-center justify-between rounded px-2 py-1.5 text-left text-xs ${
              idx === activeIndex || opt.code === currentValue
                ? "bg-accent text-accent-foreground font-medium"
                : "hover:bg-accent/60"
            }`}
          >
            <span className="font-mono">{opt.code}</span>
            <span className="text-muted-foreground truncate pl-2">{opt.name}</span>
          </button>
        ))}
      </div>
    </div>
  )
}

const datasourceCellRenderer: CustomRenderer<DatasourceCell> = {
  kind: GridCellKind.Custom,
  isMatch: (cell): cell is DatasourceCell =>
    (cell.data as { kind?: string }).kind === "datasource-cell",
  draw: (args, cell) => {
    const { ctx, theme, rect, highlighted } = args
    const { column, value, resolvedName, invalid } = cell.data
    const isEnum = column.enumValues != null
    const text = value.trim()

    if (invalid && !highlighted) {
      ctx.fillStyle = "rgba(239, 68, 68, 0.08)"
      ctx.fillRect(rect.x + 1, rect.y + 1, rect.width - 2, rect.height - 2)
    }

    ctx.save()
    ctx.beginPath()
    ctx.rect(rect.x + 2, rect.y + 1, Math.max(0, rect.width - 20), rect.height - 2)
    ctx.clip()

    const centerY = rect.y + rect.height / 2
    ctx.textBaseline = "middle"
    ctx.textAlign = "left"

    if (!text) {
      ctx.font = theme.baseFontFull
      ctx.fillStyle = theme.textLight
      ctx.fillText(isEnum ? "选择…" : "双击搜索…", rect.x + theme.cellHorizontalPadding, centerY)
    } else if (isEnum) {
      const okStyle = text === "ON_SALE"
      const pillBg = invalid ? "#fef2f2" : okStyle ? "rgba(16, 185, 129, 0.14)" : "#f1f5f9"
      const pillFg = invalid ? "#dc2626" : okStyle ? "#047857" : "#475569"
      ctx.font = `600 12px ${theme.fontFamily}`
      const textWidth = ctx.measureText(text).width
      const pillW = Math.min(textWidth + 14, Math.max(24, rect.width - 28))
      const pillH = Math.min(22, rect.height - 8)
      const px = rect.x + theme.cellHorizontalPadding
      const py = rect.y + (rect.height - pillH) / 2
      ctx.fillStyle = pillBg
      drawRoundedRectPath(ctx, px, py, pillW, pillH, 999)
      ctx.fill()
      ctx.fillStyle = pillFg
      ctx.fillText(text, px + 7, centerY)
    } else {
      ctx.font = "500 12px ui-monospace, SFMono-Regular, Menlo, monospace"
      ctx.fillStyle = invalid ? "#dc2626" : theme.textDark
      const codeX = rect.x + theme.cellHorizontalPadding
      ctx.fillText(text, codeX, centerY)
      const codeW = ctx.measureText(text).width
      if (invalid) {
        ctx.font = theme.baseFontFull
        ctx.fillStyle = "#dc2626"
        ctx.fillText(" (不存在)", codeX + codeW + 2, centerY)
      } else if (resolvedName) {
        ctx.font = theme.baseFontFull
        ctx.fillStyle = theme.textLight
        ctx.fillText(` · ${resolvedName}`, codeX + codeW + 2, centerY)
      }
    }
    ctx.restore()

    if (rect.width >= 44) {
      ctx.font = `12px ${theme.fontFamily}`
      ctx.fillStyle = theme.textLight
      ctx.textAlign = "center"
      ctx.textBaseline = "middle"
      ctx.fillText("▾", rect.x + rect.width - 11, rect.y + rect.height / 2)
    }

    if (invalid) {
      ctx.fillStyle = "#dc2626"
      ctx.beginPath()
      ctx.moveTo(rect.x + rect.width - 7, rect.y)
      ctx.lineTo(rect.x + rect.width, rect.y)
      ctx.lineTo(rect.x + rect.width, rect.y + 7)
      ctx.closePath()
      ctx.fill()
    }
  },
  provideEditor: () => ({
    editor: (p) => (
      <DatasourceCellEditor
        value={p.value}
        initialValue={p.initialValue}
        onFinishedEditing={p.onFinishedEditing}
      />
    ),
    disablePadding: true,
  }),
  onPaste: (val, cellData) => ({
    ...cellData,
    value: val.trim(),
    resolvedName: undefined,
  }),
  onDelete: (cell) => ({
    ...cell,
    copyData: "",
    data: {
      ...cell.data,
      value: "",
      resolvedName: undefined,
      invalid: false,
    },
  }),
}

function defaultColumnWidth(col: TemplateColumn): number {
  if (col.dataType === "DICT") return 168
  if (col.dataType === "NUMBER") return 120
  if (col.header.toLowerCase().includes("name")) return 180
  return 145
}

function iconForColumn(col: TemplateColumn): GridColumnIcon {
  if (col.dataType === "NUMBER") return GridColumnIcon.HeaderNumber
  if (col.dataType === "DATE") return GridColumnIcon.HeaderDate
  if (col.dataType === "DICT") return GridColumnIcon.HeaderLookup
  return GridColumnIcon.HeaderString
}

function isRowEmpty(row: EditableRow, columns: SheetColumn[]): boolean {
  return columns.every((c) => (row.values[c.header] ?? "").trim() === "")
}

function nextUniqueColumnName(base: string, existingHeaders: Set<string>): string {
  const trimmed = base.trim()
  if (!existingHeaders.has(trimmed)) return trimmed
  let idx = 2
  while (existingHeaders.has(`${trimmed}_${idx}`)) idx++
  return `${trimmed}_${idx}`
}

const EMPTY_SELECTION: GridSelection = {
  columns: CompactSelection.empty(),
  rows: CompactSelection.empty(),
  current: undefined,
}

/**
 * 基于 `@glideapps/glide-data-grid` 的高性能在线 Sheet 表格编辑器：
 * - 支持自由增删自定义非接口字段、列头菜单重命名/改类型/映射接口列；
 * - 支持矩形框选、拖拽填充柄、Ctrl+C/V 超宽自动扩列粘贴、Delete 批量清空；
 * - DICT 列原位挂载远程搜索 / 枚举选择浮层，联动批量存在性标红与名称回显。
 */
export function GlideImportSheet({
  templateColumns,
  rows,
  onChange,
  customColumns: controlledCustomCols,
  onCustomColumnsChange,
  height = 380,
}: {
  templateColumns: TemplateColumn[]
  rows: EditableRow[]
  onChange: (rows: EditableRow[]) => void
  customColumns?: SheetColumn[]
  onCustomColumnsChange?: (cols: SheetColumn[]) => void
  height?: number
}) {
  const [uncontrolledCustomCols, setUncontrolledCustomCols] = useState<SheetColumn[]>([])
  const customColumns = controlledCustomCols ?? uncontrolledCustomCols
  const setCustomColumns = onCustomColumnsChange ?? setUncontrolledCustomCols

  const [gridSelection, setGridSelection] = useState<GridSelection>(EMPTY_SELECTION)
  const [colWidths, setColWidths] = useState<Record<string, number>>({})
  const [freezeFirstCol, setFreezeFirstCol] = useState(true)
  const [history, setHistory] = useState<{ past: SheetSnapshot[]; future: SheetSnapshot[] }>({
    past: [],
    future: [],
  })

  // 新增自定义列 Popover
  const [addOpen, setAddOpen] = useState(false)
  const [newColName, setNewColName] = useState("")
  const [newColType, setNewColType] = useState<"TEXT" | "NUMBER">("TEXT")

  // 自定义列表头菜单
  const [headerMenu, setHeaderMenu] = useState<{
    colIndex: number
    bounds: Rectangle
  } | null>(null)
  const [renameValue, setRenameValue] = useState("")

  const wrapperRef = useRef<HTMLDivElement>(null)
  const portalRef = useRef<HTMLDivElement>(null)
  const [containerWidth, setContainerWidth] = useState(760)
  const localNameCacheRef = useRef<Record<string, Map<string, string>>>({})

  useEffect(() => {
    const el = wrapperRef.current
    if (!el || typeof ResizeObserver === "undefined") return
    setContainerWidth(Math.max(320, el.clientWidth))
    const observer = new ResizeObserver((entries) => {
      const nextWidth = entries[0]?.contentRect.width
      if (nextWidth && nextWidth > 0) {
        setContainerWidth(Math.floor(nextWidth))
      }
    })
    observer.observe(el)
    return () => observer.disconnect()
  }, [])

  useEffect(() => {
    if (!headerMenu) return
    function onDocMouseDown(e: MouseEvent) {
      const target = e.target as HTMLElement | null
      if (target?.closest("[data-glide-header-menu='true']")) return
      setHeaderMenu(null)
    }
    document.addEventListener("mousedown", onDocMouseDown)
    return () => document.removeEventListener("mousedown", onDocMouseDown)
  }, [headerMenu])

  const allColumns: SheetColumn[] = useMemo(
    () => [...templateColumns.map((c) => ({ ...c, kind: "api" as const })), ...customColumns],
    [templateColumns, customColumns],
  )

  const { invalidByColumn, namesByColumn } = useDatasourceValidation(templateColumns, rows)

  const cloneRows = useCallback(
    (source: EditableRow[]): EditableRow[] =>
      source.map((r) => ({ key: r.key, values: { ...r.values } })),
    [],
  )

  const commitWithHistory = useCallback(
    (nextRows: EditableRow[], nextCustomCols: SheetColumn[] = customColumns) => {
      setHistory((prev) => ({
        past: [
          ...prev.past.slice(-(MAX_HISTORY - 1)),
          { rows: cloneRows(rows), customColumns: [...customColumns] },
        ],
        future: [],
      }))
      if (nextCustomCols !== customColumns) {
        setCustomColumns(nextCustomCols)
      }
      onChange(nextRows)
    },
    [cloneRows, customColumns, onChange, rows, setCustomColumns],
  )

  const handleUndo = useCallback(() => {
    setHistory((prev) => {
      if (prev.past.length === 0) return prev
      const target = prev.past[prev.past.length - 1]
      onChange(cloneRows(target.rows))
      setCustomColumns(target.customColumns)
      return {
        past: prev.past.slice(0, -1),
        future: [{ rows: cloneRows(rows), customColumns: [...customColumns] }, ...prev.future],
      }
    })
  }, [cloneRows, customColumns, onChange, rows, setCustomColumns])

  const handleRedo = useCallback(() => {
    setHistory((prev) => {
      if (prev.future.length === 0) return prev
      const target = prev.future[0]
      onChange(cloneRows(target.rows))
      setCustomColumns(target.customColumns)
      return {
        past: [...prev.past, { rows: cloneRows(rows), customColumns: [...customColumns] }].slice(
          -MAX_HISTORY,
        ),
        future: prev.future.slice(1),
      }
    })
  }, [cloneRows, customColumns, onChange, rows, setCustomColumns])

  const gridColumns: GridColumn[] = useMemo(
    () =>
      allColumns.map((c) => ({
        id: c.header,
        title:
          c.kind === "api" ? (c.required ? `${c.header} *` : c.header) : `${c.header} (自定义)`,
        width: colWidths[c.header] ?? c.width ?? defaultColumnWidth(c),
        icon: iconForColumn(c),
        hasMenu: c.kind === "custom",
        themeOverride:
          c.kind === "custom"
            ? {
                bgHeader: "#f1f5f9",
                textHeader: "#475569",
              }
            : undefined,
      })),
    [allColumns, colWidths],
  )

  // 计算逐格本地校验错误数，供单元格标红与底栏计数
  const validationStats = useMemo(() => {
    let invalidCellCount = 0
    let filledRowCount = 0
    for (const row of rows) {
      if (isRowEmpty(row, allColumns)) continue
      const apiHasData = templateColumns.some((c) => (row.values[c.header] ?? "").trim() !== "")
      if (apiHasData) filledRowCount++

      for (const col of allColumns) {
        const val = (row.values[col.header] ?? "").trim()
        if (col.kind === "api" && col.required && val === "") {
          invalidCellCount++
          continue
        }
        if (val === "") continue
        if (col.dataType === "NUMBER" && !Number.isFinite(Number(val))) {
          invalidCellCount++
          continue
        }
        if (col.dataType === "DICT") {
          if (col.enumValues != null) {
            if (!col.enumValues.some((opt) => opt.code === val)) invalidCellCount++
          } else if (invalidByColumn[col.header]?.has(val)) {
            invalidCellCount++
          }
        }
      }
    }
    return { invalidCellCount, filledRowCount }
  }, [allColumns, invalidByColumn, rows, templateColumns])

  const getCellContent = useCallback(
    ([colIdx, rowIdx]: Item): GridCell => {
      const col = allColumns[colIdx]
      const row = rows[rowIdx]
      if (!col || !row) {
        return {
          kind: GridCellKind.Text,
          data: "",
          displayData: "",
          allowOverlay: false,
        }
      }
      const rawVal = row.values[col.header] ?? ""
      const trimmed = rawVal.trim()
      const rowBlank = isRowEmpty(row, allColumns)

      if (col.dataType === "DICT") {
        let invalid = false
        if (trimmed !== "") {
          if (col.enumValues != null) {
            invalid = !col.enumValues.some((o) => o.code === trimmed)
          } else {
            invalid = invalidByColumn[col.header]?.has(trimmed) ?? false
          }
        } else if (!rowBlank && col.kind === "api" && col.required) {
          invalid = true
        }
        const resolvedName =
          namesByColumn[col.header]?.get(trimmed) ??
          localNameCacheRef.current[col.header]?.get(trimmed) ??
          col.enumValues?.find((o) => o.code === trimmed)?.name

        const cell: DatasourceCell = {
          kind: GridCellKind.Custom,
          allowOverlay: true,
          copyData: rawVal,
          data: {
            kind: "datasource-cell",
            column: col,
            value: rawVal,
            resolvedName,
            invalid,
          },
        }
        return cell
      }

      const missingRequired = !rowBlank && col.kind === "api" && col.required && trimmed === ""
      const invalidNumber =
        col.dataType === "NUMBER" && trimmed !== "" && !Number.isFinite(Number(trimmed))

      return {
        kind: GridCellKind.Text,
        data: rawVal,
        displayData: rawVal,
        allowOverlay: true,
        contentAlign: col.dataType === "NUMBER" ? "right" : "left",
        themeOverride: missingRequired || invalidNumber ? INVALID_CELL_THEME : undefined,
      }
    },
    [allColumns, invalidByColumn, namesByColumn, rows],
  )

  const handleCellsEdited = useCallback(
    (edits: readonly EditListItem[]) => {
      if (edits.length === 0) return true
      const nextRows = cloneRows(rows)
      for (const { location, value } of edits) {
        const [colIdx, rowIdx] = location
        const col = allColumns[colIdx]
        if (!col || rowIdx < 0 || rowIdx >= nextRows.length) continue
        let nextStr = ""
        if (value.kind === GridCellKind.Text) {
          nextStr = value.data
        } else if (value.kind === GridCellKind.Number) {
          nextStr = value.data != null ? String(value.data) : ""
        } else if (value.kind === GridCellKind.Custom) {
          const data = value.data as Partial<DatasourceCellData> | undefined
          nextStr = typeof data?.value === "string" ? data.value : ""
          if (data?.resolvedName && nextStr.trim()) {
            let map = localNameCacheRef.current[col.header]
            if (!map) {
              map = new Map<string, string>()
              localNameCacheRef.current[col.header] = map
            }
            map.set(nextStr.trim(), data.resolvedName)
          }
        }
        nextRows[rowIdx].values[col.header] = nextStr
      }
      commitWithHistory(nextRows)
      return true
    },
    [allColumns, cloneRows, commitWithHistory, rows],
  )

  const handlePaste = useCallback(
    (target: Item, values: readonly (readonly string[])[]) => {
      const result = applySheetPaste({
        templateColumns,
        customColumns,
        rows,
        target,
        values,
      })
      commitWithHistory(result.rows, result.customColumns)
      const hints: string[] = []
      if (result.addedColumns.length > 0) {
        hints.push(`自动新增 ${result.addedColumns.length} 个自定义字段承接超宽列`)
      }
      if (result.addedRowCount > 0) {
        hints.push(`自动追加 ${result.addedRowCount} 行`)
      }
      if (hints.length > 0) {
        toast.success(`粘贴完成：${hints.join("，")}`)
      }
      return false
    },
    [commitWithHistory, customColumns, rows, templateColumns],
  )

  const handleDelete = useCallback(
    (selection: GridSelection) => {
      const coords = new Set<string>()
      const collectRect = (rect: Rectangle) => {
        for (let c = rect.x; c < rect.x + rect.width; c++) {
          for (let r = rect.y; r < rect.y + rect.height; r++) {
            coords.add(`${c}:${r}`)
          }
        }
      }
      if (selection.current) {
        collectRect(selection.current.range)
        for (const extra of selection.current.rangeStack) collectRect(extra)
      }
      for (const r of selection.rows) {
        for (let c = 0; c < allColumns.length; c++) coords.add(`${c}:${r}`)
      }
      for (const c of selection.columns) {
        for (let r = 0; r < rows.length; r++) coords.add(`${c}:${r}`)
      }
      if (coords.size === 0) return false

      const nextRows = cloneRows(rows)
      let changed = false
      for (const key of coords) {
        const [cStr, rStr] = key.split(":")
        const col = allColumns[Number(cStr)]
        const row = nextRows[Number(rStr)]
        if (col && row && (row.values[col.header] ?? "") !== "") {
          row.values[col.header] = ""
          changed = true
        }
      }
      if (changed) commitWithHistory(nextRows)
      return false
    },
    [allColumns, cloneRows, commitWithHistory, rows],
  )

  const appendEmptyRows = useCallback(
    (count: number) => {
      const seed = Math.max(Date.now(), ...rows.map((r) => r.key + 1), 1)
      const appended: EditableRow[] = Array.from({ length: count }, (_, idx) => ({
        key: seed + idx,
        values: {},
      }))
      commitWithHistory([...cloneRows(rows), ...appended])
    },
    [cloneRows, commitWithHistory, rows],
  )

  const deleteSelectedRows = useCallback(() => {
    const toRemove = new Set<number>(gridSelection.rows.toArray())
    if (toRemove.size === 0 && gridSelection.current) {
      const { y, height: h } = gridSelection.current.range
      for (let r = y; r < y + h; r++) toRemove.add(r)
    }
    if (toRemove.size === 0) {
      toast.info("请先选中要删除的行")
      return
    }
    const remaining = rows.filter((_, idx) => !toRemove.has(idx))
    const nextRows = remaining.length > 0 ? cloneRows(remaining) : [{ key: Date.now(), values: {} }]
    commitWithHistory(nextRows)
    setGridSelection(EMPTY_SELECTION)
  }, [cloneRows, commitWithHistory, gridSelection, rows])

  const handleAddCustomColumn = useCallback(
    (rawName: string, dataType: "TEXT" | "NUMBER") => {
      const used = new Set(allColumns.map((c) => c.header))
      const header = nextUniqueColumnName(rawName || "辅助列", used)
      const nextCol: SheetColumn = {
        order: allColumns.length + 1,
        header,
        required: false,
        dataType,
        example: "",
        dataSource: null,
        enumValues: null,
        kind: "custom",
      }
      commitWithHistory(cloneRows(rows), [...customColumns, nextCol])
      setAddOpen(false)
      setNewColName("")
      toast.success(`已添加自定义字段「${header}」（仅前端保留，提交导入时自动剥离）`)
    },
    [allColumns, cloneRows, commitWithHistory, customColumns, rows],
  )

  const handleRenameCustomColumn = useCallback(
    (colIndex: number, rawName: string) => {
      const col = allColumns[colIndex]
      const trimmed = rawName.trim()
      if (!col || col.kind !== "custom" || !trimmed || trimmed === col.header) return
      const used = new Set(allColumns.filter((_, i) => i !== colIndex).map((c) => c.header))
      const nextName = nextUniqueColumnName(trimmed, used)
      const oldName = col.header
      const customIdx = colIndex - templateColumns.length
      const nextCustomCols = customColumns.map((c, idx) =>
        idx === customIdx ? { ...c, header: nextName } : c,
      )
      const nextRows = cloneRows(rows).map((r) => {
        const val = r.values[oldName]
        if (val !== undefined) {
          r.values[nextName] = val
          delete r.values[oldName]
        }
        return r
      })
      commitWithHistory(nextRows, nextCustomCols)
      setHeaderMenu(null)
    },
    [allColumns, cloneRows, commitWithHistory, customColumns, rows, templateColumns.length],
  )

  const handleMapCustomColumnToApi = useCallback(
    (colIndex: number, targetApiHeader: string) => {
      const col = allColumns[colIndex]
      if (!col || col.kind !== "custom" || !targetApiHeader) return
      const customIdx = colIndex - templateColumns.length
      const nextRows = cloneRows(rows).map((r) => {
        r.values[targetApiHeader] = r.values[col.header] ?? ""
        delete r.values[col.header]
        return r
      })
      const nextCustomCols = customColumns.filter((_, idx) => idx !== customIdx)
      commitWithHistory(nextRows, nextCustomCols)
      setHeaderMenu(null)
      toast.success(`已将「${col.header}」列数据填入接口字段「${targetApiHeader}」`)
    },
    [allColumns, cloneRows, commitWithHistory, customColumns, rows, templateColumns.length],
  )

  const handleDeleteCustomColumn = useCallback(
    (colIndex: number) => {
      const col = allColumns[colIndex]
      if (!col || col.kind !== "custom") return
      const customIdx = colIndex - templateColumns.length
      const nextCustomCols = customColumns.filter((_, idx) => idx !== customIdx)
      const nextRows = cloneRows(rows).map((r) => {
        delete r.values[col.header]
        return r
      })
      commitWithHistory(nextRows, nextCustomCols)
      setHeaderMenu(null)
      toast.success(`已删除自定义字段「${col.header}」`)
    },
    [allColumns, cloneRows, commitWithHistory, customColumns, rows, templateColumns.length],
  )

  // 选区实时数值汇总（框选超过 1 格时展示合计与均值）
  const selectionSummary = useMemo(() => {
    const range = gridSelection.current?.range
    if (!range || range.width * range.height <= 1) return null
    const nums: number[] = []
    for (let c = range.x; c < range.x + range.width; c++) {
      const col = allColumns[c]
      if (!col) continue
      for (let r = range.y; r < range.y + range.height; r++) {
        const raw = (rows[r]?.values[col.header] ?? "").trim()
        if (!raw) continue
        const n = Number(raw)
        if (Number.isFinite(n)) nums.push(n)
      }
    }
    const count = range.width * range.height
    if (nums.length === 0) return { count, sum: null as number | null, avg: null as number | null }
    const sum = nums.reduce((acc, v) => acc + v, 0)
    return { count, sum, avg: sum / nums.length }
  }, [allColumns, gridSelection.current, rows])

  const activeMenuColumn = headerMenu ? allColumns[headerMenu.colIndex] : undefined

  return (
    <div
      className="space-y-2"
      onKeyDown={(e) => {
        const target = e.target as HTMLElement | null
        if (
          target &&
          (["INPUT", "TEXTAREA", "SELECT"].includes(target.tagName) || target.isContentEditable)
        ) {
          return
        }
        const mod = e.metaKey || e.ctrlKey
        if (!mod) return
        const key = e.key.toLowerCase()
        if (key === "z") {
          e.preventDefault()
          if (e.shiftKey) handleRedo()
          else handleUndo()
        } else if (key === "y") {
          e.preventDefault()
          handleRedo()
        }
      }}
    >
      {/* 顶部表格工具条 */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <Button type="button" variant="outline" size="sm" onClick={() => appendEmptyRows(1)}>
            <PlusIcon className="size-3.5" /> 加一行
          </Button>
          <Button type="button" variant="outline" size="sm" onClick={() => appendEmptyRows(10)}>
            <PlusIcon className="size-3.5" /> 加 10 行
          </Button>
          <Button type="button" variant="outline" size="sm" onClick={deleteSelectedRows}>
            <Trash2Icon className="size-3.5" /> 删选中行
          </Button>

          <Popover open={addOpen} onOpenChange={setAddOpen}>
            <PopoverTrigger asChild>
              <Button type="button" variant="outline" size="sm">
                <Columns3Icon className="size-3.5" /> 添加自定义字段
              </Button>
            </PopoverTrigger>
            <PopoverContent align="start" className="w-72 space-y-2.5 p-3">
              <div className="space-y-1">
                <p className="text-xs font-medium">添加自定义字段（仅前端辅助）</p>
                <p className="text-muted-foreground text-xs">
                  供记账/算价/备注使用，提交导入时自动剥离。
                </p>
              </div>
              <Input
                value={newColName}
                onChange={(e) => setNewColName(e.target.value)}
                placeholder="输入字段名（如 进货成本 / 备注）"
                className="h-8 text-xs"
                onKeyDown={(e) => {
                  if (e.key === "Enter") {
                    e.preventDefault()
                    handleAddCustomColumn(newColName, newColType)
                  }
                }}
              />
              <div className="flex flex-wrap gap-1">
                {[
                  { label: "备注", type: "TEXT" as const },
                  { label: "成本参考", type: "NUMBER" as const },
                  { label: "原厂编码", type: "TEXT" as const },
                ].map((preset) => (
                  <button
                    key={preset.label}
                    type="button"
                    className="border-border bg-secondary hover:bg-accent rounded border px-2 py-0.5 text-xs"
                    onClick={() => {
                      setNewColName(preset.label)
                      setNewColType(preset.type)
                    }}
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
              <div className="flex items-center justify-between gap-2">
                <select
                  value={newColType}
                  onChange={(e) => setNewColType(e.target.value as "TEXT" | "NUMBER")}
                  className="border-input bg-background h-8 rounded-md border px-2 text-xs"
                >
                  <option value="TEXT">文本列</option>
                  <option value="NUMBER">数字列</option>
                </select>
                <Button
                  type="button"
                  size="sm"
                  onClick={() => handleAddCustomColumn(newColName, newColType)}
                >
                  确认添加
                </Button>
              </div>
            </PopoverContent>
          </Popover>

          <label className="border-border bg-background inline-flex cursor-pointer items-center gap-1.5 rounded-md border px-2.5 py-1.5 text-xs">
            <input
              type="checkbox"
              checked={freezeFirstCol}
              onChange={(e) => setFreezeFirstCol(e.target.checked)}
              className="accent-primary"
            />
            <LockIcon className="text-muted-foreground size-3" />
            冻结首列
          </label>
        </div>

        <div className="flex items-center gap-1.5">
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={history.past.length === 0}
            onClick={handleUndo}
            title="撤销 (Ctrl+Z)"
          >
            <Undo2Icon className="size-3.5" /> 撤销
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={history.future.length === 0}
            onClick={handleRedo}
            title="重做 (Ctrl+Y)"
          >
            <Redo2Icon className="size-3.5" /> 重做
          </Button>
        </div>
      </div>

      {/* Canvas 主体容器 */}
      <div
        ref={wrapperRef}
        className="relative overflow-hidden rounded-md border border-[#e4e6ea] bg-white"
        style={{ height }}
      >
        <DataEditor
          width={containerWidth}
          height={height}
          theme={GLIDE_THEME}
          columns={gridColumns}
          rows={rows.length}
          rowMarkers="both"
          freezeColumns={freezeFirstCol && gridColumns.length > 0 ? 1 : 0}
          getCellContent={getCellContent}
          customRenderers={[datasourceCellRenderer]}
          gridSelection={gridSelection}
          onGridSelectionChange={setGridSelection}
          getCellsForSelection={true}
          fillHandle={true}
          allowedFillDirections="any"
          onCellsEdited={handleCellsEdited}
          onPaste={handlePaste}
          onDelete={handleDelete}
          onColumnResize={(col, newSize) => {
            const key = col.id ?? col.title
            setColWidths((prev) => ({ ...prev, [key]: Math.max(80, Math.min(420, newSize)) }))
          }}
          onHeaderMenuClick={(colIndex, bounds) => {
            const col = allColumns[colIndex]
            if (!col || col.kind !== "custom") return
            setRenameValue(col.header)
            setHeaderMenu({ colIndex, bounds })
          }}
          trailingRowOptions={{
            hint: "点击新增一行…",
            sticky: false,
            tint: true,
          }}
          onRowAppended={() => appendEmptyRows(1)}
          rightElementProps={{ sticky: false }}
          rightElement={
            <div className="bg-muted/30 flex h-full items-start border-l border-[#e4e6ea] p-1.5">
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="h-7 whitespace-nowrap text-xs"
                onClick={() => setAddOpen(true)}
              >
                <PlusIcon className="size-3.5" /> 添加字段
              </Button>
            </div>
          }
          portalElementRef={portalRef as React.RefObject<HTMLElement>}
        />
        {/* 置于当前组件树（DialogContent）内且 fixed 贴合视口 (0,0)，防止 Radix FocusScope 拦截输入 */}
        <div ref={portalRef} className="fixed top-0 left-0 z-[9999]" />
      </div>

      {/* 自定义列表头操作菜单浮层 */}
      {headerMenu && activeMenuColumn?.kind === "custom" ? (
        <div
          data-glide-header-menu="true"
          className="bg-popover text-popover-foreground border-border fixed z-[9998] w-72 space-y-2.5 rounded-lg border p-3 shadow-xl"
          style={{
            left: Math.min(
              typeof window !== "undefined" ? window.innerWidth - 300 : headerMenu.bounds.x,
              Math.max(8, headerMenu.bounds.x),
            ),
            top: headerMenu.bounds.y + headerMenu.bounds.height + 4,
          }}
        >
          <div className="flex items-center justify-between border-b pb-1.5">
            <span className="text-xs font-semibold">自定义列 · {activeMenuColumn.header}</span>
            <button
              type="button"
              onClick={() => setHeaderMenu(null)}
              className="text-muted-foreground hover:text-foreground text-xs"
            >
              关闭
            </button>
          </div>
          <div className="flex gap-1.5">
            <Input
              value={renameValue}
              onChange={(e) => setRenameValue(e.target.value)}
              className="h-8 text-xs"
              placeholder="输入新列名"
              onKeyDown={(e) => {
                if (e.key === "Enter") {
                  e.preventDefault()
                  handleRenameCustomColumn(headerMenu.colIndex, renameValue)
                }
              }}
            />
            <Button
              type="button"
              size="sm"
              onClick={() => handleRenameCustomColumn(headerMenu.colIndex, renameValue)}
            >
              改名
            </Button>
          </div>
          <div className="space-y-1">
            <label
              htmlFor="glide-map-custom-to-api"
              className="text-muted-foreground flex items-center gap-1 text-xs"
            >
              <ArrowRightLeftIcon className="size-3" /> 将整列数据映射到接口字段
            </label>
            <select
              id="glide-map-custom-to-api"
              defaultValue=""
              onChange={(e) => handleMapCustomColumnToApi(headerMenu.colIndex, e.target.value)}
              className="border-input bg-background h-8 w-full rounded-md border px-2 text-xs"
            >
              <option value="">选择目标接口列…</option>
              {templateColumns.map((tc) => (
                <option key={tc.header} value={tc.header}>
                  {tc.header}
                  {tc.required ? " *" : ""}
                </option>
              ))}
            </select>
          </div>
          <div className="flex items-center justify-between border-t pt-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => {
                const customIdx = headerMenu.colIndex - templateColumns.length
                const nextType = activeMenuColumn.dataType === "NUMBER" ? "TEXT" : "NUMBER"
                const nextCols = customColumns.map((c, i) =>
                  i === customIdx ? { ...c, dataType: nextType as "TEXT" | "NUMBER" } : c,
                )
                commitWithHistory(cloneRows(rows), nextCols)
                setHeaderMenu(null)
              }}
            >
              切换为{activeMenuColumn.dataType === "NUMBER" ? "文本" : "数字"}
            </Button>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="text-destructive hover:text-destructive"
              onClick={() => handleDeleteCustomColumn(headerMenu.colIndex)}
            >
              <Trash2Icon className="size-3.5" /> 删除列
            </Button>
          </div>
        </div>
      ) : null}

      {/* 底部实时汇总与校验状态栏 */}
      <div className="bg-muted/40 text-muted-foreground flex flex-wrap items-center justify-between gap-2 rounded-md border px-3 py-1.5 text-xs">
        <div className="flex flex-wrap items-center gap-3">
          <span>
            共 <strong className="text-foreground">{rows.length}</strong> 行 · 有效数据{" "}
            <strong className="text-foreground">{validationStats.filledRowCount}</strong> 行
          </span>
          <span>
            接口列 <strong className="text-foreground">{templateColumns.length}</strong>
            {customColumns.length > 0 ? (
              <>
                {" "}
                · 自定义辅助列 <strong className="text-primary">{customColumns.length}</strong>
                （提交时自动剥离）
              </>
            ) : null}
          </span>
          {validationStats.invalidCellCount > 0 ? (
            <span className="text-destructive font-medium">
              待修正单元格 {validationStats.invalidCellCount} 处（红底/三角标）
            </span>
          ) : null}
        </div>
        {selectionSummary ? (
          <div className="text-foreground flex items-center gap-3 font-mono">
            <span>选中 {selectionSummary.count} 格</span>
            {selectionSummary.sum != null && selectionSummary.avg != null ? (
              <>
                <span>合计 {selectionSummary.sum.toFixed(2)}</span>
                <span>均值 {selectionSummary.avg.toFixed(2)}</span>
              </>
            ) : null}
          </div>
        ) : (
          <span>支持鼠标框选、右下角拖拽填充、Ctrl+C/V 智能扩列粘贴</span>
        )}
      </div>
    </div>
  )
}
