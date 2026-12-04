import { defineConfig, devices } from "@playwright/test";

/**
 * 핵심 흐름 E2E: 시세 보기 · 그때라면 · 비교 · 대출 계산.
 * 실제 API(실거래 DB)를 대상으로 돈다. 기본 주소는 로컬 개발 서버, E2E_BASE_URL 로 배포 주소에도 돌릴 수 있다.
 */
export default defineConfig({
  testDir: "./e2e",
  timeout: 60_000,
  expect: { timeout: 15_000 },
  fullyParallel: false,
  retries: 1,
  reporter: [["list"]],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? "http://localhost:3100",
    channel: process.env.E2E_CHANNEL ?? "chrome",
    ...devices["iPhone 13"],
    defaultBrowserType: "chromium",
    locale: "ko-KR",
    timezoneId: "Asia/Seoul",
  },
});
