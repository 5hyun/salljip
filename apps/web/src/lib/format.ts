import type { Trade, TransactionType } from "@/lib/types";

export const compactMoney = new Intl.NumberFormat("ko-KR", {
  notation: "compact",
  maximumFractionDigits: 1,
});
export const fullMoney = new Intl.NumberFormat("ko-KR");

export const TRANSACTION_LABELS: Record<TransactionType, string> = {
  SALE: "매매",
  JEONSE: "전세",
  MONTHLY: "월세",
};

// 350,000,000 → "3억 5,000만원". 실거래가는 만 원 단위라 그 아래는 버린다.
export function koreanMoney(krw: number) {
  const man = Math.floor(Math.abs(krw) / 10_000);
  if (man === 0) return `${fullMoney.format(krw)}원`;
  const eok = Math.floor(man / 10_000);
  const rest = man % 10_000;
  return `${[eok ? `${fullMoney.format(eok)}억` : "", rest ? `${fullMoney.format(rest)}만` : ""].filter(Boolean).join(" ")}원`;
}

export function tradePrice(trade: Trade, format: (krw: number) => string = (krw) => `${compactMoney.format(krw)}원`) {
  if (trade.transactionType === "MONTHLY") {
    return `보증금 ${format(trade.priceKrw)} · 월 ${fullMoney.format(trade.monthlyRentKrw / 10_000)}만원`;
  }
  return format(trade.priceKrw);
}

// 등락은 색만으로 구분하지 않도록 ▲▼ 글자를 함께 쓴다.
export function changeLabel(change: number) {
  if (Math.abs(change) < 0.05) return "변동 없음";
  return `${change > 0 ? "▲" : "▼"} ${Math.abs(change).toFixed(1)}%`;
}

export function changeTone(change: number | null) {
  if (change === null || Math.abs(change) < 0.05) return "flat";
  return change > 0 ? "up" : "down";
}

export function percentChange(current: number, previous?: number | null) {
  if (!previous) return null;
  return ((current - previous) / previous) * 100;
}

// 지하층은 "-1층" 대신 "지하 1층"으로 읽는다.
export function floorLabel(floor: number) {
  return floor < 0 ? `지하 ${-floor}층` : `${floor}층`;
}

// "2026-11-02" → "26.11.02"
export function shortDate(isoDate: string) {
  return isoDate.slice(2).replaceAll("-", ".");
}

// "2021-11" → "2021년 11월"
export function monthLabel(month: string) {
  const [year, value] = month.split("-");
  return `${year}년 ${Number(value)}월`;
}

/**
 * 반올림하지 않은 짧은 억 표기(지도 핀·목록·칩). 실거래는 만원 단위라 소수 넷째 자리까지 그대로 보인다.
 * 545,000,000 → "5.45억", 548,700,000 → "5.487억", 600,000,000 → "6억", 99,900,000 → "9,990만"
 */
export function eok(krw: number): string {
  if (!Number.isFinite(krw)) return "-";
  const sign = krw < 0 ? "-" : "";
  const man = Math.floor(Math.abs(krw) / 10_000);
  if (man >= 10_000) {
    const whole = Math.floor(man / 10_000);
    const rest = man % 10_000;
    return `${sign}${fullMoney.format(whole)}${rest ? `.${String(rest).padStart(4, "0").replace(/0+$/, "")}` : ""}억`;
  }
  if (man > 0) return `${sign}${fullMoney.format(man)}만`;
  return `${sign}${fullMoney.format(Math.abs(krw))}`;
}

/** 전용면적 1㎡ = 0.3025평(전용면적 환산. 공급면적 기준 "평형"과 다르다). */
export const PYEONG_PER_M2 = 0.3025;
export function pyeong(m2: number) { return Math.round(m2 * PYEONG_PER_M2 * 10) / 10; }
const m2Fmt = new Intl.NumberFormat("ko-KR", { maximumFractionDigits: 2 });

/** "59.98㎡ · 전용 18.1평" 또는 단위가 평이면 "전용 18.1평 · 59.98㎡" */
export function areaLabel(m2: number, unit: "m2" | "py" = "m2") {
  const a = `${m2Fmt.format(m2)}㎡`;
  const b = `전용 ${pyeong(m2)}평`;
  return unit === "py" ? `${b} · ${a}` : `${a} · ${b}`;
}

/**
 * 흔히 말하는 "평형"(공급면적 기준) 추정. 실거래 자료에는 전용면적만 있어서
 * 아파트 평균 전용률(약 75%)로 공급면적을 짐작한다. 59㎡ → 24평형, 84㎡ → 34평형.
 */
export const SUPPLY_PER_EXCLUSIVE = 1 / 0.75;
export function pyeongType(m2: number) { return Math.round(m2 * SUPPLY_PER_EXCLUSIVE * PYEONG_PER_M2); }

/** 핀·칩처럼 짧게: "60㎡" / "18평" */
export function areaShort(m2: number, unit: "m2" | "py" = "m2") {
  return unit === "py" ? `${Math.round(m2 * PYEONG_PER_M2)}평` : `${Math.round(m2)}㎡`;
}

const longDateFmt = new Intl.DateTimeFormat("ko-KR", { month: "long", day: "numeric" });
const fullDateFmt = new Intl.DateTimeFormat("ko-KR", { year: "numeric", month: "long", day: "numeric" });
export function dayLabel(iso: string, withYear = false) {
  const d = new Date(`${iso}T00:00:00+09:00`);
  return (withYear ? fullDateFmt : longDateFmt).format(d);
}
