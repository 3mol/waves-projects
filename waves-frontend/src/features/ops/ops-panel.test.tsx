// @vitest-environment jsdom
import { DltDetailSheet } from "@/features/ops/dlt-detail-sheet"
import { IgnoreDltDialog } from "@/features/ops/ignore-dlt-dialog"
import type { DeadLetterRecord } from "@/lib/schemas/ops"
import { cleanup, fireEvent, render, screen } from "@testing-library/react"
import { afterEach, describe, expect, it, vi } from "vitest"

function makeDltRecord(overrides: Partial<DeadLetterRecord> = {}): DeadLetterRecord {
  return {
    id: 15,
    originalTopic: "PlatformOrderReceived",
    originalPartition: 0,
    originalOffset: 88,
    dltTopic: "PlatformOrderReceived-dlt",
    consumerGroup: "waves-order",
    eventId: "evt-15",
    eventKey: "PORD-15",
    eventType: "cc.miaooo.waves.common.event.PlatformOrderReceived",
    payloadJson: '{"orderCode":"PORD-15","total":99}',
    traceparent: "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
    exceptionClass: "cc.miaooo.waves.common.exception.BusinessException",
    exceptionMessage: "SKU 未上架",
    stacktrace: "at OrderConsumer.onMessage(OrderConsumer.kt:21)",
    status: "OPEN",
    replayCount: 0,
    replayedAt: null,
    resolutionNote: null,
    createdAt: "2026-11-28T03:00:00Z",
    updatedAt: "2026-11-28T03:00:00Z",
    ...overrides,
  }
}

describe("DLT ops components", () => {
  afterEach(() => {
    cleanup()
  })

  it("DltDetailSheet extracts traceId, pretty-prints JSON, and wires OPEN actions", () => {
    const onReplay = vi.fn()
    const onIgnore = vi.fn()
    const rec = makeDltRecord()

    render(
      <DltDetailSheet
        record={rec}
        open
        onOpenChange={() => {}}
        onReplay={onReplay}
        onIgnore={onIgnore}
      />,
    )

    expect(screen.getByText("4bf92f3577b34da6a3ce929d0e0e4736")).toBeDefined()
    expect(screen.getByText(/SKU 未上架/)).toBeDefined()

    const replayBtn = screen.getByRole("button", { name: "重放此死信" }) as HTMLButtonElement
    const ignoreBtn = screen.getByRole("button", { name: "标记忽略" }) as HTMLButtonElement
    expect(replayBtn.disabled).toBe(false)
    expect(ignoreBtn.disabled).toBe(false)

    fireEvent.click(replayBtn)
    fireEvent.click(ignoreBtn)
    expect(onReplay).toHaveBeenCalledWith(rec)
    expect(onIgnore).toHaveBeenCalledWith(rec)
  })

  it("DltDetailSheet flags poison-pill non-JSON payloads and disables actions when IGNORED", () => {
    const rec = makeDltRecord({
      status: "IGNORED",
      payloadJson: "{corrupted-bytes",
      resolutionNote: "人工确认作废",
    })

    render(
      <DltDetailSheet
        record={rec}
        open
        onOpenChange={() => {}}
        onReplay={() => {}}
        onIgnore={() => {}}
      />,
    )

    expect(screen.getByText("非 JSON 毒丸原始字节")).toBeDefined()
    expect(screen.getByText("{corrupted-bytes")).toBeDefined()
    expect(screen.getByText("人工确认作废")).toBeDefined()
    expect((screen.getByRole("button", { name: "重放此死信" }) as HTMLButtonElement).disabled).toBe(
      true,
    )
    expect((screen.getByRole("button", { name: "标记忽略" }) as HTMLButtonElement).disabled).toBe(
      true,
    )
  })

  it("IgnoreDltDialog submits trimmed note on confirm", () => {
    const onConfirm = vi.fn()
    const rec = makeDltRecord()

    render(<IgnoreDltDialog record={rec} open onOpenChange={() => {}} onConfirm={onConfirm} />)

    const textarea = screen.getByLabelText("处理备注（可选，最多 500 字）")
    fireEvent.change(textarea, { target: { value: "  重复测试消息已忽略  " } })
    fireEvent.click(screen.getByRole("button", { name: "确认忽略" }))
    expect(onConfirm).toHaveBeenCalledWith("重复测试消息已忽略")
  })
})
