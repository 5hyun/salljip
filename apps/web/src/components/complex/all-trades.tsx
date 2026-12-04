"use client";

import Link from "next/link";
import { ArrowLeft, ChevronLeft, ChevronRight } from "lucide-react";
import { useEffect, useState } from "react";
import AppHeader from "@/components/shell/app-header";
import { getComplex, getComplexTrades, type ComplexDetail, type TradePage, type TradeType } from "@/lib/complex";
import { areaLabel, eok, floorLabel, fullMoney, koreanMoney } from "@/lib/format";
import { useSettings } from "@/lib/settings";

const SIZE = 50;

/** 전체 거래 크게 보기: 페이지 번호 방식, 페이지당 50건. */
export default function AllTradesView({ id, initialType, initialAreas }: { id: string; initialType: TradeType; initialAreas: number[] }) {
  const { unit } = useSettings();
  const [detail, setDetail] = useState<ComplexDetail | null>(null);
  const [type, setType] = useState<TradeType>(initialType);
  const [sort, setSort] = useState<"recent" | "price">("recent");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<TradePage | null>(null);

  useEffect(() => { getComplex(id).then(setDetail).catch(() => undefined); }, [id]);
  useEffect(() => {
    const c = new AbortController();
    getComplexTrades(id, { type, areas: initialAreas, period: "all", sort, page, size: SIZE }, c.signal).then(setData).catch(() => undefined);
    return () => c.abort();
  }, [id, type, sort, page, initialAreas]);

  const pages = data ? Math.max(1, Math.ceil(data.total / SIZE)) : 1;
  const window5 = Array.from({ length: pages }, (_, i) => i).filter((i) => Math.abs(i - page) <= 2 || i === 0 || i === pages - 1);

  return <div className="screen">
    <AppHeader />
    <main className="screen-main wide" id="main">
      <nav className="crumbs"><Link href={`/complex/${id}#trades`}><ArrowLeft size={16} aria-hidden="true" />{detail?.info.name ?? "단지"}</Link></nav>
      <h1 className="page-title">전체 실거래{initialAreas.length ? ` · ${initialAreas.map((a) => `${a}㎡`).join(", ")}` : ""}</h1>
      <div className="toolbar">
        <div className="seg small" role="group" aria-label="거래 종류">
          {(["SALE", "JEONSE", "MONTHLY"] as const).map((t) => <button key={t} type="button" aria-pressed={type === t} onClick={() => { setType(t); setPage(0); }}>{t === "SALE" ? "매매" : t === "JEONSE" ? "전세" : "월세"}</button>)}
        </div>
        <label className="select-inline"><span className="sr-only">정렬</span>
          <select value={sort} onChange={(e) => { setSort(e.target.value as "recent" | "price"); setPage(0); }}><option value="recent">최신순</option><option value="price">금액순</option></select>
        </label>
      </div>
      <table className="trade-tbl full">
        <caption className="sr-only">전체 실거래 표, {page + 1}쪽</caption>
        <thead><tr><th scope="col">계약일</th><th scope="col">면적</th><th scope="col">층</th><th scope="col" className="num">금액</th><th scope="col">표시</th></tr></thead>
        <tbody>
          {(data?.items ?? []).map((t) => <tr key={t.id} className={t.canceled ? "canceled" : ""}>
            <td>{t.contractDate.replaceAll("-", ".")}</td>
            <td>{areaLabel(t.areaM2, unit)}</td>
            <td>{t.floor != null ? floorLabel(t.floor) : "-"}</td>
            <td className="num"><b>{t.tradeType === "MONTHLY" ? `${eok(t.priceKrw)} / 월 ${fullMoney.format(t.monthlyRentKrw / 10_000)}만` : koreanMoney(t.priceKrw).replace(/원$/, "")}</b></td>
            <td>{[t.canceled ? "취소" : null, t.registeredOn ? "등기" : null, t.dealKind === "직거래" ? "직거래" : null, t.contractKind === "갱신" ? "갱신" : null].filter(Boolean).join(" · ") || "-"}</td>
          </tr>)}
          {data && data.items.length === 0 ? <tr><td colSpan={5} className="empty">거래 기록이 없어요.</td></tr> : null}
        </tbody>
      </table>
      <p className="count-line">전체 {fullMoney.format(data?.total ?? 0)}건 · {page + 1}/{pages}쪽</p>
      <nav className="pager" aria-label="쪽 이동">
        <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)} aria-label="이전 쪽"><ChevronLeft size={18} aria-hidden="true" /></button>
        {window5.map((i, k) => <span key={i}>{k > 0 && i - window5[k - 1] > 1 ? <em aria-hidden="true">…</em> : null}
          <button type="button" aria-current={i === page ? "page" : undefined} onClick={() => setPage(i)}>{i + 1}</button></span>)}
        <button type="button" disabled={page >= pages - 1} onClick={() => setPage(page + 1)} aria-label="다음 쪽"><ChevronRight size={18} aria-hidden="true" /></button>
      </nav>
      <p className="source-line">출처: {data?.source ?? "국토교통부 실거래가 공개시스템"} · 확인일 {data?.dataAsOf ?? "-"}</p>
    </main>
  </div>;
}
