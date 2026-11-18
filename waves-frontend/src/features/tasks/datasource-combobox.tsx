import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover"
import { useDatasourceSearch } from "@/lib/queries/use-task"
import type { TemplateColumn } from "@/lib/schemas/task"
import { useEffect, useState } from "react"

/**
 * 数据源下拉搜索：DICT 列（有 dataSource path）输入关键字远程搜索；
 * enum 列直接本地过滤可选项。对应后端 GET /api/task/datasource?path=&keyword=。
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

  const isEnum = column.dataType === "DICT" && column.enumValues != null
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

  if (column.dataType !== "DICT") {
    return (
      <Input
        value={value}
        placeholder={placeholder ?? column.header}
        onChange={(e) => onChange(e.target.value)}
      />
    )
  }

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button variant="outline" className="w-full justify-between font-normal">
          {label}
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
                onChange(o.code)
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
