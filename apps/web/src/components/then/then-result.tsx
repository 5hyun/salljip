"use client";

import Link from "next/link";
import { ArrowRight, ChevronDown, CircleAlert, History, Map as MapIcon, Pencil, Share2 } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { SaveResultButton } from "@/components/account/save-button";
import AppHeader from "@/components/shell/app-header";
import { createShare } from "@/lib/complex";
import { areaLabel, changeLabel, changeTone, dayLabel, eok, fullMoney, koreanMoney, monthLabel } from "@/lib/format";
import { useSettings, useWords } from "@/lib/settings";
import type { Candidate, HistoricalResponse } from "@/lib/types";

const API_BASE = process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:18080";
export const REGION_NAMES: Record<string, string> = { "11350": "노원구", "11320": "도봉구", "11305": "강북구", "11290": "성북구" };

export type ThenQuery = { month: string; equity: number; loan: number; region: string; complex?: string; name?: string; area?: number };

/** 그때 가진 돈+대출 가정으로 거래가 확인된 곳(그때 ±3개월). 면적을 정하지 않으면 가족이 사는 크기로 전용 40~135㎡. */
async function fetchCandidates(q: ThenQuery, signal: AbortSignal): Promise<HistoricalResponse> {
  const [y, m] = q.month.split("-").map(Number);
  const from = new Date(Date.UTC(y, m - 4, 1)).toISOString().slice(0, 10);
  const to = new Date(Date.UTC(y, m + 2, 0)).toISOString().slice(0, 10);
  const area = q.area ? { min: Math.floor(q.area * 0.95 * 100) / 100, max: Math.ceil(q.area * 1.05 * 100) / 100 } : { min: 40, max: 135 };
  const response = await fetch(`${API_BASE}/api/v1/historical-options/search`, {
    method: "POST", headers: { "Content-Type": "application/json" }, signal,
    body: JSON.stringify({ period: { from, to }, regionCodes: [q.region], equityKrw: q.equity, assumedLoanKrw: q.loan, acquisitionCostKrw: 0,
      areaM2: area, sort: "observedPriceAsc", limit: 100, cursor: null }),
  });
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new Error(data?.message ?? "계산하지 못했어요.");
  return data as HistoricalResponse;
}

function Distribution({ data }: { data: HistoricalResponse["distribution"] }) {
  const buckets = data.buckets ?? [];
  const max = Math.max(1, ...buckets.map((b) => b.count));
  const label = (b: { fromPercent: number | null; toPercent: number | null }) => { const f = (n: number) => (n < 0 ? `−${-n}` : `${n}`); return b.fromPercent == null ? `${f(b.toPercent!)}% 미만` : b.toPercent == null ? `${f(b.fromPercent)}% 이상` : `${f(b.fromPercent)}~${f(b.toPercent)}%`; };
  return <figure className="dist">
    <figcaption>후보 {fullMoney.format(data.comparedCount ?? data.total)}곳의 그때→지금 변화 분포</figcaption>
    <ul className="dist-bars">
      {buckets.map((b) => <li key={label(b)}>
        <span className="dist-label">{label(b)}</span>
        <span className="dist-track"><i className={(b.toPercent ?? 1) <= 0 ? "down" : "up"} style={{ width: `${(b.count / max) * 100}%` }} /></span>
        <span className="dist-count">{b.count}곳</span>
      </li>)}
    </ul>
    {data.noComparison ? <p className="hint">요즘 같은 면적 거래가 없어 비교하지 못한 곳 {data.noComparison}곳은 빼고 그렸어요.</p> : null}
  </figure>;
}

