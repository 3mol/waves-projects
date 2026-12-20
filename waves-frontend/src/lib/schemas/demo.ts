import { z } from "zod"
import { SalesPlatformSchema } from "./common"
import { SyncSnapshotSchema } from "./sync"

export const DemoRunStateSchema = z.enum(["RUNNING", "PAUSED"])
export type DemoRunState = z.infer<typeof DemoRunStateSchema>

export const DemoStatusSchema = z
  .object({
    state: DemoRunStateSchema,
    runId: z.string(),
    scenario: z.string(),
    uptimeSeconds: z.number(),
    resetCommand: z.string(),
  })
  .strict()
export type DemoStatus = z.infer<typeof DemoStatusSchema>

export const ThinkTimeDistributionSchema = z.enum(["FIXED", "UNIFORM", "LOGNORMAL"])
export type ThinkTimeDistribution = z.infer<typeof ThinkTimeDistributionSchema>

export const ThinkTimeConfigSchema = z
  .object({
    distribution: ThinkTimeDistributionSchema,
    p50Ms: z.number(),
    p95Ms: z.number(),
  })
  .strict()
export type ThinkTimeConfig = z.infer<typeof ThinkTimeConfigSchema>

export const ShiftConfigSchema = z
  .object({
    enabled: z.boolean(),
    startHour: z.number(),
    endHour: z.number(),
    timezone: z.string(),
  })
  .strict()

export const GlobalConfigSchema = z
  .object({
    timeScale: z.number(),
  })
  .strict()

export const RoleConfigSchema = z
  .object({
    role: z.string(),
    displayName: z.string(),
    actor: z.string(),
    enabled: z.boolean(),
    thinkTime: ThinkTimeConfigSchema,
    capacity: z.number(),
    pollIntervalMs: z.number(),
    batchSize: z.number(),
    shift: ShiftConfigSchema,
    errorRate: z.number(),
    cancelRate: z.number(),
    duplicateSubmitRate: z.number(),
    claimEnabled: z.boolean(),
    extra: z.record(z.unknown()),
  })
  .strict()
export type RoleConfig = z.infer<typeof RoleConfigSchema>

export const DemoConfigSchema = z
  .object({
    version: z.number(),
    scenario: z.string(),
    global: GlobalConfigSchema,
    roles: z.array(RoleConfigSchema),
  })
  .strict()
export type DemoConfig = z.infer<typeof DemoConfigSchema>

export const RoleRuntimeStatsSchema = z
  .object({
    role: z.string(),
    displayName: z.string(),
    actor: z.string(),
    enabled: z.boolean(),
    inShift: z.boolean(),
    capacity: z.number(),
    activeWorkers: z.number(),
    backlog: z.number(),
    completed: z.number(),
    failed: z.number(),
    successRate: z.number(),
    avgThinkMs: z.number(),
    avgApiMs: z.number(),
  })
  .strict()
export type RoleRuntimeStats = z.infer<typeof RoleRuntimeStatsSchema>

export const ScenarioSummarySchema = z
  .object({
    name: z.string(),
    description: z.string(),
    active: z.boolean(),
    builtIn: z.boolean(),
  })
  .strict()
export type ScenarioSummary = z.infer<typeof ScenarioSummarySchema>

export const ExportScenarioYamlSchema = z
  .object({
    scenario: z.string(),
    fileName: z.string(),
    yaml: z.string(),
  })
  .strict()
export type ExportScenarioYaml = z.infer<typeof ExportScenarioYamlSchema>

export const MockSyncConfigSchema = z
  .object({
    enabled: z.boolean(),
    autoStart: z.boolean(),
    intervalMs: z.number(),
    initialDelayMs: z.number(),
    batchSize: z.number(),
    platforms: z.array(SalesPlatformSchema),
    defaultShopCode: z.string(),
    skuPool: z.array(z.string()),
    skuRefreshMs: z.number(),
    priceMin: z.number(),
    priceMax: z.number(),
    qtyMin: z.number(),
    qtyMax: z.number(),
    itemsPerOrderMin: z.number(),
    itemsPerOrderMax: z.number(),
    codePrefix: z.string(),
  })
  .strict()
