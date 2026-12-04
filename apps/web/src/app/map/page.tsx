import type { Metadata } from "next";
import { Suspense } from "react";
import MapExplorer, { type MapStart } from "@/components/map-explorer";

export const metadata: Metadata = { title: "지도로 보기", description: "단지·동네 실거래가를 지도에서 보고, 그때 그 돈으로 살 수 있었던 집을 찾아봐요." };

function num(v: string | string[] | undefined) {
  const n = Number(Array.isArray(v) ? v[0] : v);
  return Number.isFinite(n) && v !== undefined && v !== "" ? n : undefined;
}
function str(v: string | string[] | undefined) {
  return Array.isArray(v) ? v[0] : v;
}

type Params = Promise<Record<string, string | string[] | undefined>>;

export default function MapPage({ searchParams }: { searchParams: Params }) {
  return <Suspense fallback={<div className="screen-loading">지도를 준비하는 중…</div>}>
    <MapWithParams searchParams={searchParams} />
  </Suspense>;
}

async function MapWithParams({ searchParams }: { searchParams: Params }) {
  const p = await searchParams;
  const mode = str(p.mode);
  const month = str(p.month);
  const type = str(p.type)?.toUpperCase();
  const start: MapStart = {
    mode: mode === "past" ? "PAST" : "CURRENT",
    month: month && /^\d{4}-\d{2}$/.test(month) ? month : undefined,
    equityKrw: num(p.equity),
    loanKrw: num(p.loan),
    lat: num(p.lat),
    lng: num(p.lng),
    building: str(p.building),
    type: type === "JEONSE" || type === "MONTHLY" ? type : "SALE",
    q: str(p.q),
  };
  return <MapExplorer start={start} />;
}
