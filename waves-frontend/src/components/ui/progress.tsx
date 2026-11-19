import { cn } from "@/lib/utils"
import type * as React from "react"

/** 自绘进度条（不引 Radix progress）：轨道 + 按百分比填充。 */

type ProgressProps = React.ComponentProps<"div"> & {
  /** 进度百分比 0-100；缺省视为 0。 */
  value?: number
}

function Progress({ className, value, ...props }: ProgressProps) {
  const clamped = Math.min(100, Math.max(0, value ?? 0))
  return (
    // 进度条是纯展示元素（无交互、无需键盘导航），故不设 tabIndex
    // biome-ignore lint/a11y/useFocusableInteractive: progressbar 仅作展示，无可交互行为
    <div
      role="progressbar"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={clamped}
      className={cn("bg-primary/20 relative h-2 w-full overflow-hidden rounded-full", className)}
      {...props}
    >
      <div
        className="bg-primary h-full rounded-full transition-[width] duration-300"
        style={{ width: `${clamped}%` }}
      />
    </div>
  )
}

export { Progress }
