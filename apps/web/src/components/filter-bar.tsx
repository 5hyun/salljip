"use client";

import { Check, ChevronDown, GraduationCap, Layers3 } from "lucide-react";
import { ReactNode, SubmitEvent, useEffect, useState } from "react";
import { MoneyField, MoneyInput } from "@/components/money-input";
import { TRANSACTION_LABELS, compactMoney, koreanMoney } from "@/lib/format";
import { updateSettings, useSettings } from "@/lib/settings";
import type { MapFilters, MapMode, MapStyleId, TransactionType } from "@/lib/types";

type FilterKey = "region" | "type" | "price" | "area" | "budget" | "style";

const PRICE_UNLIMITED = 10_000_000_000;
const AREA_MIN = 1;
const AREA_MAX = 300;
const PRICE_PRESETS = [
  { label: "5억 이하", max: 500_000_000 },
  { label: "10억 이하", max: 1_000_000_000 },
  { label: "15억 이하", max: 1_500_000_000 },
  { label: "전체", max: PRICE_UNLIMITED },
];
const MAP_STYLE_CHOICES: Array<{ id: MapStyleId; label: string; description: string }> = [
  { id: "NORMAL", label: "일반", description: "길과 건물이 잘 보여요" },
  { id: "TERRAIN", label: "지형", description: "산과 언덕이 잘 보여요" },
  { id: "HYBRID", label: "위성", description: "하늘에서 찍은 사진이에요" },
];
const POPOVER_TITLES: Record<FilterKey, string> = {
  region: "어느 동네를 볼까요?",
  type: "어떤 거래를 볼까요?",
  price: "얼마까지 볼까요?",
  area: "집 크기는요?",
  budget: "그때 얼마가 있었나요?",
  style: "지도 모양",
};

// 전용면적 환산(1㎡ = 0.3025평). 공급면적 평형과 다르다.
function toPyeong(areaM2: number) {
  return Math.round(areaM2 * 0.3025);
}

function priceChipLabel(filters: MapFilters) {
  if (filters.priceMin <= 0 && filters.priceMax >= PRICE_UNLIMITED) return filters.transactionType === "MONTHLY" ? "보증금 전체" : "가격 전체";
  if (filters.priceMin <= 0) return `${compactMoney.format(filters.priceMax)} 이하`;
  return `${compactMoney.format(filters.priceMin)}–${compactMoney.format(filters.priceMax)}`;
}

function areaChipLabel(areaMin: number, areaMax: number, unit: "m2" | "py") {
  if (areaMin <= AREA_MIN && areaMax >= AREA_MAX) return "면적 전체";
  if (unit === "py") return areaMax >= AREA_MAX ? `전용 ${toPyeong(areaMin)}평 이상` : areaMin <= AREA_MIN ? `전용 ${toPyeong(areaMax)}평 이하` : `전용 ${toPyeong(areaMin)}–${toPyeong(areaMax)}평`;
  return areaMax >= AREA_MAX ? `${areaMin}㎡ 초과` : areaMin <= AREA_MIN ? `${areaMax}㎡ 이하` : `${areaMin}–${areaMax}㎡`;
}

function PricePopover({ filters, onApply }: { filters: MapFilters; onApply: (priceMin: number, priceMax: number) => void }) {
  const [priceMin, setPriceMin] = useState(filters.priceMin);
  const [priceMax, setPriceMax] = useState(filters.priceMax);
  const invalid = priceMin > priceMax;

  function submit(event: SubmitEvent) {
    event.preventDefault();
    if (!invalid) onApply(priceMin, priceMax);
  }

  return <form onSubmit={submit}>
    <div className="preset-row">
      {PRICE_PRESETS.map((preset) => <button
        type="button"
        key={preset.label}
        className={filters.priceMin <= 0 && filters.priceMax === preset.max ? "active" : ""}
        onClick={() => onApply(0, preset.max)}
      >{preset.label}</button>)}
    </div>
    <div className="range-fields">
      <label><span>최소</span><MoneyInput name="priceMin" value={priceMin} onValueChange={setPriceMin} /></label>
      <i aria-hidden="true">–</i>
      <label><span>최대</span><MoneyInput name="priceMax" value={priceMax} onValueChange={setPriceMax} /></label>
    </div>
    <p className={`popover-note ${invalid ? "error" : ""}`} role={invalid ? "alert" : undefined}>
      {invalid ? "최소 금액이 최대 금액보다 커요." : `${koreanMoney(priceMin)} ~ ${koreanMoney(priceMax)}`}
    </p>
    <button className="button-primary" type="submit" disabled={invalid}>이 가격대로 보기</button>
  </form>;
}

