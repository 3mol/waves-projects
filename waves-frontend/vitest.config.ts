import path from "node:path"
import { defineConfig } from "vitest/config"

export default defineConfig({
  resolve: {
    alias: {
      "@": path.resolve(__dirname, "./src"),
    },
  },
  test: {
    // 纯逻辑测试（schema 解析 / API client 解包），无需 DOM；
    // 未来组件测试可在文件头加 `// @vitest-environment jsdom`
    environment: "node",
    include: ["src/**/*.test.{ts,tsx}"],
  },
})
