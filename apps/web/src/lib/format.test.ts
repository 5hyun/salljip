// node --test --experimental-strip-types src/lib/format.test.ts
import assert from "node:assert/strict";
import { test } from "node:test";
import { areaLabel, eok, koreanMoney, pyeong } from "./format.ts";

test("억 표기는 반올림하지 않는다", () => {
  assert.equal(eok(545_000_000), "5.45억");
  assert.equal(eok(548_700_000), "5.487억");
  assert.equal(eok(600_000_000), "6억");
  assert.equal(eok(99_900_000), "9,990만");
  assert.equal(eok(1_150_000_000), "11.5억");
  assert.equal(eok(1_000_010_000), "10.0001억");
  assert.equal(eok(-35_000_000), "-3,500만");
});

test("긴 금액 표기", () => {
  assert.equal(koreanMoney(775_000_000), "7억 7,500만원");
  assert.equal(koreanMoney(9_990_0000), "9,990만원");
});

test("평은 전용면적 환산(0.3025)", () => {
  assert.equal(pyeong(59.98), 18.1);
  assert.equal(pyeong(84.97), 25.7);
  assert.equal(areaLabel(59.98), "59.98㎡ · 전용 18.1평");
  assert.equal(areaLabel(59.98, "py"), "전용 18.1평 · 59.98㎡");
});