// 면적 구간 칩. 평은 전용면적 환산(1㎡ = 0.3025평)이라 "전용"을 붙인다.
type AreaBand = { id: string; label: string; other: string; min: number; max: number };
const AREA_BANDS: Record<"m2" | "py", AreaBand[]> = {
  m2: [
    { id: "s", label: "60㎡ 이하", other: "전용 18평 이하", min: AREA_MIN, max: 60 },
    { id: "m", label: "60~85㎡", other: "전용 18~26평", min: 60, max: 85 },
    { id: "l", label: "85㎡ 초과", other: "전용 26평 초과", min: 85, max: AREA_MAX },
  ],
  py: [
    { id: "p20", label: "전용 20평대", other: "66~99㎡", min: 66.1, max: 99.1 },
    { id: "p30", label: "전용 30평대", other: "99~132㎡", min: 99.1, max: 132.2 },
    { id: "p40", label: "전용 40평 이상", other: "132㎡ 이상", min: 132.2, max: AREA_MAX },
  ],
};
const M2_PER_PY = 1 / 0.3025;

function AreaPopover({ areaMin: initialMin, areaMax: initialMax, onApply }: { areaMin: number; areaMax: number; onApply: (areaMin: number, areaMax: number) => void }) {
  const { unit } = useSettings();
  const bands = AREA_BANDS[unit];
  const [picked, setPicked] = useState<string[]>(() => bands.filter((b) => b.min >= initialMin - 0.01 && b.max <= initialMax + 0.01).map((b) => b.id));
  const toUnit = (m2: number) => (unit === "py" ? Math.round(m2 * 0.3025 * 10) / 10 : m2);
  const fromUnit = (v: number) => (unit === "py" ? Math.round(v * M2_PER_PY * 100) / 100 : v);
  const [minText, setMinText] = useState(String(toUnit(initialMin)));
  const [maxText, setMaxText] = useState(String(toUnit(initialMax)));
  const areaMin = fromUnit(Number(minText));
  const areaMax = fromUnit(Number(maxText));
  const invalid = !(areaMin <= areaMax) || areaMin < AREA_MIN || areaMax > AREA_MAX;
  const chosen = bands.filter((b) => picked.includes(b.id));
  const gap = chosen.length === 2 && bands.indexOf(chosen[1]) - bands.indexOf(chosen[0]) > 1;

  function toggle(id: string) {
    const next = picked.includes(id) ? picked.filter((x) => x !== id) : [...picked, id];
    setPicked(next);
    const sel = bands.filter((b) => next.includes(b.id));
    if (sel.length) {
      setMinText(String(toUnit(Math.min(...sel.map((b) => b.min)))));
      setMaxText(String(toUnit(Math.max(...sel.map((b) => b.max)))));
    }
  }

  function submit(event: SubmitEvent) {
    event.preventDefault();
    if (!invalid) onApply(areaMin, areaMax);
  }

  return <form onSubmit={submit}>
    <div className="seg small unit-seg" role="group" aria-label="면적 단위">
      <button type="button" aria-pressed={unit === "m2"} onClick={() => { updateSettings({ unit: "m2" }); setPicked([]); setMinText(String(Math.round(areaMin * 100) / 100)); setMaxText(String(Math.round(areaMax * 100) / 100)); }}>㎡</button>
      <button type="button" aria-pressed={unit === "py"} onClick={() => { updateSettings({ unit: "py" }); setPicked([]); setMinText(String(Math.round(areaMin * 0.3025 * 10) / 10)); setMaxText(String(Math.round(areaMax * 0.3025 * 10) / 10)); }}>평</button>
    </div>
    <div className="preset-row" role="group" aria-label="면적 구간(여러 개 고를 수 있어요)">
      {bands.map((band) => <button type="button" key={band.id} aria-pressed={picked.includes(band.id)} className={picked.includes(band.id) ? "active" : ""} onClick={() => toggle(band.id)}>
        {band.label}<small>{band.other}</small>
      </button>)}
      <button type="button" className={initialMin <= AREA_MIN && initialMax >= AREA_MAX && picked.length === 0 ? "active" : ""} onClick={() => onApply(AREA_MIN, AREA_MAX)}>전체<small>모든 크기</small></button>
    </div>
    <div className="range-fields">
      <label><span>최소 {unit === "py" ? "평" : "㎡"}</span><input name="areaMin" type="number" step="any" inputMode="decimal" autoComplete="off" value={minText} onChange={(event) => { setPicked([]); setMinText(event.target.value); }} /></label>
      <i aria-hidden="true">–</i>
      <label><span>최대 {unit === "py" ? "평" : "㎡"}</span><input name="areaMax" type="number" step="any" inputMode="decimal" autoComplete="off" value={maxText} onChange={(event) => { setPicked([]); setMaxText(event.target.value); }} /></label>
    </div>
    <p className={`popover-note ${invalid ? "error" : ""}`} role={invalid ? "alert" : undefined}>
      {invalid ? "최소가 최대보다 작게 넣어 주세요." : unit === "py"
        ? `전용면적 환산 · ${Math.round(areaMin * 10) / 10}㎡ ~ ${areaMax >= AREA_MAX ? "제한 없음" : `${Math.round(areaMax * 10) / 10}㎡`}`
        : `전용면적 기준 · 전용 약 ${toPyeong(areaMin)}평 ~ ${areaMax >= AREA_MAX ? "제한 없음" : `${toPyeong(areaMax)}평`}`}
      {gap ? " · 고른 두 구간 사이 크기도 함께 보여요." : ""}
    </p>
    <button className="button-primary" type="submit" disabled={invalid}>이 조건으로 보기</button>
  </form>;
}