function CandidateRow({ c, q, unit }: { c: Candidate; q: ThenQuery; unit: "m2" | "py" }) {
  const [open, setOpen] = useState(false);
  const compareHref = `/compare?${new URLSearchParams({ complex: c.building.id, name: c.building.name, month: q.month, price: String(c.historicalPriceRange.median), area: String(c.matchedAreaMin), equity: String(q.equity), loan: String(q.loan) })}`;
  return <li className={`cand ${open ? "open" : ""}`}>
    <button type="button" className="cand-head" aria-expanded={open} onClick={() => setOpen(!open)}>
      <span className="cand-name"><strong>{c.building.name}</strong><small>{areaLabel(c.matchedAreaMin, unit)} · 그때 {c.observedTradeCount}건</small></span>
      <span className="cand-price"><b>{eok(c.historicalPriceRange.median)}</b>
        {c.changeRatePercent != null ? <em className={`change-chip ${changeTone(c.changeRatePercent)}`}>{changeLabel(c.changeRatePercent)}</em> : <em className="change-chip flat">비교 불가</em>}</span>
      <ChevronDown size={18} aria-hidden="true" />
    </button>
    {open ? <div className="cand-body">
      <div className="bridge">
        <div><span>그때 ({monthLabel(q.month)} 전후)</span><strong>{koreanMoney(c.historicalPriceRange.median)}</strong><small>거래 {c.observedTradeCount}건 가운데값</small></div>
        <ArrowRight size={18} aria-hidden="true" />
        <div><span>지금 (최근 거래)</span><strong>{c.currentComparablePriceRange ? koreanMoney(c.currentComparablePriceRange.median) : "기록 부족"}</strong><small>{c.lastTradeDate ? `마지막 거래 ${dayLabel(c.lastTradeDate, true)}` : "같은 면적 요즘 거래"}</small></div>
      </div>
      {c.confidence === "LOW" ? <p className="hint"><CircleAlert size={14} aria-hidden="true" /> 거래 기록이 적어 숫자가 크게 흔들릴 수 있어요.</p> : null}
      <div className="row-actions">
        <Link className="primary-btn" href={compareHref}>샀다면 vs 전세+투자 비교</Link>
        <Link className="ghost-btn" href={`/complex/${c.building.id}`}>단지 시세</Link>
      </div>
    </div> : null}
  </li>;
}

