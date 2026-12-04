import type { Metadata } from "next";
import { Suspense } from "react";
import CompareView, { type CompareStart } from "@/components/compare/compare-view";

export const metadata: Metadata = { title: "샀다면 vs 전세+투자", description: "같은 돈·같은 기간으로 집을 샀다면, 전세로 살며 주식·예금에 넣었다면 지금 얼마인지 나란히 봐요." };
type Search = Promise<Record<string, string | string[] | undefined>>;
const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);
const num = (v: string | string[] | undefined) => { const s = one(v); const n = Number(s); return s && Number.isFinite(n) && n > 0 ? n : undefined; };

export default function ComparePage({ searchParams }: { searchParams: Search }) {
  return <Suspense fallback={<div className="screen-loading">계산하는 중…</div>}><Inner searchParams={searchParams} /></Suspense>;
}

async function Inner({ searchParams }: { searchParams: Search }) {
  const p = await searchParams;
  const month = one(p.month);
  const start: CompareStart = {
    complex: one(p.complex), name: one(p.name), area: num(p.area), price: num(p.price), equity: num(p.equity), loan: num(p.loan),
    month: month && /^\d{4}-\d{2}$/.test(month) ? month : undefined,
  };
  return <CompareView start={start} />;
}
