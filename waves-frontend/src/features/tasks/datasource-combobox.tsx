import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover"
import { searchDatasource } from "@/lib/api/task"
import { useDatasourceSearch } from "@/lib/queries/use-task"
import type { TemplateColumn } from "@/lib/schemas/task"
import { useEffect, useState } from "react"

/**
 * 数据源下拉搜索：DICT 列（有 dataSource path）输入关键字远程搜索；
 * enum 列直接本地过滤可选项。对应后端 GET /api/task/datasource?path=&keyword=。
 *
 * 远程数据源列另做失焦精确校验：离开单元格时用完整值精确查询，
 * 结果中无 code 全等项则红框提示「不存在」——让拼错的编码在录入时当场暴露，
 * 而不是等预检查（预检查仍有兜底）。
 */
export function DatasourceCombobox({
  column,
  value,
  onChange,
  placeholder,
}: {
  column: TemplateColumn
  value: string
  onChange: (code: string) => void
  placeholder?: string
}) {
  const [open, setOpen] = useState(false)
  const [keyword, setKeyword] = useState("")
  const [notFound, setNotFound] = useState<string | null>(null)

  const isEnum = column.dataType === "DICT" && column.enumValues != null
  const hasRemoteSource = column.dataType === "DICT" && !isEnum && !!column.dataSource
  const remote = useDatasourceSearch(isEnum ? undefined : column, keyword)

  const options = isEnum
    ? (column.enumValues ?? []).filter(
        (o) =>
          o.code.toLowerCase().includes(keyword.toLowerCase()) ||
          o.name.toLowerCase().includes(keyword.toLowerCase()),
      )
    : (remote.data ?? [])

  const selected = options.find((o) => o.code === value)
  const label = selected
    ? `${selected.code}（${selected.name}）`
    : value || (placeholder ?? `选择${column.header}`)

  useEffect(() => {
    if (open) setKeyword("")
  }, [open])

  function handleChange(code: string) {
    setNotFound(null) // 值变化后旧校验结论作废
    onChange(code)
  }

  /** 失焦精确校验：明确「无匹配」才标红；查询失败（网络错等）不打扰录入。 */
  async function verifyOnBlur() {
    if (!hasRemoteSource || !value.trim() || open) return
    try {
      const hits = await searchDatasource(column.dataSource as string, value.trim())
      setNotFound(hits.some((o) => o.code === value.trim()) ? null : value.trim())
    } catch {
      setNotFound(null)
    }
  }

  if (column.dataType !== "DICT") {
    return (
      <Input
        value={value}
        placeholder={placeholder ?? column.header}
        onChange={(e) => handleChange(e.target.value)}
      />
    )
  }

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button
          variant="outline"
          className={notFound ? "border-destructive w-full justify-between font-normal" : "w-full justify-between font-normal"}
          title={notFound ? `不存在: ${notFound}（可重新选择或确认后创建）` : undefined}
          onBlur={verifyOnBlur}
        >
          {notFound != null && value === notFound ? (
            <span className="text-destructive">{label}</span>
          ) : (
            label
          )}
        </Button>
      </PopoverTrigger>
      <PopoverContent className="w-72 p-2" align="start">
        <Input
          value={keyword}
          onChange={(e) => setKeyword(e.target.value)}
          placeholder="输入关键字搜索…"
          className="mb-2 h-8"
        />
        <div className="max-h-56 overflow-y-auto">
          {!isEnum && remote.isLoading ? (
            <div className="p-1 text-sm text-muted-foreground">搜索中…</div>
          ) : null}
          {options.length === 0 && (isEnum || !remote.isLoading) ? (
            <div className="p-1 text-sm text-muted-foreground">无匹配选项</div>
          ) : null}
          {options.map((o) => (
            <button
              type="button"
              key={o.code}
              onClick={() => {
                handleChange(o.code)
                setOpen(false)
              }}
              className="flex w-full cursor-pointer items-center justify-between rounded px-2 py-1.5 text-sm hover:bg-accent"
            >
              <span className="font-mono">{o.code}</span>
              <span className="text-muted-foreground">{o.name}</span>
            </button>
          ))}
        </div>
      </PopoverContent>
    </Popover>
  )
}
