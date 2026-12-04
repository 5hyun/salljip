"use client";

import { useRouter } from "next/navigation";
import { ChevronLeft, ChevronRight, History } from "lucide-react";
import { useState } from "react";
import AppHeader from "@/components/shell/app-header";
import EokInput from "@/components/shell/eok-input";
import { monthLabel, areaLabel } from "@/lib/format";
import { useSettings, useWords } from "@/lib/settings";

const FIRST = "2006-01";
function shift(month: string, delta: number) {
  const [y, m] = month.split("-").map(Number);
  const d = new Date(Date.UTC(y, m - 1 + delta, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}
function thisMonth() {
  const now = new Date(Date.now() + 9 * 3600_000);
  return `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, "0")}`;
}

export type ThenStart = { month?: string; equity?: number; loan?: number; complex?: string; name?: string; area?: number; region?: string; price?: number };

/** 그때라면 입력: 언제 / 가진 돈 / 대출 가정 3칸. 단지에서 오면 단지·면적이 채워진다. */
export default function ThenInput({ start }: { start: ThenStart }) {
  const router = useRouter();
  const { unit } = useSettings();
  const w = useWords();
  const last = shift(thisMonth(), -6);
  const [month, setMonth] = useState(start.month && start.month >= FIRST && start.month <= last ? start.month : shift(thisMonth(), -60));
  const [equity, setEquity] = useState(start.equity ?? 400_000_000);
  const [loan, setLoan] = useState(start.loan ?? 0);
  const [years, setYears] = useState(String(Number(month.slice(0, 4))));

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const q = new URLSearchParams({ month, equity: String(equity), loan: String(loan), region: start.region ?? "11350" });
    if (start.complex) { q.set("complex", start.complex); if (start.name) q.set("name", start.name); }
    if (start.area) q.set("area", String(start.area));
    router.push(`/then/result?${q}`);
  }

  return <div className="screen then-screen past-mode">
    <AppHeader />
    <main className="screen-main narrow" id="main">
      <h1 className="page-title"><History size={22} aria-hidden="true" />그때라면?</h1>
      <p className="lead">{w("그때 그 돈으로 살 수 있었던 집이 지금 얼마인지, 실제 거래로 계산해요.", "예전에 이 돈으로 집을 샀다면 지금 얼마일지 알려 드려요.")}</p>
      {start.complex ? <p className="prefill">단지: <b>{start.name ?? "선택한 단지"}</b>{start.area ? ` · ${areaLabel(start.area, unit)}` : ""}</p> : null}
      <form onSubmit={submit} className="form-stack">
        <fieldset className="month-field">
          <legend>언제</legend>
          <div className="month-stepper">
            <button type="button" onClick={() => setMonth((m) => (m > FIRST ? shift(m, -1) : m))} aria-label="한 달 전"><ChevronLeft size={22} aria-hidden="true" /></button>
            <output aria-live="polite">{monthLabel(month)}</output>
            <button type="button" onClick={() => setMonth((m) => (m < last ? shift(m, 1) : m))} aria-label="한 달 뒤"><ChevronRight size={22} aria-hidden="true" /></button>
          </div>
          <label className="year-pick">연도 바로 고르기
            <select value={years} onChange={(e) => { setYears(e.target.value); setMonth(`${e.target.value}-${month.slice(5)}` > last ? last : `${e.target.value}-${month.slice(5)}`); }}>
              {Array.from({ length: Number(last.slice(0, 4)) - 2006 + 1 }, (_, i) => 2006 + i).map((y) => <option key={y} value={y}>{y}년</option>)}
            </select>
          </label>
        </fieldset>
        <EokInput name="equity" label="가진 돈" value={equity} onChange={setEquity} presets={[300_000_000, 400_000_000, 500_000_000]} />
        <EokInput name="loan" label="대출 가정" value={loan} onChange={setLoan} hint="정확히 모르면 0" />
        <button type="submit" className="primary-btn big" disabled={equity + loan <= 0}>그때 살 수 있었던 곳 보기</button>
        <p className="source-line">입력한 금액은 이 화면 계산에만 쓰고 저장하지 않아요. 기간은 2006년 1월부터 반년 전까지 고를 수 있어요.</p>
      </form>
    </main>
  </div>;
}