export type MockSyncConfig = z.infer<typeof MockSyncConfigSchema>

export const MockSyncStatusSchema = z
  .object({
    available: z.boolean(),
    running: z.boolean(),
    config: MockSyncConfigSchema,
    stats: SyncSnapshotSchema.nullable(),
  })
  .strict()
export type MockSyncStatus = z.infer<typeof MockSyncStatusSchema>

export interface RolePatchPayload {
  version: number
  enabled?: boolean
  thinkTime?: ThinkTimeConfig
  capacity?: number
  pollIntervalMs?: number
  batchSize?: number
  errorRate?: number
  cancelRate?: number
  duplicateSubmitRate?: number
  claimEnabled?: boolean
}

export interface MockSyncPatchPayload {
  intervalMs?: number
  initialDelayMs?: number
  batchSize?: number
  platforms?: z.infer<typeof SalesPlatformSchema>[]
  defaultShopCode?: string
  skuPool?: string[]
  skuRefreshMs?: number
  priceMin?: number
  priceMax?: number
  qtyMin?: number
  qtyMax?: number
  itemsPerOrderMin?: number
  itemsPerOrderMax?: number
  codePrefix?: string
}

export const ActionLogEntrySchema = z
  .object({
    event: z.string(),
    timestamp: z.string(),
    runId: z.string(),
    scenario: z.string(),
    role: z.string(),
    actor: z.string(),
    worker: z.string(),
    action: z.string(),
    docType: z.string(),
    docCode: z.string(),
    refCodes: z.record(z.string()),
    fromStatus: z.string().nullable(),
    toStatus: z.string().nullable(),
    waitMs: z.number(),
    thinkMs: z.number(),
    apiMs: z.number(),
    result: z.string(),
    httpStatus: z.number().nullable(),
    errorCode: z.number().nullable(),
    errorMsg: z.string().nullable(),
    traceId: z.string().nullable(),
  })
  .strict()
export type ActionLogEntry = z.infer<typeof ActionLogEntrySchema>

export const TimelineStageSchema = z
  .object({
    timestamp: z.string(),
    stage: z.string(),
    kind: z.string(),
    role: z.string(),
    actor: z.string(),
    worker: z.string(),
    action: z.string(),
    thinkMs: z.number(),
    apiMs: z.number(),
    durationMs: z.number(),
    result: z.string(),
    errorCode: z.number().nullable(),
    errorMsg: z.string().nullable(),
    traceId: z.string().nullable(),
  })
  .strict()

export const DocumentTimelineSchema = z
  .object({
    docCode: z.string(),
    docType: z.string(),
    refCodes: z.record(z.string()),
    stages: z.array(TimelineStageSchema),
    currentStatus: z.string(),
    stuck: z.boolean(),
    lastUpdatedAt: z.string(),
  })
  .strict()
export type DocumentTimeline = z.infer<typeof DocumentTimelineSchema>

export const StuckDocumentSchema = z
  .object({
    docCode: z.string(),
    docType: z.string(),
    currentStatus: z.string(),
    expectedNextStage: z.string(),
    stuckSeconds: z.number(),
    lastTraceId: z.string().nullable(),
  })
  .strict()

export const InvariantViolationSchema = z
  .object({
    timestamp: z.string(),
    rule: z.string(),
    message: z.string(),
    details: z.record(z.unknown()),
  })
  .strict()

export const ErrorSummaryItemSchema = z
  .object({
    role: z.string(),
    errorCode: z.number().nullable(),
    errorMsg: z.string().nullable(),
    count: z.number(),
  })
  .strict()

export const DemoReportSchema = z
  .object({
    runId: z.string(),
    scenario: z.string(),
    generatedAt: z.string(),
    stuckDocuments: z.array(StuckDocumentSchema),
    invariantViolations: z.array(InvariantViolationSchema),
    dltOpenCount: z.number(),
    outboxDeadCount: z.number(),
    errorSummary: z.array(ErrorSummaryItemSchema),
  })
  .strict()
export type DemoReport = z.infer<typeof DemoReportSchema>
