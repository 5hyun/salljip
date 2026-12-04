import type { Metadata } from "next";
import { Suspense } from "react";
import ThenInput, { type ThenStart } from "@/components/then/then-input";

export const metadata: Metadata = { title: "그때라면?", description: "그때 그 돈이면 지금 얼마? 실제 거래로 계산해요." };
type Search = Promise<Record<string, string | string[] | undefined>>;
const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);
const num = (v: string | string[] | undefined) => { const n = Number(one(v)); return one(v) && Number.isFinite(n) ? n : undefined; };

export default function ThenPage({ searchParams }: { searchParams: Search }) {
  return <Suspense fallback={<div className="screen-loading">준비 중…</div>}><Inner searchParams={searchParams} /></Suspense>;
}

async function Inner({ searchParams }: { searchParams: Search }) {
  const q = await searchParams;
  const month = one(q.month);
  const start: ThenStart = {
    month: month && /^\d{4}-\d{2}$/.test(month) ? month : undefined,
    equity: num(q.equity), loan: num(q.loan), complex: one(q.complex), name: one(q.name), area: num(q.area), region: one(q.region), price: num(q.price),
  };
  return <ThenInput start={start} />;
}