function BudgetPopover({ equityKrw, loanKrw, onApply }: { equityKrw: number; loanKrw: number; onApply: (equityKrw: number, loanKrw: number) => void }) {
  const [equity, setEquity] = useState(equityKrw);
  const [loan, setLoan] = useState(loanKrw);

  function submit(event: SubmitEvent) {
    event.preventDefault();
    onApply(equity, loan);
  }

  return <form onSubmit={submit}>
    <MoneyField label="가진 돈" name="equity" value={equity} onValueChange={setEquity} />
    <MoneyField label="대출 (가정)" name="loan" value={loan} onValueChange={setLoan} />
    <div className="budget-total"><span>합쳐서</span><strong>{koreanMoney(equity + loan)}</strong></div>
    <button className="button-primary" type="submit">이 돈으로 찾아보기</button>
    <p className="popover-note">그때 실제로 대출이 됐을지는 알 수 없어요. 가정한 금액으로만 계산해요.</p>
  </form>;
}

export default function FilterBar({
  mode,
  filters,
  onFiltersChange,
  equityKrw,
  loanKrw,
  onBudgetChange,
  mapStyle,
  onMapStyleChange,
  schoolsVisible,
  onSchoolsToggle,
}: {
  mode: MapMode;
  filters: MapFilters;
  onFiltersChange: (next: MapFilters) => void;
  equityKrw: number;
  loanKrw: number;
  onBudgetChange: (equityKrw: number, loanKrw: number) => void;
  mapStyle: MapStyleId;
  onMapStyleChange: (style: MapStyleId) => void;
  /** 초등학교 핀 켜기/끄기. "지금" 모드에서만 보인다. */
  schoolsVisible: boolean;
  onSchoolsToggle: () => void;
}) {
  const { unit } = useSettings();
  const [open, setOpen] = useState<FilterKey | null>(null);

  useEffect(() => {
    if (!open) return;
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") setOpen(null);
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [open]);

  function apply(next: MapFilters) {
    onFiltersChange(next);
    setOpen(null);
  }

  function chip(key: FilterKey, label: ReactNode, ariaLabel?: string) {
    return <button
      type="button"
      className={`filter-chip ${open === key ? "open" : ""} ${key === "style" ? "icon-only" : ""}`}
      aria-haspopup="dialog"
      aria-expanded={open === key}
      aria-label={ariaLabel}
      onClick={() => setOpen((current) => current === key ? null : key)}
    >{label}{key === "style" ? null : <ChevronDown size={15} aria-hidden="true" />}</button>;
  }

  return <div className="filter-bar">
    <div className="filter-chips" role="toolbar" aria-label="찾는 조건">
      {chip("region", "노원구")}
      {mode === "CURRENT" ? chip("type", TRANSACTION_LABELS[filters.transactionType]) : null}
      {mode === "CURRENT" ? chip("price", priceChipLabel(filters)) : chip("budget", `예산 ${compactMoney.format(equityKrw + loanKrw)}`)}
      {chip("area", areaChipLabel(filters.areaMin, filters.areaMax, unit))}
      {mode === "CURRENT" ? <button type="button" className={`filter-chip school-toggle ${schoolsVisible ? "on" : ""}`} aria-pressed={schoolsVisible} onClick={onSchoolsToggle}>
        <GraduationCap size={16} aria-hidden="true" />초등학교
      </button> : null}
      {chip("style", <Layers3 size={17} aria-hidden="true" />, "지도 모양 바꾸기")}
    </div>

    {open ? <>
      <button type="button" className="popover-backdrop" aria-label="닫기" onClick={() => setOpen(null)} />
      <div className="filter-popover" role="dialog" aria-label={POPOVER_TITLES[open]}>
        <strong className="popover-title">{POPOVER_TITLES[open]}</strong>

        {open === "region" ? <>
          <div className="option-list">
            <button type="button" className="active" onClick={() => setOpen(null)}><span>서울특별시 노원구</span><Check size={17} aria-hidden="true" /></button>
            <button type="button" disabled><span>은평구</span><small>준비 중</small></button>
          </div>
          <p className="popover-note">지금은 노원구부터 보여드려요. 다른 동네도 차례로 준비하고 있어요.</p>
        </> : null}

        {open === "type" ? <div className="option-list">
          {(Object.keys(TRANSACTION_LABELS) as TransactionType[]).map((type) => <button
            type="button"
            key={type}
            className={filters.transactionType === type ? "active" : ""}
            onClick={() => apply({ ...filters, transactionType: type })}
          ><span>{TRANSACTION_LABELS[type]}</span>{filters.transactionType === type ? <Check size={17} aria-hidden="true" /> : null}</button>)}
        </div> : null}

        {open === "price" ? <PricePopover filters={filters} onApply={(priceMin, priceMax) => apply({ ...filters, priceMin, priceMax })} /> : null}

        {open === "area" ? <AreaPopover areaMin={filters.areaMin} areaMax={filters.areaMax} onApply={(areaMin, areaMax) => apply({ ...filters, areaMin, areaMax })} /> : null}

        {open === "budget" ? <BudgetPopover equityKrw={equityKrw} loanKrw={loanKrw} onApply={(equity, loan) => { onBudgetChange(equity, loan); setOpen(null); }} /> : null}

        {open === "style" ? <div className="option-list">
          {MAP_STYLE_CHOICES.map((style) => <button
            type="button"
            key={style.id}
            className={mapStyle === style.id ? "active" : ""}
            onClick={() => { onMapStyleChange(style.id); setOpen(null); }}
          ><span>{style.label}<small>{style.description}</small></span>{mapStyle === style.id ? <Check size={17} aria-hidden="true" /> : null}</button>)}
        </div> : null}
      </div>
    </> : null}
  </div>;
}
