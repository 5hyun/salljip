"use client";

import { useId, useLayoutEffect, useRef } from "react";
import { ChevronDown, ChevronUp } from "lucide-react";
import { fullMoney, koreanMoney } from "@/lib/format";

const STEP = 10_000_000; // − / + 버튼 한 번에 1,000만원
const MAX_MAN = 9_999_999; // 입력칸 최대 7자리(만원)

/**
 * 금액을 만원 단위 한 칸으로 받는다(쉼표 자동). 상태는 원 단위 숫자 하나.
 * 예: 35,000 만원 → 350,000,000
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
  const inputRef = useRef<HTMLInputElement>(null);
  const caretDigitsRef = useRef<number | null>(null);
  const man = Math.floor(Math.max(0, value) / 10_000);

  // 쉼표가 늘거나 줄어도 커서가 입력하던 숫자 뒤에 머물게 한다.
  useLayoutEffect(() => {
    const input = inputRef.current;
    const digits = caretDigitsRef.current;
    if (!input || digits === null || document.activeElement !== input) return;
    caretDigitsRef.current = null;
    let position = 0;
    let seen = 0;
    while (position < input.value.length && seen < digits) {
      if (/\d/.test(input.value[position])) seen += 1;
      position += 1;
    }
    input.setSelectionRange(position, position);
  }, [man]);

  return <fieldset className="eok-input">
    <legend id={`${id}-l`}>{label}</legend>
    {presets?.length ? <div className="chips-row" role="group" aria-label={`${label} 빠르게 고르기`}>
      {presets.map((p) => <button key={p} type="button" className="chip" aria-pressed={value === p} onClick={() => onChange(p)}>{koreanMoney(p).replace(/원$/, "")}</button>)}
      <span className="chip-note">직접 입력 ↓</span>
    </div> : null}
    <div className="eok-row">
      <label className="eok-box">
        <input ref={inputRef} name={name} type="text" inputMode="numeric" autoComplete="off" placeholder="0"
          value={man ? fullMoney.format(man) : ""} aria-label={`${label} (만원)`}
          onChange={(e) => {
            const raw = e.target.value;
            caretDigitsRef.current = raw.slice(0, e.target.selectionStart ?? raw.length).replace(/\D/g, "").length;
            onChange((Number(raw.replace(/\D/g, "").slice(0, 7)) || 0) * 10_000);
          }} />
        <span>만원</span>
      </label>
      <div className="eok-steps">
        <button type="button" className="eok-step" aria-label={`${label} 1,000만원 늘리기`} disabled={man >= MAX_MAN}
          onClick={() => onChange(Math.min(MAX_MAN, man + STEP / 10_000) * 10_000)}><ChevronUp size={20} aria-hidden="true" /></button>
        <button type="button" className="eok-step" aria-label={`${label} 1,000만원 줄이기`} disabled={value <= 0}
          onClick={() => onChange(Math.max(0, man * 10_000 - STEP))}><ChevronDown size={20} aria-hidden="true" /></button>
      </div>
    </div>
    <p className="eok-read" aria-live="polite">{value > 0 ? koreanMoney(value) : "0원"}{hint ? <small> · {hint}</small> : null}</p>
  </fieldset>;
}
