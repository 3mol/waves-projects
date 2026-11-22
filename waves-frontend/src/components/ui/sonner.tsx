import { Toaster as SonnerToaster } from "sonner"

export function Toaster() {
  return (
    <SonnerToaster
      position="bottom-right"
      toastOptions={{
        classNames: {
          toast: "bg-background border-border text-foreground shadow-md",
          description: "text-muted-foreground",
        },
      }}
    />
  )
}
