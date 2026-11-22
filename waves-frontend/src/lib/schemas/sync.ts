import { z } from "zod"
import { SalesPlatformSchema } from "./common"

export type SalesPlatform = z.infer<typeof SalesPlatformSchema>

export const SYNC_PLATFORMS = SalesPlatformSchema.options

export const SyncSnapshotSchema = z
  .object({
    lastTickAt: z.string(),
    pulled: z.number(),
    published: z.number(),
    failed: z.number(),
    elapsedMs: z.number(),
  })
  .strict()
export type SyncSnapshot = z.infer<typeof SyncSnapshotSchema>

export const SyncStatusMapSchema = z
  .object({
    AMAZON: SyncSnapshotSchema,
    SHOPIFY: SyncSnapshotSchema,
    EBAY: SyncSnapshotSchema,
    WALMART: SyncSnapshotSchema,
    INDEPENDENT: SyncSnapshotSchema,
  })
  .partial()
  .strict()
export type SyncStatusMap = z.infer<typeof SyncStatusMapSchema>
