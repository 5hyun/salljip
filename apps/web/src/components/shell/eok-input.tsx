"use client";

import { useId } from "react";
import { koreanMoney } from "@/lib/format";

/**
 * 금액을 "□억 □만원" 두 칸으로 받는다. 상태는 원 단위 숫자 하나.
 * 예: 3억 5,000만원 → 350,000,000
 */
export default function EokInput({ label, value, onChange, hint, presets, name }: {
  label: string;
  value: number;
  onChange: (krw: number) => void;
  hint?: string;
  presets?: number[];
  name: string;
}) {
  const id = useId();
  const eok = Math.floor(value / 100_000_000);
  const man = Math.floor((value % 100_000_000) / 10_000);
  const set = (e: number, m: number) => onChange(Math.max(0, e) * 100_000_000 + Math.max(0, Math.min(9_999, m)) * 10_000);
  const digits = (v: string) => Number(v.replace(/\D/g, "").slice(0, 5)) || 0;
  return <fieldset className="eok-input">
    <legend id={`${id}-l`}>{label}</legend>
    {presets?.length ? <div className="chips-row" role="group" aria-label={`${label} 빠르게 고르기`}>
      {presets.map((p) => <button key={p} type="button" className="chip" aria-pressed={value === p} onClick={() => onChange(p)}>{koreanMoney(p).replace(/원$/, "")}</button>)}
      <span className="chip-note">직접 입력 ↓</span>
    </div> : null}
    <div className="eok-boxes">
      <label><input name={`${name}-eok`} inputMode="numeric" autoComplete="off" value={eok ? String(eok) : ""} placeholder="0"
        aria-label={`${label} 억 단위`} onChange={(e) => set(digits(e.target.value), man)} /><span>억</span></label>
      <label><input name={`${name}-man`} inputMode="numeric" autoComplete="off" value={man ? man.toLocaleString("ko-KR") : ""} placeholder="0"
        aria-label={`${label} 만원 단위`} onChange={(e) => set(eok, digits(e.target.value))} /><span>만원</span></label>
    </div>
    <p className="eok-read" aria-live="polite">{value > 0 ? koreanMoney(value) : "0원"}{hint ? <small> · {hint}</small> : null}</p>
  </fieldset>;
}
