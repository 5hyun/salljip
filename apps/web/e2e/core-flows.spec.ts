import { expect, test } from "@playwright/test";

test.describe("시세 보기", () => {
  test("처음 화면 → 검색 → 단지 상세: 대표 가격·출처·거래 표·더보기", async ({ page }) => {
    await page.goto("/");
    // 팝업 없이 바로 검색과 버튼 두 개
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(page.getByRole("link", { name: /지금 시세 보기/ })).toBeVisible();
    await expect(page.getByRole("link", { name: /그때라면\?/ })).toBeVisible();

    await page.getByRole("combobox").fill("상계주공7");
    const option = page.getByRole("option").filter({ hasText: "상계주공7" }).first();
    await expect(option).toBeVisible();
    await option.click();
    await page.waitForURL(/\/complex\//);

    await expect(page.getByRole("heading", { level: 1 })).toContainText("상계주공7");
    const price = page.getByLabel("대표 가격");
    await expect(price).toContainText("최근 매매 거래");
    await expect(price).toContainText(/\d+억/);
    await expect(price).toContainText("출처: 국토교통부");

    // 거래 표: 처음 10건, 더보기로 20건 더 (무한스크롤 없음)
    const rows = page.locator("table.trade-tbl tbody tr");
    await expect(rows).toHaveCount(10);
    await expect(page.getByText(/전체 [\d,]+건 중 10건/)).toBeVisible();
    await page.getByRole("button", { name: /더보기 \(20건\)/ }).click();
    await expect(rows).toHaveCount(30);
    await expect(page.getByText(/전체 [\d,]+건 중 30건/)).toBeVisible();
  });

  test("지도: 목록은 ㎡·평을 함께, 반올림 없는 억 표기 · 평 단위로 바꾸면 순서가 바뀐다", async ({ page }) => {
    await page.goto("/map");
    await expect(page.getByRole("dialog")).toHaveCount(0);
    const item = page.getByRole("complementary", { name: "단지 목록" }).getByRole("button", { name: /㎡ · 전용 [\d.]+평 .* [\d.,]+(억|만)/ }).first();
    await expect(item).toBeVisible({ timeout: 30_000 });
    await page.getByRole("button", { name: "40–85㎡" }).click();
    await page.getByRole("button", { name: "평", exact: true }).click();
    await page.getByRole("button", { name: "이 조건으로 보기" }).click();
    await expect(page.getByRole("button", { name: /전용 12–26평/ })).toBeVisible();
    await expect(page.getByRole("complementary", { name: "단지 목록" }).getByRole("button", { name: /전용 [\d.]+평 · [\d.]+㎡/ }).first()).toBeVisible();
  });
});

test.describe("그때라면", () => {
  test("입력 3칸 → 결과: 요약 문장·전체 분포·후보·고지", async ({ page }) => {
    await page.goto("/then?month=2021-11");
    await expect(page.getByText("2021년 11월")).toBeVisible();
    await page.getByRole("button", { name: "4억", exact: true }).click();
    await expect(page.getByText("4억원", { exact: true })).toBeVisible();
    await page.getByRole("button", { name: "그때 살 수 있었던 곳 보기" }).click();
    await page.waitForURL(/\/then\/result/);
    await expect(page.locator(".summary-sentence")).toContainText(/2021년 11월, 4억으로 노원구에서 거래가 확인된 후보 [\d,]+곳/);
    await expect(page.locator(".dist-bars li")).toHaveCount(8);
    await expect(page.getByText("실제 매물이 있었는지, 대출이 됐는지는 알 수 없어요", { exact: false })).toBeVisible();
    const first = page.locator(".cand-head").first();
    await first.click();
    await expect(page.locator(".bridge").first()).toContainText("그때");
    await expect(page.getByRole("link", { name: "샀다면 vs 전세+투자 비교" }).first()).toBeVisible();
  });
});

test.describe("비교", () => {
  test("단지·시점에서 세 줄 결과와 가정 구분", async ({ page }) => {
    await page.goto("/");
    await page.getByRole("combobox").fill("상계주공7");
    await page.getByRole("option").filter({ hasText: "상계주공7" }).first().click();
    await page.waitForURL(/\/complex\//);
    await page.getByRole("link", { name: "이 단지로 계산해 보기" }).click();
    await page.waitForURL(/\/compare/);
    const lines = page.getByRole("list", { name: "결과" }).getByRole("listitem");
    await expect(lines).toHaveCount(4);
    await expect(lines.first()).toContainText("그 집을 샀다면");
    await expect(lines.first()).toContainText(/[+−]?\d+(\.\d)?%/);
    await expect(page.getByText(/수수료·세금 일부는 빠져 있고/)).toBeVisible();
    // 결론을 말하지 않는다
    await expect(page.locator("body")).not.toContainText(/유리해요|추천|승인|신청하기/);
    await page.getByRole("button", { name: /가정 펼치기/ }).click();
    await expect(page.getByText("기본 가정").first()).toBeVisible();
  });
});

test.describe("대출 계산", () => {
  test("가격이 채워진 채로 열리고, 예상 한도를 계산한다", async ({ page }) => {
    await page.goto("/loan?price=600000000&region=11350&name=%ED%85%8C%EC%8A%A4%ED%8A%B8");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("대출");
    await page.getByPlaceholder("세전, 예: 5000").fill("6000");
    const cash = page.getByRole("group").filter({ hasText: "집 살 때 쓸 수 있는 현금" });
    if (await cash.count()) await cash.getByLabel("억").fill("2");
    else await page.getByLabel("억").nth(1).fill("2");
    await page.getByRole("button", { name: "예상 한도 계산하기" }).click();
    await expect(page.getByRole("region", { name: "계산 결과" })).toContainText("예상 한도");
    await expect(page.locator("body")).not.toContainText(/유리해요|추천해요|신청하기/);
  });
});
