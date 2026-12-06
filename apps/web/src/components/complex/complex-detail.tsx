"use client";

import dynamic from "next/dynamic";
import Link from "next/link";
import { ArrowLeft, Calculator, ChevronRight, CircleAlert, ExternalLink, Footprints, GraduationCap, History, Maximize2, MessagesSquare, Share2 } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { CompareButton, FavoriteButton } from "@/components/account/save-button";
import AppHeader from "@/components/shell/app-header";
import CartLink from "@/components/compare/cart-link";
import { getBuildingSchools, getSchools } from "@/lib/api";
import { createShare, getComplex, getComplexSeries, getComplexTrades, type ComplexDetail as Detail, type PriceCard, type SeriesPoint, type TradePage, type TradeRow } from "@/lib/complex";
import { areaLabel, dayLabel, eok, floorLabel, fullMoney, koreanMoney, pyeong } from "@/lib/format";
import { useSettings } from "@/lib/settings";
import type { BuildingSchoolsResponse, SchoolPin } from "@/lib/types";

const ComplexChart = dynamic(() => import("@/components/complex/complex-chart"), { ssr: false, loading: () => <div className="chart-empty">그래프를 그리는 중…</div> });

type Kind = "SALE" | "JEONSE";
type Period = "3y" | "all";
const FIRST_PAGE = 10;
const MORE_PAGE = 20;
const LEVEL: Record<SchoolPin["level"], string> = { ELEMENTARY: "초", MIDDLE: "중", HIGH: "고" };

