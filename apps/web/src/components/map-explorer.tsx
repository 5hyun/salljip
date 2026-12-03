"use client";

import dynamic from "next/dynamic";
import Link from "next/link";
import { BookOpen, Calculator, ChevronDown, ChevronRight, CircleAlert, ExternalLink, History, LoaderCircle, MapPin, Search, X } from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore, useTransition } from "react";
import BrandMark from "@/components/brand-mark";
import DetailPanel from "@/components/detail-panel";
import FilterBar from "@/components/filter-bar";
import SchoolPanel, { type Loadable } from "@/components/school-panel";
import { getBuildingSchools, getMapListings, getRegionPrice, getSchoolBuildings, getSchools, getTrades, searchHistoricalOptions } from "@/lib/api";
import { TRANSACTION_LABELS, changeLabel, changeTone, compactMoney, floorLabel, fullMoney, koreanMoney, monthLabel, percentChange, shortDate, tradePrice } from "@/lib/format";
import type {
  Building,
  BuildingSchoolsResponse,
  HistoricalResponse,
  MapFilters,
  MapListing,
  MapMarkerItem,
  MapMode,
  MapStyleId,
  MapViewport,
  RegionPrice,
  SchoolBuildingsResponse,
  SchoolPin,
  SearchForm,
  Trade,
} from "@/lib/types";
import { PROPERTY_TYPE_LABEL } from "@/lib/types";

const RealEstateMap = dynamic(() => import("@/components/real-estate-map"), {
  ssr: false,
  loading: () => <div className="map-stage-loading"><LoaderCircle className="spin" size={18} aria-hidden="true" /> 지도를 준비하는 중…</div>,
});

const INITIAL_FILTERS: MapFilters = {
  regionCode: "11350",
  transactionType: "SALE",
  priceMin: 0,
  priceMax: 1_500_000_000,
  areaMin: 40,
  areaMax: 85,
};

const INITIAL_HISTORY: SearchForm = {
  regionCode: "11350",
  date: "2021-11",
  equityKrw: 300_000_000,
  loanKrw: 500_000_000,
  areaMin: 40,
  areaMax: 85,
  acquisitionCostKrw: 12_000_000,
};

const HISTORY_FIRST_MONTH = "2018-01";
const HISTORY_LAST_MONTH = "2026-11";
// 목록은 이만큼만 그린다. 나머지는 지도를 확대하면 보인다.
const LIST_LIMIT = 100;
type SheetSize = "peek" | "half" | "full";
const NEXT_SHEET: Record<SheetSize, SheetSize> = { peek: "half", half: "full", full: "peek" };

function monthToIndex(value: string) {
  const [year, month] = value.split("-").map(Number);
  return year * 12 + month - 1;
}

function indexToMonth(value: number) {
  const year = Math.floor(value / 12);
  const month = (value % 12) + 1;
  return `${year}-${String(month).padStart(2, "0")}`;
}

function listingPriceValue(listing: MapListing, which: "latest" | "previous") {
  const trade = which === "latest" ? listing.latestTrade : listing.previousTrade;
  if (!trade) return null;
  return trade.transactionType === "MONTHLY" ? trade.monthlyRentKrw : trade.priceKrw;
}

type SortId = "recent" | "priceAsc" | "priceDesc" | "change";
const SORT_LABELS: Record<MapMode, Array<[SortId, string]>> = {
  CURRENT: [["recent", "최근 거래순"], ["priceAsc", "낮은 가격순"], ["priceDesc", "높은 가격순"], ["change", "변동 큰 순"]],
  PAST: [["priceAsc", "낮은 가격순"], ["priceDesc", "높은 가격순"], ["change", "많이 오른 순"]],
};