export default function ThenResult({ q }: { q: ThenQuery }) {
  const { unit } = useSettings();
  const w = useWords();
  const [data, setData] = useState<HistoricalResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  // 기본: 예산에 가까운 순(그때 가격 높은 순). 가장 많이 오른 순은 두지 않는다.
  const [sort, setSort] = useState<"near" | "price" | "name" | "change">("near");
  const [showAmounts, setShowAmounts] = useState(false);
  const [shareMsg, setShareMsg] = useState<string | null>(null);
  const budget = q.equity + q.loan;
  const region = REGION_NAMES[q.region] ?? "선택한 지역";

  useEffect(() => {
    const c = new AbortController();
    fetchCandidates(q, c.signal).then(setData).catch((e) => { if (!c.signal.aborted) setError(e instanceof Error ? e.message : "계산하지 못했어요."); });
    return () => c.abort();
  }, [q]);

  const list = useMemo(() => {
    const items = [...(data?.results ?? [])];
    if (sort === "name") items.sort((a, b) => a.building.name.localeCompare(b.building.name, "ko"));
    else if (sort === "change") items.sort((a, b) => (a.changeRatePercent ?? Infinity) - (b.changeRatePercent ?? Infinity));
    else if (sort === "near") items.sort((a, b) => b.historicalPriceRange.median - a.historicalPriceRange.median);
    else items.sort((a, b) => a.historicalPriceRange.median - b.historicalPriceRange.median);
    // 선택 단지는 맨 위
    if (q.complex) items.sort((a, b) => Number(b.building.id === q.complex) - Number(a.building.id === q.complex));
    return items;
  }, [data, q.complex, sort]);

  async function share() {
    if (!data) return;
    setShareMsg("만드는 중…");
    try {
      const { id } = await createShare("THEN", {
        month: q.month, region, regionCode: q.region, total: data.distribution.total, compared: data.distribution.comparedCount ?? null,
        medianChangePercent: data.distribution.medianChangePercent, increased: data.distribution.increased, decreased: data.distribution.decreased,
        buckets: data.distribution.buckets ?? [], dataAsOf: data.dataAsOf,
        showAmounts, equityKrw: q.equity, loanKrw: q.loan,
      });
      const url = `${window.location.origin}/s/${id}`;
      if (navigator.share) await navigator.share({ title: "그때라면?", url }).catch(() => undefined);
      else await navigator.clipboard.writeText(url);
      setShareMsg("공유 링크를 복사했어요");
    } catch {
      setShareMsg("공유 링크를 만들지 못했어요");
    }
  }

  const d = data?.distribution;
  return <div className="screen then-screen past-mode">
    <AppHeader />
    <main className="screen-main" id="main">
      <nav className="crumbs"><Link href={`/then?${new URLSearchParams({ month: q.month, equity: String(q.equity), loan: String(q.loan), region: q.region, ...(q.complex ? { complex: q.complex, name: q.name ?? "" } : {}), ...(q.area ? { area: String(q.area) } : {}) })}`}><Pencil size={15} aria-hidden="true" />조건 바꾸기</Link></nav>
      {error ? <div className="notice-box" role="alert"><CircleAlert size={18} aria-hidden="true" />{error}</div> : null}
      {!data && !error ? <div aria-busy="true"><div className="skeleton-block" /><div className="skeleton-block short" /></div> : null}
      {data && d ? <>
        <section className="summary-card" aria-live="polite">
          <p className="summary-sentence">
            {monthLabel(q.month)}, <b>{eok(budget)}</b>으로 {region}에서 거래가 확인된 후보 <b>{fullMoney.format(d.total)}곳</b>
            {d.comparedCount ? <> → 지금 가운데값 <b className={changeTone(Number(d.medianChangePercent))}>{changeLabel(Number(d.medianChangePercent))}</b></> : null}
          </p>
          <p className="summary-meta">
            {d.comparedCount ? `요즘 거래와 비교한 곳 ${fullMoney.format(d.comparedCount)}곳 · 오른 곳 ${d.increased} · 내린 곳 ${d.decreased}` : "요즘 같은 면적 거래가 있는 곳이 없어 변화율을 계산하지 않았어요."}
            {` · 기준일 ${data.dataAsOf?.slice(0, 10) ?? "-"}`}
          </p>
          <p className="hint">{w("가진 돈 + 대출 가정 안에서, 그때 ±3개월 동안 실제로 거래된 같은 단지·같은 면적의 가운데값으로 계산했어요.", "그 무렵 실제로 팔린 값으로만 계산했어요.")}{q.area ? ` 면적 ${areaLabel(q.area, unit)} 전후만.` : " 전용 40㎡ 이상만."}</p>
        </section>
        {d.total === 0 ? <div className="notice-box"><CircleAlert size={18} aria-hidden="true" />조건에 맞는 거래가 없어요. 금액을 늘리거나 다른 때를 골라 보세요.</div> : <>
          <Distribution data={d} />
          <div className="cx-section-head">
            <h2>후보 {fullMoney.format(d.total)}곳{d.total > list.length ? ` 중 ${list.length}곳` : ""}</h2>
            <label className="select-inline"><span className="sr-only">정렬</span>
              <select value={sort} onChange={(e) => setSort(e.target.value as typeof sort)}>
                <option value="near">예산에 가까운 순</option><option value="price">그때 가격 낮은 순</option><option value="name">이름 순</option><option value="change">변화 작은 순</option>
              </select></label>
          </div>
          <ul className="cand-list">{list.map((c) => <CandidateRow key={c.building.id} c={c} q={q} unit={unit} />)}</ul>
          <Link className="ghost-btn wide" href={`/map?${new URLSearchParams({ mode: "past", month: q.month, equity: String(q.equity), loan: String(q.loan) })}`}><MapIcon size={17} aria-hidden="true" />후보를 지도에서 보기</Link>
        </>}
        <div className="data-caution"><CircleAlert size={16} aria-hidden="true" /><p><strong>알아두세요</strong>그때 실제 매물이 있었는지, 대출이 됐는지는 알 수 없어요. 세금·수수료는 빼고 계산했어요. 과거 결과일 뿐이에요. <Link href="/about#then">계산 방법</Link></p></div>
        <section className="share-row">
          <label className="check"><input type="checkbox" checked={showAmounts} onChange={(e) => setShowAmounts(e.target.checked)} />공유할 때 가진 돈·대출 금액도 보이기</label>
          <div className="row-actions">
            <button type="button" className="ghost-btn" onClick={share}><Share2 size={16} aria-hidden="true" />공유 카드 만들기</button>
            <SaveResultButton kind="then" title={`${monthLabel(q.month)} ${region} 그때라면`} params={{ month: q.month, region: q.region, ...(q.complex ? { complex: q.complex } : {}), ...(q.area ? { area: String(q.area) } : {}) }} />
          </div>
          {shareMsg ? <p className="small-status" role="status">{shareMsg}</p> : null}
        </section>
      </> : null}
      <Link href="/then" className="text-link"><History size={15} aria-hidden="true" />다른 조건으로 다시</Link>
    </main>
  </div>;
}
