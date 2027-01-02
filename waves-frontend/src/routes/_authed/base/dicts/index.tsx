import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { AuditTimeCell, B2Badge, B2PageHeader } from "@/features/common/b2"
import { createDictItem, createDictType, updateDictItem, updateDictType } from "@/lib/api/base"
import { ApiError } from "@/lib/api/client"
import { useDictItems, useDictTypeList } from "@/lib/queries/use-base"
import type { DictItemResponse, DictTypeResponse } from "@/lib/schemas/base"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/base/dicts/")({
  component: DictManagementPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

const BUILTIN_LABELS: Record<string, string> = {
  BUILTIN: "内置",
}

function DictManagementPage() {
  const queryClient = useQueryClient()
  const [keyword, setKeyword] = useState("")
  const { content, total, isLoading, error } = useDictTypeList({ keyword })
  const types = content ?? []
  const [selectedCode, setSelectedCode] = useState<string | null>(null)

  const selectedType = types.find((t) => t.code === selectedCode) ?? types[0] ?? null
  const activeTypeCode = selectedType?.code ?? null
  const itemsQuery = useDictItems(activeTypeCode)

  const [typeDialogOpen, setTypeDialogOpen] = useState(false)
  const [editType, setEditType] = useState<DictTypeResponse | null>(null)

  const [itemDialogOpen, setItemDialogOpen] = useState(false)
  const [editItem, setEditItem] = useState<DictItemResponse | null>(null)

  function openCreateType() {
    setEditType(null)
    setTypeDialogOpen(true)
  }

  function openEditType(target: DictTypeResponse) {
    setEditType(target)
    setTypeDialogOpen(true)
  }

  function openCreateItem() {
    setEditItem(null)
    setItemDialogOpen(true)
  }

  function openEditItem(target: DictItemResponse) {
    setEditItem(target)
    setItemDialogOpen(true)
  }

  function refreshAll() {
    void queryClient.invalidateQueries({ queryKey: ["base-dict-types"] })
    if (activeTypeCode) {
      void queryClient.invalidateQueries({ queryKey: ["base-dict-items", activeTypeCode] })
      void queryClient.invalidateQueries({ queryKey: ["base-dict-options", activeTypeCode] })
    }
  }

  const errorMessage = error ? (error instanceof Error ? error.message : String(error)) : null

  return (
    <div className="space-y-4">
      <B2PageHeader
        title={`数据字典（${total}）`}
        actions={
          <PermissionGate permission="base:dict:write">
            <Button onClick={openCreateType}>新增字典类型</Button>
          </PermissionGate>
        }
      />

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
        <div className="space-y-3 rounded-lg border bg-card p-4 lg:col-span-5">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-sm font-semibold">字典类型</h2>
            <Input
              className="h-8 max-w-[200px]"
              placeholder="按编码或名称搜索"
              value={keyword}
              onChange={(e) => setKeyword(e.target.value)}
            />
          </div>

          {errorMessage && <p className="text-sm text-destructive">{errorMessage}</p>}
          {isLoading ? (
            <p className="text-sm text-muted-foreground">加载中...</p>
          ) : types.length === 0 ? (
            <p className="text-sm text-muted-foreground">暂无字典类型</p>
          ) : (
            <div className="divide-y rounded-md border">
              {types.map((t) => {
                const isSelected = t.code === activeTypeCode
                return (
                  <div
                    key={t.code}
                    className={`flex items-center justify-between gap-2 px-3 py-2.5 text-sm ${
                      isSelected ? "bg-muted/70" : "hover:bg-muted/30"
                    }`}
                  >
                    <button
                      type="button"
                      className="flex-1 text-left"
                      onClick={() => setSelectedCode(t.code)}
                    >
                      <div className="flex flex-wrap items-center gap-2 font-medium">
                        <span className="font-mono text-xs">{t.code}</span>
                        <span>{t.name}</span>
                        {t.builtIn && <B2Badge status="BUILTIN" labels={BUILTIN_LABELS} />}
                        <B2Badge
                          status={t.status === 1 ? "ENABLED" : "DISABLED"}
                          labels={STATUS_LABELS}
                        />
                      </div>
                      {t.description && (
                        <p className="mt-0.5 text-xs text-muted-foreground">{t.description}</p>
                      )}
                    </button>
                    <PermissionGate permission="base:dict:write">
                      <Button variant="ghost" size="sm" onClick={() => openEditType(t)}>
                        编辑
                      </Button>
                    </PermissionGate>
                  </div>
                )
              })}
            </div>
          )}
        </div>

        <div className="space-y-3 rounded-lg border bg-card p-4 lg:col-span-7">
          <div className="flex items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold">
                字典项{selectedType ? ` · ${selectedType.name} (${selectedType.code})` : ""}
              </h2>
              {selectedType && (
                <div className="text-muted-foreground mt-0.5 font-mono text-[11px]">
                  创建时间：{formatDateTime(selectedType.createdAt)} · 修改时间：
                  {formatDateTime(selectedType.updatedAt)}
                </div>
              )}
            </div>
            {activeTypeCode && (
              <PermissionGate permission="base:dict:write">
                <Button size="sm" onClick={openCreateItem}>
                  新增字典项
                </Button>
              </PermissionGate>
            )}
          </div>

          {!activeTypeCode ? (
            <p className="text-sm text-muted-foreground">请先从左侧选择一个字典类型</p>
          ) : itemsQuery.isLoading ? (
            <p className="text-sm text-muted-foreground">加载中...</p>
          ) : itemsQuery.error ? (
            <p className="text-sm text-destructive">{itemsQuery.error.message}</p>
          ) : (itemsQuery.data?.length ?? 0) === 0 ? (
            <p className="text-sm text-muted-foreground">当前字典类型暂无字典项</p>
          ) : (
            <div className="overflow-x-auto rounded-md border">
              <table className="w-full text-sm">
                <thead className="bg-muted/50 text-left text-xs text-muted-foreground">
                  <tr>
                    <th className="px-3 py-2">编码</th>
                    <th className="px-3 py-2">展示名称</th>
                    <th className="px-3 py-2">排序</th>
                    <th className="px-3 py-2">状态</th>
                    <th className="px-3 py-2">时间</th>
                    <th className="px-3 py-2 text-right">操作</th>
                  </tr>
                </thead>
                <tbody className="divide-y">
                  {itemsQuery.data?.map((item) => (
                    <tr key={item.itemCode}>
                      <td className="px-3 py-2 font-mono text-xs">{item.itemCode}</td>
                      <td className="px-3 py-2">{item.itemLabel}</td>
                      <td className="px-3 py-2">{item.sortOrder}</td>
                      <td className="px-3 py-2">
                        <B2Badge
                          status={item.status === 1 ? "ENABLED" : "DISABLED"}
                          labels={STATUS_LABELS}
                        />
                      </td>
                      <td className="px-3 py-2">
                        <AuditTimeCell createdAt={item.createdAt} updatedAt={item.updatedAt} />
                      </td>
                      <td className="px-3 py-2 text-right">
                        <PermissionGate permission="base:dict:write">
                          <Button variant="ghost" size="sm" onClick={() => openEditItem(item)}>
                            编辑
                          </Button>
                        </PermissionGate>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>

      <DictTypeDialog
        open={typeDialogOpen}
        onOpenChange={setTypeDialogOpen}
        initial={editType}
        onSaved={refreshAll}
      />

      {activeTypeCode && (
        <DictItemDialog
          open={itemDialogOpen}
          onOpenChange={setItemDialogOpen}
          typeCode={activeTypeCode}
          initial={editItem}
          onSaved={refreshAll}
        />
      )}
    </div>
  )
}

function DictTypeDialog({
  open,
  onOpenChange,
  initial,
  onSaved,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: DictTypeResponse | null
  onSaved: () => void
}) {
  const isEdit = initial !== null
  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [description, setDescription] = useState("")
  const [status, setStatus] = useState(1)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.code)
      setName(initial.name)
      setDescription(initial.description)
      setStatus(initial.status)
    } else {
      setCode("")
      setName("")
      setDescription("")
      setStatus(1)
    }
  }, [open, initial])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial) {
        await updateDictType(initial.code, { name, description, status })
        toast.success("字典类型已更新")
      } else {
        await createDictType({ code, name, description })
        toast.success("字典类型已创建")
      }
      onSaved()
      onOpenChange(false)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "保存失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{isEdit ? "编辑字典类型" : "新增字典类型"}</DialogTitle>
          <DialogDescription>字典类型编码创建后不可修改，自动转为大写</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="dict-type-code">字典编码 *</Label>
            <Input
              id="dict-type-code"
              value={code}
              onChange={(e) => setCode(e.target.value)}
              disabled={isEdit}
              placeholder="如 COUNTRY_CODE"
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="dict-type-name">字典名称 *</Label>
            <Input
              id="dict-type-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="dict-type-desc">描述</Label>
            <Input
              id="dict-type-desc"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
            />
          </div>
          {isEdit && !initial?.builtIn && (
            <div className="space-y-1">
              <Label htmlFor="dict-type-status">状态</Label>
              <select
                id="dict-type-status"
                className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                value={status}
                onChange={(e) => setStatus(Number(e.target.value))}
              >
                <option value={1}>启用</option>
                <option value={0}>停用</option>
              </select>
            </div>
          )}
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function DictItemDialog({
  open,
  onOpenChange,
  typeCode,
  initial,
  onSaved,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  typeCode: string
  initial: DictItemResponse | null
  onSaved: () => void
}) {
  const isEdit = initial !== null
  const [itemCode, setItemCode] = useState("")
  const [itemLabel, setItemLabel] = useState("")
  const [sortOrder, setSortOrder] = useState(0)
  const [status, setStatus] = useState(1)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setItemCode(initial.itemCode)
      setItemLabel(initial.itemLabel)
      setSortOrder(initial.sortOrder)
      setStatus(initial.status)
    } else {
      setItemCode("")
      setItemLabel("")
      setSortOrder(0)
      setStatus(1)
    }
  }, [open, initial])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial) {
        await updateDictItem(typeCode, initial.itemCode, { itemLabel, sortOrder, status })
        toast.success("字典项已更新")
      } else {
        await createDictItem(typeCode, { itemCode, itemLabel, sortOrder })
        toast.success("字典项已创建")
      }
      onSaved()
      onOpenChange(false)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "保存失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{isEdit ? "编辑字典项" : "新增字典项"}</DialogTitle>
          <DialogDescription>所属字典类型：{typeCode}</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="dict-item-code">字典项编码 *</Label>
            <Input
              id="dict-item-code"
              value={itemCode}
              onChange={(e) => setItemCode(e.target.value)}
              disabled={isEdit}
              placeholder="如 US"
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="dict-item-label">展示名称 *</Label>
            <Input
              id="dict-item-label"
              value={itemLabel}
              onChange={(e) => setItemLabel(e.target.value)}
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="dict-item-sort">排序权重</Label>
            <Input
              id="dict-item-sort"
              type="number"
              value={sortOrder}
              onChange={(e) => setSortOrder(Number(e.target.value))}
            />
          </div>
          {isEdit && (
            <div className="space-y-1">
              <Label htmlFor="dict-item-status">状态</Label>
              <select
                id="dict-item-status"
                className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                value={status}
                onChange={(e) => setStatus(Number(e.target.value))}
              >
                <option value={1}>启用</option>
                <option value={0}>停用</option>
              </select>
            </div>
          )}
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
