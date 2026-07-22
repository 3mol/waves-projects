import { cn } from "@/lib/utils"
import {
  PopoverContent as PopoverContentPrimitive,
  Popover as PopoverPrimitive,
  PopoverTrigger as PopoverTriggerPrimitive,
} from "@radix-ui/react-popover"
import type { ComponentPropsWithoutRef, ElementRef } from "react"
import { forwardRef } from "react"

const Popover = PopoverPrimitive
const PopoverTrigger = PopoverTriggerPrimitive

const PopoverContent = forwardRef<
  ElementRef<typeof PopoverContentPrimitive>,
  ComponentPropsWithoutRef<typeof PopoverContentPrimitive>
>(({ className, align = "start", sideOffset = 4, ...props }, ref) => (
  <PopoverContentPrimitive
    ref={ref}
    align={align}
    sideOffset={sideOffset}
    className={cn(
      "bg-popover text-popover-foreground z-50 w-72 rounded-md border p-0 shadow-md outline-none",
      className,
    )}
    {...props}
  />
))
PopoverContent.displayName = "PopoverContent"

export { Popover, PopoverTrigger, PopoverContent }
