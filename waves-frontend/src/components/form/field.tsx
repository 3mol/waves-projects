import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { cn } from "@/lib/utils"

interface FieldProps {
  id: string
  label: string
  value: string | number
  onChange: (value: string) => void
  onBlur?: () => void
  error?: string
  type?: "text" | "number" | "password" | "email" | "tel" | "url"
  required?: boolean
  placeholder?: string
  disabled?: boolean
  step?: string
  min?: string | number
  className?: string
}

export function Field({
  id,
  label,
  value,
  onChange,
  onBlur,
  error,
  type = "text",
  required,
  placeholder,
  disabled,
  step,
  min,
  className,
}: FieldProps) {
  return (
    <div className={cn("space-y-1.5", className)}>
      <Label htmlFor={id}>
        {label}
        {required && <span className="text-destructive ml-0.5">*</span>}
      </Label>
      <Input
        id={id}
        type={type}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onBlur={onBlur}
        placeholder={placeholder}
        disabled={disabled}
        step={step}
        min={min}
        aria-invalid={error ? true : undefined}
      />
      {error && <p className="text-destructive text-xs">{error}</p>}
    </div>
  )
}
