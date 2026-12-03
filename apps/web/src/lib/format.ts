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