/** 직선거리 → 걸어서 몇 분(추정). 길이 굽는 만큼 1.3배, 분당 75m(어른 보통 걸음). */
export function walkMinutes(meters: number) {
  return Math.max(1, Math.round((meters * 1.3) / 75));
}
function distanceMeters(a: { lat: number; lng: number }, b: { lat: number; lng: number }) {
  const R = 6_371_000;
  const dLat = ((b.lat - a.lat) * Math.PI) / 180;
  const dLng = ((b.lng - a.lng) * Math.PI) / 180;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos((a.lat * Math.PI) / 180) * Math.cos((b.lat * Math.PI) / 180) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

function Badges({ t }: { t: TradeRow }) {
  const list: Array<[string, string]> = [];
  if (t.canceled) list.push(["cancel", "취소"]);
  if (t.registeredOn) list.push(["registered", "등기"]);
  if (t.dealKind === "직거래") list.push(["direct", "직거래"]);
  if (t.contractKind === "갱신") list.push(["renew", "갱신"]);
  if (!list.length) return null;
  return <span className="trade-badges">{list.map(([k, l]) => <i key={k} className={`badge ${k}`}>{l}</i>)}</span>;
}

function price(t: TradeRow) {
  if (t.tradeType === "MONTHLY") return `${eok(t.priceKrw)} / 월 ${fullMoney.format(t.monthlyRentKrw / 10_000)}만`;
  return koreanMoney(t.priceKrw).replace(/원$/, "");
}

function PriceCardView({ card, kind, unit, dataAsOf }: { card: PriceCard; kind: Kind; unit: "m2" | "py"; dataAsOf: string | null }) {
  const l = card.latest;
  return <section className="cx-price" aria-label="대표 가격">
    <span className="cx-price-label">최근 {kind === "SALE" ? "매매" : "전세"} 거래</span>
    <strong className="cx-price-value">{koreanMoney(l.priceKrw)}</strong>
    <p className="cx-price-meta">{dayLabel(l.contractDate, true)} · {floorLabel(l.floor ?? 0)} · {areaLabel(l.areaM2, unit)}{l.canceled ? " · 취소된 거래" : ""}</p>
    {card.diffFromMaxKrw != null && card.maxPriceKrw != null ? <p className="cx-price-line">
      {card.diffFromMaxKrw === 0 ? "같은 면적 최고가와 같아요" : <>{"같은 면적 최고가 대비"} <b className={card.diffFromMaxKrw < 0 ? "down" : "up"}>{card.diffFromMaxKrw < 0 ? "▼ " : "▲ "}{eok(Math.abs(card.diffFromMaxKrw))}</b></>}
      <small> (최고 {eok(card.maxPriceKrw)} · {card.maxPriceDate ? dayLabel(card.maxPriceDate, true) : "-"})</small>
    </p> : null}
    {card.median3mKrw != null ? <p className="cx-price-line sub">같은 면적 최근 3개월 가운데값 {eok(card.median3mKrw)} <small>({card.median3mCount}건)</small></p> : null}
    <p className="source-line">출처: 국토교통부 실거래가 공개시스템 · 확인일 {dataAsOf ?? "-"} · 실제 신고된 거래(관측값)</p>
  </section>;
}

/** embedded: 지도 오른쪽 넓힌 패널 안에서 쓸 때. 머리줄·"지도로" 링크 없이 내용만. */
export default function ComplexDetailView({ id, embedded = false }: { id: string; embedded?: boolean }) {
  const { unit } = useSettings();
  const [detail, setDetail] = useState<Detail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [kind, setKind] = useState<Kind>("SALE");
  const [areas, setAreas] = useState<number[]>([]);
  const [period, setPeriod] = useState<Period>("3y");
  const [tablePeriod, setTablePeriod] = useState<"1y" | "3y" | "all">("all");
  const [sort, setSort] = useState<"recent" | "price">("recent");
  const [series, setSeries] = useState<SeriesPoint[] | null>(null);
  const [rows, setRows] = useState<TradeRow[]>([]);
  const [total, setTotal] = useState(0);
  const [loadingMore, setLoadingMore] = useState(false);
  const [picked, setPicked] = useState<SeriesPoint | null>(null);
  const [assigned, setAssigned] = useState<BuildingSchoolsResponse | null>(null);
  const [nearby, setNearby] = useState<Array<SchoolPin & { meters: number }> | null>(null);
  const [shareState, setShareState] = useState<string | null>(null);

  useEffect(() => {
    const c = new AbortController();
    getComplex(id, c.signal).then((d) => {
      setDetail(d);
      if (!d.sale && d.jeonse) setKind("JEONSE");
    }).catch((e) => { if (!c.signal.aborted) setError(e instanceof Error ? e.message : "단지를 불러오지 못했어요."); });
    return () => c.abort();
  }, [id]);

  useEffect(() => {
    const c = new AbortController();
    getComplexSeries(id, { type: kind, areas, period }, c.signal).then((s) => setSeries(s.points)).catch(() => { if (!c.signal.aborted) setSeries([]); });
    return () => c.abort();
  }, [id, kind, areas, period]);

  // 거래 표: 조건이 바뀌면 처음 10건부터 다시
  useEffect(() => {
    const c = new AbortController();
    getComplexTrades(id, { type: kind, areas, period: tablePeriod, sort, page: 0, size: FIRST_PAGE }, c.signal)
      .then((p: TradePage) => { setRows(p.items); setTotal(p.total); })
      .catch(() => { if (!c.signal.aborted) { setRows([]); setTotal(0); } });
    return () => c.abort();
  }, [id, kind, areas, tablePeriod, sort]);

  // 학교: 통학구역 배정 초등 + 반경 1km 안 초·중·고(직선거리 기준)
  useEffect(() => {
    const info = detail?.info;
    if (!info || info.latitude == null || info.longitude == null) return;
    const c = new AbortController();
    getBuildingSchools(info.id, c.signal).then(setAssigned).catch(() => undefined);
    const dLat = 0.009, dLng = 0.0113;
    const bbox = [info.longitude - dLng, info.latitude - dLat, info.longitude + dLng, info.latitude + dLat].join(",");
    getSchools(bbox, c.signal, "ELEMENTARY,MIDDLE,HIGH").then((r) => {
      const here = { lat: info.latitude!, lng: info.longitude! };
      setNearby(r.schools.map((s) => ({ ...s, meters: distanceMeters(here, s) })).filter((s) => s.meters <= 1000).sort((a, b) => a.meters - b.meters).slice(0, 8));
    }).catch(() => { if (!c.signal.aborted) setNearby([]); });
    return () => c.abort();
  }, [detail?.info]);

  // 더보기: 10건 단위 페이지를 두 개(20건) 이어 받는다. 무한스크롤은 쓰지 않는다.
  const loadMore = useCallback(async () => {
    setLoadingMore(true);
    try {
      const first = Math.floor(rows.length / FIRST_PAGE);
      const pages = await Promise.all([first, first + 1].map((page) =>
        getComplexTrades(id, { type: kind, areas, period: tablePeriod, sort, page, size: FIRST_PAGE })));
      const seen = new Set(rows.map((r) => r.id));
      setRows([...rows, ...pages.flatMap((p) => p.items).filter((r) => !seen.has(r.id))]);
      setTotal(pages[0].total);
    } finally {
      setLoadingMore(false);
    }
  }, [areas, id, kind, rows, sort, tablePeriod]);

  const card = kind === "SALE" ? detail?.sale : detail?.jeonse;
  const areaList = useMemo(() => (detail?.areas ?? []).filter((a) => (kind === "SALE" ? a.saleCount : a.jeonseCount) > 0), [detail, kind]);

  async function share() {
    if (!detail) return;
    setShareState("만드는 중…");
    try {
      const { id: shareId } = await createShare("COMPLEX", {
        complexId: detail.info.id, name: detail.info.name, region: `${detail.info.regionName} ${detail.info.umdName ?? ""}`.trim(),
        latest: card ? { priceKrw: card.latest.priceKrw, date: card.latest.contractDate, areaM2: card.latest.areaM2, tradeType: kind } : null,
        dataAsOf: detail.dataAsOf,
      });
      const url = `${window.location.origin}/s/${shareId}`;
      if (navigator.share) await navigator.share({ title: detail.info.name, url }).catch(() => undefined);
      else await navigator.clipboard.writeText(url);
      setShareState("링크를 복사했어요");
    } catch {
      setShareState("공유 링크를 만들지 못했어요");
    }
  }

  if (error && embedded) return <div className="notice-box" role="alert"><CircleAlert size={18} aria-hidden="true" />{error}</div>;
  if (!detail && embedded) return <div className="cx-embedded" aria-busy="true"><div className="skeleton-block" /><div className="skeleton-block short" /></div>;
  if (error) return <div className="screen"><AppHeader /><main className="screen-main"><div className="notice-box" role="alert"><CircleAlert size={18} aria-hidden="true" />{error} <Link href="/">지도로 돌아가기</Link></div></main></div>;
  if (!detail) return <div className="screen"><AppHeader /><main className="screen-main" aria-busy="true"><div className="skeleton-block" /><div className="skeleton-block short" /></main></div>;

  const info = detail.info;
  const thenHref = (p?: SeriesPoint) => `/then?${new URLSearchParams({
    complex: info.id, name: info.name, region: info.regionCode,
    ...(p ? { month: p.date.slice(0, 7), price: String(p.priceKrw), area: String(p.areaM2) } : card ? { area: String(card.latest.areaM2) } : {}),
  })}`;
  const compareHref = (p?: SeriesPoint) => `/compare?${new URLSearchParams({
    complex: info.id, name: info.name,
    ...(p ? { month: p.date.slice(0, 7), price: String(p.priceKrw), area: String(p.areaM2) } : card ? { area: String(card.latest.areaM2), month: `${new Date().getFullYear() - 5}-${String(new Date().getMonth() + 1).padStart(2, "0")}` } : {}),
  })}`;

  const Outer = embedded ? "div" : "main";
  return <div className={embedded ? "cx-embedded" : "screen complex-screen"}>
    {embedded ? null : <AppHeader />}
    <Outer className={embedded ? "cx-embedded-body" : "screen-main"} id={embedded ? undefined : "main"}>
      {embedded ? null : <nav className="crumbs"><Link href={`/?building=${info.id}${info.latitude ? `&lat=${info.latitude}&lng=${info.longitude}` : ""}`}><ArrowLeft size={16} aria-hidden="true" />지도</Link></nav>}
      <header className="cx-head">
        {embedded ? <h2 className="cx-title">{info.name}</h2> : <h1>{info.name}</h1>}
        <p>{[info.regionName, info.umdName, info.builtYear ? `${info.builtYear}년 준공` : null].filter(Boolean).join(" · ")}</p>
        <div className="cx-head-actions">
          <FavoriteButton buildingId={info.id} buildingName={info.name} />
          <CompareButton buildingId={info.id} />
          <button type="button" className="ghost-btn" onClick={share}><Share2 size={16} aria-hidden="true" />공유</button>
          <CartLink />
        </div>
        {shareState ? <p className="small-status" role="status">{shareState}</p> : null}
      </header>

      <div className="seg" role="group" aria-label="거래 종류">
        <button type="button" aria-pressed={kind === "SALE"} onClick={() => { setKind("SALE"); setAreas([]); setPicked(null); }}>매매 {fullMoney.format(detail.saleCount)}건</button>
        <button type="button" aria-pressed={kind === "JEONSE"} onClick={() => { setKind("JEONSE"); setAreas([]); setPicked(null); }}>전세 {fullMoney.format(detail.jeonseCount)}건</button>
      </div>

      {card ? <PriceCardView card={card} kind={kind} unit={unit} dataAsOf={detail.dataAsOf} />
        : <section className="cx-price empty"><strong>{kind === "SALE" ? "매매" : "전세"} 거래 기록이 아직 없어요</strong>
          <p className="source-line">{kind === "JEONSE" ? "전세 실거래는 국토교통부 전월세 자료가 연결되면 보여 드려요. 가격을 짐작해서 채우지 않아요." : "가격을 짐작해서 채우지 않아요."}</p></section>}

      {areaList.length > 0 ? <div className="chips-row" role="group" aria-label="면적 고르기">
        <button type="button" className="chip" aria-pressed={areas.length === 0} onClick={() => setAreas([])}>전체</button>
        {areaList.map((a) => {
          const on = areas.includes(a.areaM2);
          return <button type="button" className="chip" key={a.areaM2} aria-pressed={on}
            onClick={() => setAreas(on ? areas.filter((x) => x !== a.areaM2) : [...areas, a.areaM2])}>
            {unit === "py" ? <>전용 {pyeong(a.areaM2)}평 <small>{a.areaM2}㎡</small></> : <>{a.areaM2}㎡ <small>전용 {pyeong(a.areaM2)}평</small></>}
          </button>;
        })}
      </div> : null}

      <section className="cx-section" aria-labelledby="cx-graph">
        <div className="cx-section-head">
          <h2 id="cx-graph">가격 흐름</h2>
          <div className="seg small" role="group" aria-label="기간">
            <button type="button" aria-pressed={period === "3y"} onClick={() => setPeriod("3y")}>3년</button>
            <button type="button" aria-pressed={period === "all"} onClick={() => setPeriod("all")}>전체 기간</button>
          </div>
        </div>
        {series ? <ComplexChart points={series} kind={kind} onPick={setPicked} label={`${info.name} ${kind === "SALE" ? "매매" : "전세"} 실거래 ${series.length}건 그래프. 점마다 거래 하나, 선은 달마다 가운데값`} /> : <div className="chart-empty">불러오는 중…</div>}
        <p className="hint">{"점을 누르면 그때 가격으로 \u2018그때라면?\u2019을 계산해요. 선은 달마다 가운데값이에요."}</p>
        {picked ? <div className="picked" role="status">
          <p>그때는 <b>{koreanMoney(picked.priceKrw)}</b> <small>({dayLabel(picked.date, true)} · {areaLabel(picked.areaM2, unit)}{picked.floor != null ? ` · ${floorLabel(picked.floor)}` : ""})</small></p>
          <Link className="primary-btn" href={compareHref(picked)}><History size={18} aria-hidden="true" />그때라면?</Link>
        </div> : null}
      </section>

      <section className="cx-section" id="trades" aria-labelledby="cx-trades">
        <div className="cx-section-head">
          <h2 id="cx-trades">실거래</h2>
          <label className="select-inline"><span className="sr-only">정렬</span>
            <select value={sort} onChange={(e) => setSort(e.target.value as "recent" | "price")}><option value="recent">최신순</option><option value="price">금액순</option></select>
          </label>
        </div>
        <div className="seg small" role="group" aria-label="표 기간">
          {(["1y", "3y", "all"] as const).map((p) => <button key={p} type="button" aria-pressed={tablePeriod === p} onClick={() => setTablePeriod(p)}>{p === "1y" ? "1년" : p === "3y" ? "3년" : "전체"}</button>)}
        </div>
        <table className="trade-tbl">
          <caption className="sr-only">{info.name} 실거래 표</caption>
          <thead><tr><th scope="col">계약일</th><th scope="col">면적·층</th><th scope="col" className="num">금액</th></tr></thead>
          <tbody>
            {rows.map((t) => <tr key={t.id} className={t.canceled ? "canceled" : ""}>
              <td>{t.contractDate.replaceAll("-", ".")}</td>
              <td>{areaLabel(t.areaM2, unit)}<br /><small>{t.floor != null ? floorLabel(t.floor) : "-"}</small></td>
              <td className="num"><b>{price(t)}</b><Badges t={t} /></td>
            </tr>)}
            {rows.length === 0 ? <tr><td colSpan={3} className="empty">이 조건으로는 거래 기록이 없어요.</td></tr> : null}
          </tbody>
        </table>
        <p className="count-line">전체 {fullMoney.format(total)}건 중 {fullMoney.format(rows.length)}건</p>
        <div className="row-actions">
          {rows.length < total ? <button type="button" className="ghost-btn wide" onClick={loadMore} disabled={loadingMore}>{loadingMore ? "불러오는 중…" : `더보기 (${Math.min(MORE_PAGE, total - rows.length)}건)`}</button> : null}
          {total > FIRST_PAGE ? <Link className="ghost-btn wide" href={`/complex/${info.id}/trades?type=${kind}${areas.length ? `&areas=${areas.join(",")}` : ""}`}><Maximize2 size={16} aria-hidden="true" />전체 거래 크게 보기</Link> : null}
        </div>
        <p className="source-line">배지: 취소(신고 후 해제) · 등기(등기 완료일 있음) · 직거래(중개 없이) · 갱신(전월세 갱신 계약). 출처: 국토교통부 실거래가 공개시스템 · 확인일 {detail.dataAsOf ?? "-"}</p>
      </section>

      <section className="cx-section" aria-labelledby="cx-school">
        <div className="cx-section-head"><h2 id="cx-school"><GraduationCap size={20} aria-hidden="true" />걸어서 갈 수 있는 학교</h2></div>
        {assigned?.schools.length ? <p className="hint">통학구역 배정 초등학교: {assigned.schools.map((a) => a.school.name).join(", ")}{assigned.nearBoundary ? " (구역 경계 근처라 교육청 확인 필요)" : ""}</p> : null}
        {nearby === null ? <div className="skeleton-block short" /> : nearby.length === 0 ? <p className="hint">1km 안에서 확인된 학교가 없어요.</p> : <ul className="school-list">
          {nearby.map((s) => <li key={s.id}><Link href={`/school/${s.id}`}>
            <span className="school-name">{s.name}</span>
            <span className="school-tags">
              {s.foundingType ? <i className="badge">{s.foundingType}</i> : null}
              <i className="badge soft">{LEVEL[s.level]}</i>
              {s.innovation ? <i className="badge innov">혁신학교</i> : null}
            </span>
            <span className="school-walk"><Footprints size={15} aria-hidden="true" />걸어서 약 {walkMinutes(s.meters)}분 <small>(직선 {fullMoney.format(Math.round(s.meters / 10) * 10)}m)</small></span>
            <ChevronRight size={18} aria-hidden="true" />
          </Link></li>)}
        </ul>}
        <p className="source-line">학교 위치: 전국초중등학교위치표준데이터{assigned?.dataAsOf ? ` · ${assigned.dataAsOf.slice(0, 4)}년 기준` : ""}. 걸어서 몇 분은 직선거리×1.3을 분당 75m로 나눈 추정이에요. 가까운 학교가 배정 학교라는 뜻은 아니에요. 학교 순위는 보여 드리지 않아요.</p>
      </section>

      <section className="cx-section then-card" aria-labelledby="cx-then">
        <h2 id="cx-then">그때라면?</h2>
        <p>이 집을 그때 샀다면 vs 전세로 살며 투자했다면? 같은 돈·같은 기간으로 숫자를 나란히 보여 드려요.</p>
        <div className="row-actions">
          <Link className="primary-btn" href={compareHref()}><History size={18} aria-hidden="true" />이 단지로 계산해 보기</Link>
          <Link className="ghost-btn" href={thenHref()}>그때 이 돈으로 살 수 있던 곳</Link>
        </div>
      </section>

      <section className="cx-section link-list">
        {card && kind === "SALE" ? <Link href={`/loan?${new URLSearchParams({ price: String(card.latest.priceKrw), region: info.regionCode, area: String(card.latest.areaM2), name: `${info.name} ${card.latest.areaM2}㎡ 최근 실거래가` })}`}>
          <Calculator size={20} aria-hidden="true" /><span><strong>대출 예상 한도 보기</strong><small>공개된 규정으로 계산한 예상치예요</small></span><ChevronRight size={18} aria-hidden="true" />
        </Link> : null}
        <Link href={`/community?complex=${info.id}`}><MessagesSquare size={20} aria-hidden="true" /><span><strong>이 단지 이야기</strong><small>이웃 게시판</small></span><ChevronRight size={18} aria-hidden="true" /></Link>
        <Link href={`/community/verify?${new URLSearchParams({ building: info.id, name: info.name })}`}><span className="dot" aria-hidden="true" /><span><strong>내 단지 인증하기</strong><small>우리 단지 게시판에 글을 쓰려면</small></span><ChevronRight size={18} aria-hidden="true" /></Link>
        <a href={detail.sourceUrl} target="_blank" rel="noreferrer"><ExternalLink size={20} aria-hidden="true" /><span><strong>국토교통부 실거래가 공개시스템</strong><small>원자료 직접 확인</small></span><ChevronRight size={18} aria-hidden="true" /></a>
      </section>
    </Outer>
  </div>;
}
