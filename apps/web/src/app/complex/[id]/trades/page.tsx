import type { Metadata } from "next";
import { Suspense } from "react";
import AllTradesView from "@/components/complex/all-trades";

export const metadata: Metadata = { title: "전체 실거래" };

type Params = Promise<{ id: string }>;
type Search = Promise<Record<string, string | string[] | undefined>>;

export default function AllTradesPage({ params, searchParams }: { params: Params; searchParams: Search }) {
  return <Suspense fallback={<div className="screen-loading">불러오는 중…</div>}><Inner params={params} searchParams={searchParams} /></Suspense>;
}

async function Inner({ params, searchParams }: { params: Params; searchParams: Search }) {
  const { id } = await params;
  const q = await searchParams;
  const type = String(q.type ?? "SALE").toUpperCase();
  const areas = String(q.areas ?? "").split(",").map(Number).filter((n) => Number.isFinite(n) && n > 0);
  return <AllTradesView id={id} initialType={type === "JEONSE" || type === "MONTHLY" ? type : "SALE"} initialAreas={areas} />;
}
