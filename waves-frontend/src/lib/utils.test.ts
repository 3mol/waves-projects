import { cn, formatDate, formatDateTime, formatMoney } from "@/lib/utils"
import { describe, expect, it } from "vitest"

describe("cn 类名合并", () => {
  it("拼接多个类名并过滤假值", () => {
    expect(cn("a", false && "b", undefined, "c")).toBe("a c")
    expect(cn(null, undefined, false, 0, "")).toBe("")
  })

  it("tailwind 冲突类由后者覆盖", () => {
    expect(cn("px-2", "px-4")).toBe("px-4")
    expect(cn("text-sm", "p-2", "text-lg")).toBe("p-2 text-lg")
  })

  it("对象与数组形式的 ClassValue 同样支持", () => {
    expect(cn({ bold: true, hidden: false }, ["m-1", "m-2"])).toBe("bold m-2")
  })
})

describe("formatDateTime 时间戳格式化", () => {
  it("null / undefined / 空串统一显示占位符 —", () => {
    expect(formatDateTime(null)).toBe("—")
    expect(formatDateTime(undefined)).toBe("—")
    expect(formatDateTime("")).toBe("—")
  })

  it("非法日期字符串原样返回（不做吞错）", () => {
    expect(formatDateTime("not-a-date")).toBe("not-a-date")
  })

  it("合法 ISO 字符串格式化为 yyyy/MM/dd HH:mm（2 位补零）", () => {
    // ISO 串无时区后缀时按本地时区解析，断言不受运行环境时区影响
    expect(formatDateTime("2026-01-02T03:04:05")).toMatch(/^\d{4}\/\d{2}\/\d{2} \d{2}:\d{2}$/)
    expect(formatDateTime("2026-01-02T03:04:05")).toContain("01/02")
  })

  it("毫秒时间戳同样可格式化", () => {
    expect(formatDateTime(new Date("2026-01-02T03:04:05").getTime())).toMatch(
      /^\d{4}\/\d{2}\/\d{2} \d{2}:\d{2}$/,
    )
  })
})

describe("formatDate 日期格式化", () => {
  it("null / undefined 显示占位符 —", () => {
    expect(formatDate(null)).toBe("—")
    expect(formatDate(undefined)).toBe("—")
  })

  it("非法字符串原样返回", () => {
    expect(formatDate("whenever")).toBe("whenever")
  })

  it("合法 ISO 字符串格式化为本地日期", () => {
    expect(formatDate("2026-01-02T03:04:05")).toMatch(/^\d{4}\/\d{1,2}\/\d{1,2}$/)
  })
})

describe("formatMoney 金额格式化", () => {
  it("null / undefined 显示占位符 —", () => {
    expect(formatMoney(null)).toBe("—")
    expect(formatMoney(undefined)).toBe("—")
  })

  it("字符串数字（BigDecimal 契约）与 number 均按千分位 + 2 位小数输出", () => {
    expect(formatMoney("1234567.891")).toBe("1,234,567.89")
    expect(formatMoney(1234567.891)).toBe("1,234,567.89")
    expect(formatMoney(0.5)).toBe("0.50")
    expect(formatMoney(-42)).toBe("-42.00")
  })

  it("非有限数字（NaN / 非数字字符串）原样返回", () => {
    expect(formatMoney("N/A")).toBe("N/A")
    expect(formatMoney(Number.NaN)).toBe("NaN")
  })
})
