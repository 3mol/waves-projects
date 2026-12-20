import {
  type ActionLogEntry,
  ActionLogEntrySchema,
  type DemoConfig,
  DemoConfigSchema,
  type DemoReport,
  DemoReportSchema,
  type DemoStatus,
  DemoStatusSchema,
  type DocumentTimeline,
  DocumentTimelineSchema,
  type MockSyncPatchPayload,
  type MockSyncStatus,
  MockSyncStatusSchema,
  type RolePatchPayload,
  type RoleRuntimeStats,
  RoleRuntimeStatsSchema,
  type ScenarioSummary,
  ScenarioSummarySchema,
} from "@/lib/schemas/demo"
import { z } from "zod"
import { apiGet, apiPatch, apiPost } from "./client"

export function getDemoStatus(silent = false): Promise<DemoStatus> {
  return apiGet("/demo/status", DemoStatusSchema, silent ? { skipAuthRedirect: true } : undefined)
}

export function getDemoConfig(): Promise<DemoConfig> {
  return apiGet("/demo/config", DemoConfigSchema)
}

export function patchDemoGlobal(version: number, timeScale: number): Promise<DemoConfig> {
  return apiPatch("/demo/global", DemoConfigSchema, { version, timeScale })
}

export function patchDemoRole(role: string, payload: RolePatchPayload): Promise<DemoConfig> {
  return apiPatch(`/demo/roles/${encodeURIComponent(role)}`, DemoConfigSchema, payload)
}

export function getMockSyncStatus(): Promise<MockSyncStatus> {
  return apiGet("/demo/mock-sync", MockSyncStatusSchema)
}

export function patchMockSync(payload: MockSyncPatchPayload): Promise<MockSyncStatus> {
  return apiPatch("/demo/mock-sync", MockSyncStatusSchema, payload)
}

export function startDemo(): Promise<DemoStatus> {
  return apiPost("/demo/start", DemoStatusSchema)
}

export function pauseDemo(): Promise<DemoStatus> {
  return apiPost("/demo/pause", DemoStatusSchema)
}

export function listDemoRoles(): Promise<RoleRuntimeStats[]> {
  return apiGet("/demo/roles", z.array(RoleRuntimeStatsSchema))
}

export function listDemoScenarios(): Promise<ScenarioSummary[]> {
  return apiGet("/demo/scenarios", z.array(ScenarioSummarySchema))
}

export function applyDemoScenario(name: string): Promise<DemoConfig> {
  return apiPost(`/demo/scenarios/${encodeURIComponent(name)}/apply`, DemoConfigSchema)
}

export function listRoleActions(role: string, limit = 50): Promise<ActionLogEntry[]> {
  return apiGet(
    `/demo/roles/${encodeURIComponent(role)}/actions?limit=${limit}`,
    z.array(ActionLogEntrySchema),
  )
}

export function getDocumentTimeline(code: string): Promise<DocumentTimeline | null> {
  return apiGet(
    `/demo/docs/${encodeURIComponent(code)}/timeline`,
    DocumentTimelineSchema.nullable(),
  )
}

export function getDemoReport(): Promise<DemoReport> {
  return apiGet("/demo/report", DemoReportSchema)
}
