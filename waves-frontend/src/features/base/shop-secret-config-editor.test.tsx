// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from "@testing-library/react"
import { useState } from "react"
import { afterEach, describe, expect, it } from "vitest"
import {
  type SecretEditorState,
  ShopSecretConfigEditor,
  buildSecretConfigPayload,
  createEmptySecretEditorState,
  parseSecretJsonInput,
  resetStateForPlatform,
} from "./shop-secret-config-editor"

afterEach(() => {
  cleanup()
})

function ControlledEditor({
  salesPlatform,
  initial,
  existingSecret,
}: {
  salesPlatform: "INDEPENDENT" | "AMAZON" | "SHOPIFY" | "EBAY" | "WALMART"
  initial?: Parameters<typeof createEmptySecretEditorState>[1]
  existingSecret?: Parameters<typeof createEmptySecretEditorState>[1] extends infer _T
    ? NonNullable<Parameters<typeof createEmptySecretEditorState>[1]>["secret"]
    : never
}) {
  const [state, setState] = useState<SecretEditorState>(() =>
    createEmptySecretEditorState(salesPlatform, initial),
  )
  return (
    <div>
      <ShopSecretConfigEditor
        salesPlatform={salesPlatform}
        value={state}
        onChange={setState}
        existingSecret={existingSecret}
      />
      <pre data-testid="payload-preview">
        {JSON.stringify(buildSecretConfigPayload(state, salesPlatform))}
      </pre>
    </div>
  )
}

describe("ShopSecretConfigEditor", () => {
  it("Medusa 平台打开授权开关时自动选择 MEDUSA 且仅填写 Secret API Key 即可生成有效载荷", () => {
    render(<ControlledEditor salesPlatform="INDEPENDENT" />)

    fireEvent.click(screen.getByLabelText(/授权开关/))
    const keyInput = screen.getByLabelText(/Secret API Key/)
    fireEvent.change(keyInput, { target: { value: "sk_medusa_123456" } })

    const preview = JSON.parse(screen.getByTestId("payload-preview").textContent ?? "{}")
    expect(preview).toEqual({
      ok: true,
      config: {
        authorized: true,
        secret: {
          type: "MEDUSA",
          secretApiKey: "sk_medusa_123456",
          baseUrl: null,
        },
      },
    })
  })

  it("eBay 多字段多态表单与脱敏保活提示正确展示", () => {
    const existing = {
      type: "EBAY" as const,
      appId: "ebay-app-1",
      certId: "ce****12",
      devId: "dev-1",
      refreshToken: "rf****34",
    }
    render(
      <ControlledEditor
        salesPlatform="EBAY"
        initial={{ authorized: true, secret: existing }}
        existingSecret={existing}
      />,
    )

    expect((screen.getByLabelText(/App ID/) as HTMLInputElement).value).toBe("ebay-app-1")
    expect(screen.getAllByText(/当前已保存/)).toHaveLength(2)

    const preview = JSON.parse(screen.getByTestId("payload-preview").textContent ?? "{}")
    expect(preview).toEqual({
      ok: true,
      config: {
        authorized: true,
        secret: existing,
      },
    })
  })

  it("JSON 模式支持省略 type 自动补全并拦截非法 JSON 与多余字段", () => {
    expect(parseSecretJsonInput('{"secretApiKey":"sk_json_123"}', "MEDUSA")).toEqual({
      ok: true,
      secret: { type: "MEDUSA", secretApiKey: "sk_json_123" },
    })
    expect(parseSecretJsonInput("{bad-json", "MEDUSA").ok).toBe(false)
    expect(
      parseSecretJsonInput('{"type":"MEDUSA","secretApiKey":"sk","extra":1}', "MEDUSA").ok,
    ).toBe(false)

    render(<ControlledEditor salesPlatform="INDEPENDENT" />)
    fireEvent.click(screen.getByRole("button", { name: "JSON 模式" }))
    fireEvent.change(screen.getByLabelText(/Secret JSON/), {
      target: { value: '{"type":"MEDUSA","secretApiKey":"sk_from_json"}' },
    })
    const preview = JSON.parse(screen.getByTestId("payload-preview").textContent ?? "{}")
    expect(preview).toEqual({
      ok: true,
      config: {
        authorized: false,
        secret: { type: "MEDUSA", secretApiKey: "sk_from_json" },
      },
    })
  })

  it("切换销售平台时重置不兼容的凭证类型", () => {
    const medusaState = createEmptySecretEditorState("INDEPENDENT", {
      authorized: true,
      secret: { type: "MEDUSA", secretApiKey: "sk_1", baseUrl: null },
    })
    const resetToWalmart = resetStateForPlatform(medusaState, "WALMART")
    expect(resetToWalmart.secretType).toBe("WALMART")
    expect(resetToWalmart.walmartClientId).toBe("")
  })
})
