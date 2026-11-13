import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { Skeleton } from "@/components/ui/skeleton"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ApiError } from "@/lib/api/client"
import { handoverPackage, packPackage, weighPackage } from "@/lib/api/order"
import { useLogisticsChannelList } from "@/lib/queries/use-logistics"
import { usePackage } from "@/lib/queries/use-order"
import { PackageStatusLabels } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/orders/packages/$code")({
  component: PackageDetailPage,
})

function PackageDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePackage(code)
  const { content: channels } = useLogisticsChannelList()
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  const [weighOpen, setWeighOpen] = useState(false)
  const [weight, setWeight] = useState("")
  const [handoverOpen, setHandoverOpen] = useState(false)
  const [handover, setHandover] = useState({
    channelCode: "",
    destinationCountry: "",
    destinationZone: "",
  })

  const channelOptions: ComboboxOption[] = useMemo(
    () => (channels ?? []).map((c) => ({ value: c.code, label: c.name })),
    [channels],
  )

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["package"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  async function submitWeigh() {
    const w = Number(weight)
    if (!w || w <= 0) {
      toast.error("请输入有效重量")
      return
    }
    await run("称重", () => weighPackage(code, w))
    setWeighOpen(false)
    setWeight("")
  }

  async function submitHandover() {
    if (!handover.channelCode || !handover.destinationCountry || !handover.destinationZone) {
      toast.error("请填写完整交接信息")
      return
    }
    await run("交接", () => handoverPackage(code, handover))
    setHandoverOpen(false)
    setHandover({ channelCode: "", destinationCountry: "", destinationZone: "" })
  }

  if (isLoading) {
    return (
      <Card>
        <CardHeader>
          <Skeleton className="h-6 w-1/3" />
        </CardHeader>
        <CardContent>
          {Array.from({ length: 4 }).map((_, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架屏静态占位行，无稳定 id，索引作 key 安全
            <Skeleton key={i} className="mb-3 h-5 w-full" />
          ))}
        </CardContent>
      </Card>
    )
  }

  if (error || !data) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>包裹详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">加载失败：{error?.message ?? "未知错误"}</p>
        </CardContent>
      </Card>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/orders/packages">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.packageCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">履约单：{data.fulfillmentOrderCode}</span>
              <span className="font-mono">运单：{data.shipmentCode || "—"}</span>
              <StatusBadge value={data.status} labelMap={PackageStatusLabels} />
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {data.status === "CREATED" && (
              <>
                <Button size="sm" variant="outline" onClick={() => setWeighOpen(true)}>
                  称重
                </Button>
                <Button
                  size="sm"
                  disabled={pending !== null}
                  onClick={() => run("打包", () => packPackage(code))}
                >
                  {pending === "打包" ? "打包中…" : "打包"}
                </Button>
              </>
            )}
            {data.status === "PACKED" && (
              <Button size="sm" onClick={() => setHandoverOpen(true)}>
                交接
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">重量</dt>
            <dd>{data.weight != null ? formatMoney(data.weight) : "—"}</dd>
          </dl>

          <h3 className="mt-6 mb-2 font-medium">包裹明细（{data.items.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">数量</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map((it) => (
                <TableRow key={it.skuCode}>
                  <TableCell className="font-mono">{it.skuCode}</TableCell>
                  <TableCell className="text-right">{it.quantity}</TableCell>
                </TableRow>
              ))}
              {data.items.length === 0 && (
                <TableRow>
                  <TableCell colSpan={2} className="text-muted-foreground py-4 text-center">
                    暂无明细
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </CardContent>
      </Card>

      <Dialog open={weighOpen} onOpenChange={setWeighOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>包裹称重</DialogTitle>
            <DialogDescription>输入实际重量（kg）</DialogDescription>
          </DialogHeader>
          <Input
            type="number"
            min={0}
            step="0.01"
            placeholder="重量"
            value={weight}
            onChange={(e) => setWeight(e.target.value)}
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setWeighOpen(false)}>
              取消
            </Button>
            <Button onClick={submitWeigh} disabled={pending !== null}>
              {pending === "称重" ? "提交中…" : "确认"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={handoverOpen} onOpenChange={setHandoverOpen}>
        <DialogContent className="max-w-lg">
          <DialogHeader>
            <DialogTitle>物流交接</DialogTitle>
            <DialogDescription>选择物流渠道与目的地信息，确认后自动生成运单</DialogDescription>
          </DialogHeader>
          <div className="space-y-3">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">物流渠道 *</span>
              <Combobox
                options={channelOptions}
                value={handover.channelCode}
                onChange={(v) => setHandover((p) => ({ ...p, channelCode: v }))}
                placeholder="选择渠道"
                emptyText="无渠道（请先创建）"
              />
            </div>
            <Field
              id="destinationCountry"
              label="目的国"
              required
              value={handover.destinationCountry}
              onChange={(v) => setHandover((p) => ({ ...p, destinationCountry: v }))}
            />
            <Field
              id="destinationZone"
              label="目的区域"
              required
              value={handover.destinationZone}
              onChange={(v) => setHandover((p) => ({ ...p, destinationZone: v }))}
            />
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setHandoverOpen(false)}>
              取消
            </Button>
            <Button onClick={submitHandover} disabled={pending !== null}>
              {pending === "交接" ? "提交中…" : "确认交接"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
