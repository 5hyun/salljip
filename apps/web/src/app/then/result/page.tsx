import type { Metadata } from "next";
import { Suspense } from "react";
import ThenResult, { type ThenQuery } from "@/components/then/then-result";

export const metadata: Metadata = { title: "그때라면 결과" };
type Search = Promise<Record<string, string | string[] | undefined>>;
const one = (v: string | string[] | undefined) => (Array.isArray(v) ? v[0] : v);

export default function ThenResultPage({ searchParams }: { searchParams: Search }) {
  return <Suspense fallback={<div className="screen-loading">계산하는 중…</div>}><Inner searchParams={searchParams} /></Suspense>;
}

async function Inner({ searchParams }: { searchParams: Search }) {
  const p = await searchParams;
  const month = one(p.month) ?? "";
  const n = (k: string) => { const v = Number(one(p[k])); return Number.isFinite(v) && v >= 0 ? v : 0; };
  const area = Number(one(p.area));
  const q: ThenQuery = {
    month: /^\d{4}-\d{2}$/.test(month) ? month : "2021-11",
    equity: n("equity"), loan: n("loan"), region: /^\d{5}$/.test(one(p.region) ?? "") ? one(p.region)! : "11350",
    complex: one(p.complex), name: one(p.name), area: Number.isFinite(area) && area > 0 ? area : undefined,
  };
  return <ThenResult q={q} />;
}