// 한국부동산원 시도별 아파트 시세. 표본조사 값이라 실거래가와 따로 보여준다.
function RegionPriceCard({ price }: { price: RegionPrice }) {
  const [open, setOpen] = useState(false);
  const delta = (now: number | null, prev: number | null) => {
    if (now === null || prev === null || now === prev) return null;
    const diff = now - prev;
    return <em className={`change-chip ${diff > 0 ? "up" : "down"}`}>{diff > 0 ? "▲" : "▼"} {koreanMoney(Math.abs(diff))}</em>;
  };
  return <section className="region-price" aria-label={`${price.label} 아파트 시세`}>
    <header>
      <strong>{price.label} 아파트 시세</strong>
      <span>{monthLabel(price.month)}</span>
      <button type="button" aria-expanded={open} aria-label="이 시세는 어떤 자료인가요?" onClick={() => setOpen((value) => !value)}><CircleAlert size={14} aria-hidden="true" /></button>
    </header>
    <dl>
      <div><dt>중위</dt><dd>{price.medianKrw === null ? "-" : koreanMoney(price.medianKrw)}{delta(price.medianKrw, price.previousMedianKrw)}</dd></div>
      <div><dt>평균</dt><dd>{price.meanKrw === null ? "-" : koreanMoney(price.meanKrw)}{delta(price.meanKrw, price.previousMeanKrw)}</dd></div>
    </dl>
    {open
      ? <p>{price.note} 전월({price.previousMonth ? monthLabel(price.previousMonth) : "-"}) 대비 변화예요. <a href={price.sourceUrl} target="_blank" rel="noopener noreferrer">{price.source} <ExternalLink size={11} aria-hidden="true" /></a></p>
      : <small>한국부동산원 · 표본조사 시세</small>}
  </section>;
}

function subscribeMobile(callback: () => void) {
  const query = window.matchMedia("(max-width: 900px)");
  query.addEventListener("change", callback);
  return () => query.removeEventListener("change", callback);
}

function getMobileSnapshot() {
  return window.matchMedia("(max-width: 900px)").matches;
}

function getMobileServerSnapshot() {
  return false;
}

// 첫 방문 안내를 봤는지 브라우저에 기억한다. 저장소를 못 쓰는 환경에서는 이번 방문 동안만 기억한다.
const WELCOME_KEY = "salljip:welcome-seen";
const welcomeListeners = new Set<() => void>();
let welcomeSeenThisVisit = false;

function subscribeWelcome(callback: () => void) {
  welcomeListeners.add(callback);
  return () => { welcomeListeners.delete(callback); };
}

function getWelcomeSeen() {
  if (welcomeSeenThisVisit) return true;
  try {
    return window.localStorage.getItem(WELCOME_KEY) === "1";
  } catch {
    return false;
  }
}

function getWelcomeSeenOnServer() {
  return true;
}

function markWelcomeSeen() {
  welcomeSeenThisVisit = true;
  try {
    window.localStorage.setItem(WELCOME_KEY, "1");
  } catch {
    // 저장하지 못해도 이번 방문에서는 다시 띄우지 않는다.
  }
  welcomeListeners.forEach((listener) => listener());
}

