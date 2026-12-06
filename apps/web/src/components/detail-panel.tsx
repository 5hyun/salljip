"use client";

import dynamic from "next/dynamic";
import { useMemo, useRef, useState } from "react";
import Link from "next/link";
import { ArrowLeft, ArrowRight, Calculator, ChevronRight, ChevronsRight, CircleAlert, ExternalLink, History, MapPin, X } from "lucide-react";
import { useOverlayScrollbar } from "@/lib/use-overlay-scrollbar";
import { CompareButton, FavoriteButton } from "@/components/account/save-button";
import { updateSettings, useSettings } from "@/lib/settings";
import { areaLabel, areaShort, eok, pyeongType, TRANSACTION_LABELS, changeLabel, changeTone, floorLabel, fullMoney, monthLabel, percentChange, shortDate, tradePrice } from "@/lib/format";
import { AssignedSchools, type Loadable } from "@/components/school-panel";
import type { BuildingSchoolsResponse, Candidate, MapListing, MapMode, SchoolPin, Trade } from "@/lib/types";
import { PROPERTY_TYPE_LABEL } from "@/lib/types";

const MapPriceChart = dynamic(() => import("@/components/map-price-chart"), {
  ssr: false,
  loading: () => <div className="detail-chart-loading">가격 흐름을 불러오는 중…</div>,
});

// "단지 자세히 보기"를 누르면 패널을 넓혀 단지 화면 내용을 그대로 보여 준다(페이지 이동 없음).
const ComplexDetailView = dynamic(() => import("@/components/complex/complex-detail"), {
  ssr: false,
  loading: () => <div className="cx-embedded" aria-busy="true"><div className="skeleton-block" /><div className="skeleton-block short" /></div>,
});

const longDate = new Intl.DateTimeFormat("ko-KR", { year: "numeric", month: "long", day: "numeric" });

function listingPrice(listing: MapListing, which: "latest" | "previous") {
  const trade = which === "latest" ? listing.latestTrade : listing.previousTrade;
  if (!trade) return null;
  return trade.transactionType === "MONTHLY" ? trade.monthlyRentKrw : trade.priceKrw;
}

