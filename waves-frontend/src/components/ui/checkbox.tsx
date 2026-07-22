import { cn } from "@/lib/utils"
import { Indicator as CheckboxIndicator, Checkbox as CheckboxRoot } from "@radix-ui/react-checkbox"
import { CheckIcon } from "lucide-react"
import type { ComponentPropsWithoutRef, ElementRef } from "react"
import { forwardRef } from "react"

const Checkbox = forwardRef<
  ElementRef<typeof CheckboxRoot>,
  ComponentPropsWithoutRef<typeof CheckboxRoot>
>(({ className, ...props }, ref) => (
  <CheckboxRoot
    ref={ref}
    className={cn(
      "peer border-input data-[state=checked]:bg-primary data-[state=checked]:text-primary-foreground size-4 shrink-0 rounded-[4px] border shadow-sm focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50",
      className,
    )}
    {...props}
  >
    <CheckboxIndicator className="flex items-center justify-center text-current">
      <CheckIcon className="size-3.5" />
    </CheckboxIndicator>
  </CheckboxRoot>
))
Checkbox.displayName = "Checkbox"

export { Checkbox }