export default function MapExplorer() {
  const [mode, setMode] = useState<MapMode>("CURRENT");
  const [filters, setFilters] = useState(INITIAL_FILTERS);
  const [historyForm, setHistoryForm] = useState(INITIAL_HISTORY);
  const [listings, setListings] = useState<MapListing[]>([]);
  const [historyResult, setHistoryResult] = useState<HistoricalResponse | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [selectedTrades, setSelectedTrades] = useState<Trade[]>([]);
  // 학교 카드에서 고른 건물은 지금 조건·화면 목록에 없어도 상세를 보여준다.
  const [pinnedBuilding, setPinnedBuilding] = useState<Building | null>(null);
  const pinnedIdRef = useRef<string | null>(null);
  const [schools, setSchools] = useState<SchoolPin[]>([]);
  const [showSchools, setShowSchools] = useState(true);
  const [regionPrice, setRegionPrice] = useState<RegionPrice | null>(null);
  const [sort, setSort] = useState<SortId>("recent");
  const [selectedSchool, setSelectedSchool] = useState<SchoolPin | null>(null);
  const [buildingSchools, setBuildingSchools] = useState<Loadable<BuildingSchoolsResponse> & { id: string } | null>(null);
  const [schoolBuildings, setSchoolBuildings] = useState<Loadable<SchoolBuildingsResponse> & { id: string } | null>(null);
  const [focus, setFocus] = useState<{ lat: number; lng: number; key: number } | null>(null);
  const [viewport, setViewport] = useState<MapViewport | null>(null);
  const [sheet, setSheet] = useState<SheetSize>("peek");
  const [detailOpen, setDetailOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState("");
  const [mapStyle, setMapStyle] = useState<MapStyleId>("NORMAL");
  const [error, setError] = useState<string | null>(null);
  const [isPending, startTransition] = useTransition();
  const isMobile = useSyncExternalStore(subscribeMobile, getMobileSnapshot, getMobileServerSnapshot);
  const welcomeSeen = useSyncExternalStore(subscribeWelcome, getWelcomeSeen, getWelcomeSeenOnServer);
  const searchInputRef = useRef<HTMLInputElement>(null);

  const candidates = useMemo(() => historyResult?.results ?? [], [historyResult]);
  const normalizedQuery = searchQuery.trim().toLocaleLowerCase("ko-KR");
  const visibleListings = useMemo(() => normalizedQuery
    ? listings.filter((listing) => `${listing.building.name} ${listing.building.address}`.toLocaleLowerCase("ko-KR").includes(normalizedQuery))
    : listings, [listings, normalizedQuery]);
  const visibleCandidates = useMemo(() => normalizedQuery
    ? candidates.filter((candidate) => `${candidate.building.name} ${candidate.building.address}`.toLocaleLowerCase("ko-KR").includes(normalizedQuery))
    : candidates, [candidates, normalizedQuery]);
  const selectedListing = listings.find((listing) => listing.building.id === selectedId)
    ?? (pinnedBuilding && pinnedBuilding.id === selectedId
      ? { building: pinnedBuilding, latestTrade: null, previousTrade: null, observedTradeCount: 0, dataAsOf: "", sourceStatus: "NO_MATCHING_TRADE" }
      : null);
  const selectedCandidate = candidates.find((candidate) => candidate.building.id === selectedId) ?? null;
  const realDataAsOf = listings.find((listing) => listing.dataAsOf)?.dataAsOf;

  const sortedListings = useMemo(() => {
    const items = [...visibleListings];
    const price = (listing: MapListing) => listingPriceValue(listing, "latest");
    const change = (listing: MapListing) => percentChange(price(listing) ?? 0, listingPriceValue(listing, "previous"));
    if (sort === "priceAsc") items.sort((a, b) => (price(a) ?? Infinity) - (price(b) ?? Infinity));
    else if (sort === "priceDesc") items.sort((a, b) => (price(b) ?? -1) - (price(a) ?? -1));
    else if (sort === "change") items.sort((a, b) => Math.abs(change(b) ?? 0) - Math.abs(change(a) ?? 0));
    else items.sort((a, b) => (b.latestTrade?.contractDate ?? "").localeCompare(a.latestTrade?.contractDate ?? ""));
    return items;
  }, [sort, visibleListings]);
  const sortedCandidates = useMemo(() => {
    const items = [...visibleCandidates];
    if (sort === "priceDesc") items.sort((a, b) => b.historicalPriceRange.median - a.historicalPriceRange.median);
    else if (sort === "change") items.sort((a, b) => (b.changeRatePercent ?? -Infinity) - (a.changeRatePercent ?? -Infinity));
    else items.sort((a, b) => a.historicalPriceRange.median - b.historicalPriceRange.median);
    return items;
  }, [sort, visibleCandidates]);
  const sortOptions = SORT_LABELS[mode];
  const activeSort = sortOptions.some(([id]) => id === sort) ? sort : sortOptions[0][0];

  const markers = useMemo<MapMarkerItem[]>(() => {
    if (mode === "CURRENT") {
      return visibleListings.map((listing) => ({
        id: listing.building.id,
        name: listing.building.name,
        longitude: listing.building.longitude,
        latitude: listing.building.latitude,
        primaryPrice: listing.latestTrade?.priceKrw ?? null,
        monthlyRentKrw: listing.latestTrade?.monthlyRentKrw ?? 0,
        changeRatePercent: percentChange(listingPriceValue(listing, "latest") ?? 0, listingPriceValue(listing, "previous")),
        eligible: false,
        confidence: listing.latestTrade && listing.observedTradeCount > 1 ? "HIGH" : "LOW",
      }));
    }
    return visibleCandidates.map((candidate) => ({
      id: candidate.building.id,
      name: candidate.building.name,
      longitude: candidate.building.longitude,
      latitude: candidate.building.latitude,
      primaryPrice: candidate.historicalPriceRange.median,
      monthlyRentKrw: 0,
      changeRatePercent: candidate.changeRatePercent,
      eligible: true,
      confidence: candidate.confidence,
    }));
  }, [mode, visibleCandidates, visibleListings]);

  // 새 조회가 시작되면 이전 조회를 취소한다. 늦게 도착한 옛 응답이 최신 마커를 덮어쓰지 않게 한다.
  const currentRequestRef = useRef<AbortController | null>(null);
  const loadCurrent = useCallback((nextFilters: MapFilters, bbox?: string) => {
    currentRequestRef.current?.abort();
    const controller = new AbortController();
    currentRequestRef.current = controller;
    startTransition(async () => {
      try {
        const data = await getMapListings(nextFilters, bbox, controller.signal);
        if (controller.signal.aborted) return;
        setListings(data);
        setError(null);
        setSelectedId((current) => current !== null && (current === pinnedIdRef.current || data.some((item) => item.building.id === current)) ? current : data[0]?.building.id ?? null);
      } catch (cause) {
        if (controller.signal.aborted) return;
        setError(cause instanceof Error ? `${cause.message} 조건을 확인하고 다시 시도해 주세요.` : "현재 지도 데이터를 불러오지 못했습니다. 다시 시도해 주세요.");
      }
    });
  }, []);

  const loadHistory = useCallback((nextForm: SearchForm) => {
    startTransition(async () => {
      try {
        const data = await searchHistoricalOptions(nextForm);
        setHistoryResult(data);
        setError(null);
        setSelectedId((current) => data.results.some((item) => item.building.id === current) ? current : data.results[0]?.building.id ?? null);
      } catch (cause) {
        setError(cause instanceof Error ? `${cause.message} 날짜·예산·면적을 확인해 주세요.` : "과거 지도를 불러오지 못했습니다. 다시 시도해 주세요.");
      }
    });
  }, []);

  useEffect(() => {
    loadCurrent(INITIAL_FILTERS);
  }, [loadCurrent]);

  useEffect(() => {
    if (!selectedId) return;
    const type = mode === "PAST" ? "SALE" : filters.transactionType;
    getTrades(selectedId, type).then(setSelectedTrades).catch(() => setSelectedTrades([]));
  }, [filters.transactionType, mode, selectedId]);

  useEffect(() => {
    if (!viewport || mode !== "CURRENT") return;
    const timer = window.setTimeout(() => loadCurrent(filters, viewport.bbox), 280);
    return () => window.clearTimeout(timer);
  }, [filters, loadCurrent, mode, viewport]);

  // 시도 시세: 지역이 바뀔 때만 다시 받는다. 실패하면 카드를 숨긴다.
  useEffect(() => {
    const controller = new AbortController();
    getRegionPrice(filters.regionCode, controller.signal)
      .then((data) => setRegionPrice(data.available ? data.price : null))
      .catch(() => { if (!controller.signal.aborted) setRegionPrice(null); });
    return () => controller.abort();
  }, [filters.regionCode]);

  // 초등학교 핀. 실패해도 지도 탐색은 그대로 둔다.
  useEffect(() => {
    if (!viewport || mode !== "CURRENT" || !showSchools) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      getSchools(viewport.bbox, controller.signal)
        .then((data) => setSchools(data.schools))
        .catch(() => { if (!controller.signal.aborted) setSchools([]); });
    }, 280);
    return () => { window.clearTimeout(timer); controller.abort(); };
  }, [mode, showSchools, viewport]);

  // 고른 건물의 배정 초등학교
  useEffect(() => {
    if (!selectedId || mode !== "CURRENT") return;
    const controller = new AbortController();
    getBuildingSchools(selectedId, controller.signal)
      .then((data) => setBuildingSchools({ id: selectedId, status: "ready", data }))
      .catch(() => { if (!controller.signal.aborted) setBuildingSchools({ id: selectedId, status: "error" }); });
    return () => controller.abort();
  }, [mode, selectedId]);

  // 고른 초등학교의 통학구역 안 건물
  const selectedSchoolId = selectedSchool?.id ?? null;
  useEffect(() => {
    if (!selectedSchoolId) return;
    const controller = new AbortController();
    getSchoolBuildings(selectedSchoolId, controller.signal)
      .then((data) => setSchoolBuildings({ id: selectedSchoolId, status: "ready", data }))
      .catch(() => { if (!controller.signal.aborted) setSchoolBuildings({ id: selectedSchoolId, status: "error" }); });
    return () => controller.abort();
  }, [selectedSchoolId]);

  useEffect(() => {
    const query = new URLSearchParams({
      mode: mode.toLowerCase(),
      type: filters.transactionType.toLowerCase(),
      area: `${filters.areaMin}-${filters.areaMax}`,
    });
    if (mode === "PAST") query.set("month", historyForm.date);
    window.history.replaceState(null, "", `?${query}`);
  }, [filters.areaMax, filters.areaMin, filters.transactionType, historyForm.date, mode]);

  useEffect(() => {
    const handleShortcut = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLocaleLowerCase() === "k") {
        event.preventDefault();
        searchInputRef.current?.focus();
      }
    };
    window.addEventListener("keydown", handleShortcut);
    return () => window.removeEventListener("keydown", handleShortcut);
  }, []);

  useEffect(() => {
    if (welcomeSeen) return;
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") markWelcomeSeen();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [welcomeSeen]);

  function switchMode(nextMode: MapMode) {
    setMode(nextMode);
    setSelectedSchool(null);
    if (nextMode === "PAST") {
      const nextHistory = {
        ...historyForm,
        regionCode: filters.regionCode,
        areaMin: filters.areaMin,
        areaMax: filters.areaMax,
      };
      setHistoryForm(nextHistory);
      loadHistory(nextHistory);
    } else {
      loadCurrent(filters, viewport?.bbox);
    }
  }

  // 조건 칩에서 고른 값은 바로 적용한다. "지금" 모드의 재조회는 filters 를 지켜보는 effect 가 맡는다.
  function changeFilters(next: MapFilters) {
    setFilters(next);
    const nextHistory = { ...historyForm, regionCode: next.regionCode, areaMin: next.areaMin, areaMax: next.areaMax };
    setHistoryForm(nextHistory);
    if (mode === "PAST") loadHistory(nextHistory);
  }

  function changeBudget(equityKrw: number, loanKrw: number) {
    const nextHistory = { ...historyForm, equityKrw, loanKrw };
    setHistoryForm(nextHistory);
    loadHistory(nextHistory);
  }

  function commitHistoryMonth(value: string) {
    const nextHistory = { ...historyForm, date: indexToMonth(Number(value)) };
    setHistoryForm(nextHistory);
    loadHistory(nextHistory);
  }

  function selectApartment(id: string) {
    setSelectedId(id);
    setSelectedSchool(null);
    setDetailOpen(true);
  }

  function selectSchool(school: SchoolPin) {
    setSelectedSchool(school);
    setDetailOpen(true);
    setFocus({ lat: school.lat, lng: school.lng, key: Date.now() });
  }

  // 학교 카드의 목록에서 고른 건물로 간다. 지금 조건에 안 맞아도 상세는 열어 둔다.
  function selectZoneBuilding(building: Building) {
    pinnedIdRef.current = building.id;
    setPinnedBuilding(building);
    setSelectedSchool(null);
    setSelectedId(building.id);
    setDetailOpen(true);
    setFocus({ lat: building.latitude, lng: building.longitude, key: Date.now() });
  }

  function goToPast() {
    const nextHistory = { ...historyForm, date: "2021-11" };
    setHistoryForm(nextHistory);
    setMode("PAST");
    loadHistory(nextHistory);
  }

  function retry() {
    if (mode === "CURRENT") loadCurrent(filters, viewport?.bbox);
    else loadHistory(historyForm);
  }

  const budgetKrw = historyForm.equityKrw + historyForm.loanKrw;
  const hiddenCount = Math.max(0, markers.length - LIST_LIMIT);

  return <div className={`map-app ${mode === "PAST" ? "past-mode" : "current-mode"} sheet-${sheet}`}>
    <a href="#map-workspace" className="skip-link">지도 탐색으로 건너뛰기</a>
    <header className="app-header">
      <div className="brand">
        <BrandMark />
        <strong className="wordmark">우리 <em>살</em> 집</strong>
      </div>
      <div className="mode-switch" role="group" aria-label="지도 시점">
        <button type="button" className={mode === "CURRENT" ? "active" : ""} aria-pressed={mode === "CURRENT"} onClick={() => switchMode("CURRENT")}><MapPin size={15} aria-hidden="true" />지금</button>
        <button type="button" className={mode === "PAST" ? "active" : ""} aria-pressed={mode === "PAST"} onClick={() => switchMode("PAST")}><History size={15} aria-hidden="true" />그때라면</button>
      </div>
      <nav className="header-links" aria-label="대출 도구">
        <Link href="/loan"><Calculator size={16} aria-hidden="true" /><span>대출 계산기</span></Link>
        <Link href="/loan/guide"><BookOpen size={16} aria-hidden="true" /><span>가이드</span></Link>
      </nav>
      <span className="data-status"><i aria-hidden="true" />국토교통부 실거래가</span>
    </header>

    <main className="map-workspace" id="map-workspace">
      <aside className="list-panel" aria-label="단지 목록">
        <button type="button" className="sheet-grabber" onClick={() => setSheet((current) => NEXT_SHEET[current])} aria-label={sheet === "full" ? "목록 접기" : "목록 더 펼치기"}><i aria-hidden="true" /></button>
        <div className="list-head">
          <h1>{mode === "PAST"
            ? <>{monthLabel(historyForm.date)}, <em>{compactMoney.format(budgetKrw)}</em>으로 살 수 있던 집</>
            : <>노원구, 지금 얼마에 살 수 있을까?</>}</h1>
          <p aria-live="polite">{mode === "PAST"
            ? <>그때 예산 안에서 실제로 거래된 단지 <b>{fullMoney.format(markers.length)}</b>곳</>
            : <>지도 안에서 최근 거래된 단지 <b>{fullMoney.format(markers.length)}</b>곳</>}</p>
          <label className="sort-select">
            <span className="sr-only">정렬</span>
            <select value={activeSort} onChange={(event) => setSort(event.target.value as SortId)}>
              {sortOptions.map(([id, label]) => <option key={id} value={id}>{label}</option>)}
            </select>
            <ChevronDown size={14} aria-hidden="true" />
          </label>
          {isPending ? <i className="list-progress" aria-hidden="true" /> : null}
        </div>

        <div className="result-list">
          {markers.length === 0 && isPending ? Array.from({ length: 6 }, (_, index) => <div className="skeleton-row" key={index} aria-hidden="true"><span><i /><i /></span><i /></div>) : null}
          {markers.length === 0 && !isPending ? <div className="empty-state">
            <strong>조건에 맞는 집이 아직 없어요</strong>
            <p>{mode === "PAST" ? "가진 돈이나 집 크기를 조금 넓히거나, 다른 때로 옮겨 보세요." : "가격이나 집 크기를 조금 넓히거나, 지도를 옮겨 보세요."}</p>
          </div> : null}

          {mode === "CURRENT" ? sortedListings.slice(0, LIST_LIMIT).map((listing) => {
            const change = percentChange(listingPriceValue(listing, "latest") ?? 0, listingPriceValue(listing, "previous"));
            const typeLabel = listing.building.propertyType && listing.building.propertyType !== "APT" ? ` · ${PROPERTY_TYPE_LABEL[listing.building.propertyType]}` : "";
            return <button type="button" className={`result-item ${selectedId === listing.building.id ? "selected" : ""}`} key={listing.building.id} onClick={() => selectApartment(listing.building.id)}>
              <span className="result-main">
                <strong>{listing.building.name}{typeLabel}</strong>
                <small>{listing.latestTrade ? `${listing.latestTrade.areaM2}㎡ · ${floorLabel(listing.latestTrade.floor)} · ${shortDate(listing.latestTrade.contractDate)}` : listing.building.address}</small>
              </span>
              <span className="result-side">
                {listing.latestTrade ? <b>{tradePrice(listing.latestTrade)}</b> : <b className="muted">거래 없음</b>}
                {change !== null ? <em className={`change-chip ${changeTone(change)}`}>{changeLabel(change)}</em> : null}
              </span>
            </button>;
          }) : sortedCandidates.slice(0, LIST_LIMIT).map((candidate) => <button type="button" className={`result-item ${selectedId === candidate.building.id ? "selected" : ""}`} key={candidate.building.id} onClick={() => selectApartment(candidate.building.id)}>
            <span className="result-main">
              <strong>{candidate.building.name}</strong>
              <small>{candidate.matchedAreaMin}㎡ · 그때 거래 {candidate.observedTradeCount}건</small>
            </span>
            <span className="result-side">
              <b>{koreanMoney(candidate.historicalPriceRange.median)}</b>
              {candidate.changeRatePercent !== null
                ? <em className={`change-chip ${changeTone(candidate.changeRatePercent)}`}>요즘 {changeLabel(candidate.changeRatePercent)}</em>
                : <em className="change-chip flat">비교 불가</em>}
            </span>
          </button>)}

          {hiddenCount > 0 ? <p className="list-more">목록에는 {LIST_LIMIT}곳까지만 보여드려요. 지도를 확대하면 나머지 {fullMoney.format(hiddenCount)}곳도 볼 수 있어요.</p> : null}
        </div>
      </aside>

      <section className="map-stage" aria-label="부동산 지도">
        <RealEstateMap
          markers={markers}
          mode={mode}
          mapStyle={mapStyle}
          selectedId={selectedSchool ? null : selectedId}
          onSelect={selectApartment}
          onViewportChange={setViewport}
          schools={mode === "CURRENT" && showSchools ? schools : []}
          selectedSchoolId={selectedSchoolId}
          onSelectSchool={selectSchool}
          focus={focus}
        />

        <div className="map-top">
          <div className="map-search">
            <Search size={18} aria-hidden="true" />
            <input ref={searchInputRef} type="search" name="apartmentSearch" placeholder="아파트 이름이나 동네로 찾기" aria-label="아파트 이름이나 동네로 찾기" autoComplete="off" value={searchQuery} onChange={(event) => setSearchQuery(event.target.value)} />
            {searchQuery ? <button type="button" onClick={() => setSearchQuery("")} aria-label="검색어 지우기"><X size={16} aria-hidden="true" /></button> : null}
          </div>
          <FilterBar
            mode={mode}
            filters={filters}
            onFiltersChange={changeFilters}
            equityKrw={historyForm.equityKrw}
            loanKrw={historyForm.loanKrw}
            onBudgetChange={changeBudget}
            mapStyle={mapStyle}
            onMapStyleChange={setMapStyle}
            schoolsVisible={showSchools}
            onSchoolsToggle={() => { if (showSchools) setSelectedSchool(null); setShowSchools(!showSchools); }}
          />
          {error ? <div className="map-error" role="alert"><CircleAlert size={17} aria-hidden="true" /><span>{error}</span><button type="button" onClick={retry}>다시 시도</button></div> : null}
        </div>

        {mode === "CURRENT" && regionPrice ? <RegionPriceCard price={regionPrice} /> : null}

        <div className="map-legend">
          <span><i aria-hidden="true" />{mode === "PAST" ? "그때 예산 안에서 거래된 집" : `${TRANSACTION_LABELS[filters.transactionType]} 최근 거래가`}</span>
          {mode === "PAST" ? <span><i className="low" aria-hidden="true" />거래 기록 적음</span> : null}
        </div>

        {mode === "PAST" ? <div className="time-dock">
          <div className="time-dock-head"><span>언제로 가볼까요?</span><strong>{monthLabel(historyForm.date)}</strong></div>
          <input
            type="range"
            min={monthToIndex(HISTORY_FIRST_MONTH)}
            max={monthToIndex(HISTORY_LAST_MONTH)}
            value={monthToIndex(historyForm.date)}
            aria-label="과거 기준 월"
            aria-valuetext={monthLabel(historyForm.date)}
            onChange={(event) => setHistoryForm((current) => ({ ...current, date: indexToMonth(Number(event.target.value)) }))}
            onPointerUp={(event) => commitHistoryMonth(event.currentTarget.value)}
            onKeyUp={(event) => commitHistoryMonth(event.currentTarget.value)}
          />
          <div className="time-labels" aria-hidden="true"><span>2018</span><span>2021</span><span>2024</span><span>지금</span></div>
        </div> : null}
      </section>

      {(!isMobile || detailOpen) && selectedSchool ? <SchoolPanel
        key={selectedSchool.id}
        school={selectedSchool}
        state={schoolBuildings?.id === selectedSchool.id ? schoolBuildings : { status: "loading" }}
        mobileOpen={detailOpen}
        onClose={() => { setSelectedSchool(null); setDetailOpen(false); }}
        onSelectBuilding={selectZoneBuilding}
      /> : null}
      {(!isMobile || detailOpen) && !selectedSchool ? <DetailPanel
        mode={mode}
        listing={selectedListing}
        candidate={selectedCandidate}
        trades={selectedTrades}
        historyMonth={historyForm.date}
        dataAsOf={realDataAsOf}
        mobileOpen={detailOpen}
        onClose={() => setDetailOpen(false)}
        onGoToPast={goToPast}
        schools={mode === "CURRENT" && selectedId ? (buildingSchools?.id === selectedId ? buildingSchools : { status: "loading" }) : null}
        onSelectSchool={selectSchool}
      /> : null}
    </main>

    {!welcomeSeen ? <div className="welcome-scrim">
      <div className="welcome-card" role="dialog" aria-modal="true" aria-labelledby="welcome-title">
        <button type="button" className="welcome-close" onClick={markWelcomeSeen} aria-label="닫기"><X size={19} aria-hidden="true" /></button>
        <BrandMark className="welcome-mark" />
        <h2 id="welcome-title">우리 가족, 어디서 살까?</h2>
        <p>실제로 거래된 가격으로 우리 동네 집값을 살펴봐요. 가입 없이 바로 볼 수 있어요.</p>
        <div className="welcome-choices">
          <button type="button" onClick={markWelcomeSeen}>
            <MapPin size={20} aria-hidden="true" />
            <span><strong>지금 집값 보기</strong><small>요즘 실제로 거래된 가격을 지도에서</small></span>
            <ChevronRight size={18} aria-hidden="true" />
          </button>
          <button type="button" className="past" onClick={() => { markWelcomeSeen(); switchMode("PAST"); }}>
            <History size={20} aria-hidden="true" />
            <span><strong>그때 이 돈이면?</strong><small>몇 해 전 그 돈으로 살 수 있었던 집</small></span>
            <ChevronRight size={18} aria-hidden="true" />
          </button>
        </div>
        <small className="welcome-note">국토교통부 실거래가 기준이에요. 실제 매물이나 대출 가능 여부와는 다를 수 있어요.</small>
      </div>
    </div> : null}
  </div>;
}