export default function DetailPanel({
  mode,
  listing,
  candidate,
  trades: allTrades,
  historyMonth,
  dataAsOf,
  mobileOpen,
  onClose,
  onGoToPast,
  schools,
  onSelectSchool,
  wide = false,
  onToggleWide,
  onCollapse,
}: {
  mode: MapMode;
  listing: MapListing | null;
  candidate: Candidate | null;
  trades: Trade[];
  historyMonth: string;
  dataAsOf?: string;
  mobileOpen: boolean;
  onClose: () => void;
  onGoToPast: () => void;
  /** "지금" 모드에서만 넘긴다. null 이면 배정 초등학교 영역을 그리지 않는다. */
  schools: Loadable<BuildingSchoolsResponse> | null;
  onSelectSchool: (school: SchoolPin) => void;
  /** 넓게 보기(단지 자세히). */
  wide?: boolean;
  onToggleWide?: () => void;
  /** 데스크톱에서 패널 접기. */
  onCollapse?: () => void;
}) {
  const { unit, areaChip } = useSettings();
  const panelRef = useRef<HTMLElement>(null);
  useOverlayScrollbar(panelRef);
  const building = mode === "CURRENT" ? listing?.building : candidate?.building;
  // 평수 필터. ㎡(전용면적 반올림)로 묶거나, 흔히 말하는 평형(추정)으로 묶는다. 단지나 보기 방식이 바뀌면 "전체"로.
  const groupLabel = (key: number) => areaChip === "type" ? `${key}평형` : areaShort(key, "m2");
  const [areaPick, setAreaPick] = useState<{ buildingId: string; view: "m2" | "type"; area: number } | null>(null);
  const area = areaPick && areaPick.buildingId === building?.id && areaPick.view === areaChip ? areaPick.area : null;
  const areas = useMemo(() => {
    const counts = new Map<number, number>();
    for (const t of allTrades) {
      const key = areaChip === "type" ? pyeongType(t.areaM2) : Math.round(t.areaM2);
      counts.set(key, (counts.get(key) ?? 0) + 1);
    }
    return [...counts.entries()].sort((a, b) => a[0] - b[0]);
  }, [allTrades, areaChip]);
  const trades = useMemo(() => area === null ? allTrades
    : allTrades.filter((t) => (areaChip === "type" ? pyeongType(t.areaM2) : Math.round(t.areaM2)) === area), [allTrades, area, areaChip]);
  const latestOfArea = area === null ? null
    : trades.slice().sort((a, b) => b.contractDate.localeCompare(a.contractDate))[0] ?? null;
  const latest = mode === "CURRENT" ? (area === null ? listing?.latestTrade ?? null : latestOfArea) : null;
  const change = area !== null ? null : listing ? percentChange(listingPrice(listing, "latest") ?? 0, listingPrice(listing, "previous")) : null;
  const facts = building ? [
    building.propertyType ? PROPERTY_TYPE_LABEL[building.propertyType] : null,
    building.builtYear > 0 ? `${building.builtYear}년 준공 · ${new Date().getFullYear() - building.builtYear}년차` : null,
    building.households > 0 ? `${fullMoney.format(building.households)}세대` : null,
  ].filter(Boolean) : [];

  return <aside ref={panelRef} className={`detail-panel ${mobileOpen ? "mobile-open" : ""} ${building ? "" : "is-empty"} ${wide && building ? "wide" : ""}`}
    aria-label="선택한 단지 정보">
    <div className="detail-grabber" aria-hidden="true" />
    <button type="button" className="detail-close" onClick={onClose} aria-label="닫기"><X size={19} aria-hidden="true" /></button>
    {onCollapse && building ? <button type="button" className="panel-collapse right" onClick={onCollapse} aria-label="상세 패널 접기" title="패널 접기">
      <ChevronsRight size={18} aria-hidden="true" />
    </button> : null}

    {!building ? <div className="detail-placeholder">
      <h2>마음에 드는 단지를 눌러보세요</h2>
      <p>지도 위 가격표를 누르면 최근 거래와 가격 흐름을 보여드려요.</p>
    </div> : wide ? <>
      <div className="wide-tools">
        <button type="button" className="ghost-btn" onClick={onToggleWide}><ArrowLeft size={16} aria-hidden="true" />간단히 보기</button>
        <Link className="ghost-btn" href={`/complex/${building.id}`} target="_blank"><ExternalLink size={16} aria-hidden="true" />새 창</Link>
      </div>
      <ComplexDetailView id={building.id} embedded />
    </> : <>
      <header className="detail-head">
        <h2>{building.name}</h2>
        <p><MapPin size={14} aria-hidden="true" />{building.address}</p>
        {facts.length > 0 ? <ul className="detail-facts">{facts.map((fact) => <li key={fact}>{fact}</li>)}</ul> : null}
        <div className="detail-actions">
          {onToggleWide ? <button type="button" className="detail-more" onClick={onToggleWide} aria-expanded={false}>단지 자세히 보기<ChevronRight size={16} aria-hidden="true" /></button>
            : <Link className="detail-more" href={`/complex/${building.id}`}>단지 자세히 보기<ChevronRight size={16} aria-hidden="true" /></Link>}
          <CompareButton buildingId={building.id} />
          <FavoriteButton buildingId={building.id} buildingName={building.name} />
        </div>
      </header>

      {areas.length > 1 ? <div className="area-filter">
        <div className="area-filter-head">
          <span id="area-filter-label">평수별로 보기</span>
          <div className="seg small" role="group" aria-label="평수 표시 방식">
            <button type="button" aria-pressed={areaChip === "type"} onClick={() => updateSettings({ areaChip: "type" })}>평형</button>
            <button type="button" aria-pressed={areaChip === "m2"} onClick={() => updateSettings({ areaChip: "m2" })}>㎡</button>
          </div>
        </div>
        <div className="chips-row" role="group" aria-labelledby="area-filter-label">
          <button type="button" className="chip" aria-pressed={area === null} onClick={() => setAreaPick(null)}>전체 <small>{allTrades.length}</small></button>
          {areas.map(([key, n]) => <button key={key} type="button" className="chip" aria-pressed={area === key}
            onClick={() => building && setAreaPick({ buildingId: building.id, view: areaChip, area: key })}>
            {groupLabel(key)} <small>{n}</small>
          </button>)}
        </div>
        {areaChip === "type" ? <p className="area-filter-note">평형은 전용면적으로 짐작한 값이라 실제 분양 평형과 1~2평 다를 수 있어요.</p> : null}
      </div> : null}

      {mode === "CURRENT" && latest ? <>
        <div className="price-hero">
          <span>{area !== null ? `${groupLabel(area)} ` : ""}최근 {TRANSACTION_LABELS[latest.transactionType]} 실거래가</span>
          <strong>{tradePrice(latest, eok)}</strong>
          <div className="price-hero-sub">
            <small>{areaLabel(latest.areaM2, unit)} · {floorLabel(latest.floor)} · {longDate.format(new Date(`${latest.contractDate}T00:00:00+09:00`))}</small>
            {change !== null ? <em className={`change-chip ${changeTone(change)}`}>직전 거래보다 {changeLabel(change)}</em> : null}
          </div>
        </div>
        <button type="button" className="time-travel-cta" onClick={onGoToPast}>
          <History size={20} aria-hidden="true" />
          <span><strong>그때라면?</strong><small>그때 그 돈이면 지금 얼마일지, 이 동네에서 보기</small></span>
          <ChevronRight size={18} aria-hidden="true" />
        </button>
        {latest.transactionType === "SALE" ? <Link className="time-travel-cta loan-cta" href={`/loan?${new URLSearchParams({ price: String(latest.priceKrw), region: building.regionCode, area: String(latest.areaM2), name: `${building.name} ${latest.areaM2}㎡ 최근 실거래가` })}`}>
          <Calculator size={20} aria-hidden="true" />
          <span><strong>대출 예상 한도</strong><small>공개된 규정으로 계산한 예상치예요</small></span>
          <ChevronRight size={18} aria-hidden="true" />
        </Link> : null}
      </> : null}

      {mode === "CURRENT" && listing && !latest && area === null ? <div className="price-hero unavailable">
        <span>최근 실거래가</span>
        <strong>거래 기록이 없어요</strong>
        <div className="price-hero-sub"><small>지금 고른 가격·면적 조건에서는 신고된 거래가 없어요.</small></div>
      </div> : null}

      {mode === "PAST" && candidate ? <div className="past-compare">
        <div className="past-compare-head">
          <span>그때 예산 안에서 거래된 집</span>
          <small>{candidate.confidence === "HIGH" ? "거래 기록 충분" : "거래 기록 적음"}</small>
        </div>
        <div className="price-bridge">
          <div><span>{monthLabel(historyMonth)}</span><strong>{eok(candidate.historicalPriceRange.median)}</strong><small>그때 거래 가운데값</small></div>
          <ArrowRight size={18} aria-hidden="true" />
          <div><span>요즘</span><strong>{candidate.currentComparablePriceRange ? eok(candidate.currentComparablePriceRange.median) : "기록 부족"}</strong><small>비슷한 크기 가운데값</small></div>
        </div>
        {candidate.changeRatePercent !== null
          ? <p className="compare-result"><em className={`change-chip ${changeTone(candidate.changeRatePercent)}`}>{changeLabel(candidate.changeRatePercent)}</em>그때보다 요즘 거래 가격이 이만큼 달라졌어요.</p>
          : <p className="compare-result">요즘 비슷한 크기 거래가 없어서 변화율은 계산하지 않았어요.</p>}
      </div> : null}

      {schools ? <AssignedSchools state={schools} onSelectSchool={onSelectSchool} /> : null}

      <section className="detail-section">
        <div className="section-head"><h3>가격 흐름</h3><span>실제 신고된 거래</span></div>
        <MapPriceChart trades={trades} mode={mode} selectedMonth={historyMonth} />
      </section>

      <section className="detail-section">
        <div className="section-head"><h3>최근 거래</h3><Link href={building ? `/complex/${building.id}#trades` : "#"}>전체 {trades.length}건 보기</Link></div>
        <div className="trade-table" role="table" aria-label="최근 실거래 내역">
          {trades.slice().sort((a, b) => b.contractDate.localeCompare(a.contractDate)).slice(0, 5).map((trade) => <div className="trade-row" role="row" key={trade.id}>
            <span><b>{shortDate(trade.contractDate)}</b><small>{areaLabel(trade.areaM2, unit)} · {floorLabel(trade.floor)}</small></span><strong>{tradePrice(trade, eok)}</strong>
          </div>)}
          {trades.length === 0 ? <div className="trade-empty">이 조건으로는 거래 기록이 없어요.</div> : null}
        </div>
      </section>

      {mode === "PAST" ? <div className="data-caution"><CircleAlert size={16} aria-hidden="true" /><p><strong>알아두세요</strong>그때 예산 안에서 거래가 신고됐다는 뜻이에요. 당시 실제로 매물이 있었는지, 대출이 됐을지는 보장하지 않아요.</p></div> : null}
      <p className="data-footnote">
        {`기준일 ${dataAsOf ?? "-"} · 국토교통부 실거래가 공개시스템(공공데이터포털) · 위치: 브이월드 지오코더 · 매매 기준`}
        <br />거래가 없으면 가격을 짐작해서 채우지 않고 “기록 부족”으로 보여드려요.
      </p>
    </>}
  </aside>;
}
