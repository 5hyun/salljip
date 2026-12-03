"use client";

import { InputHTMLAttributes, useId, useLayoutEffect, useRef } from "react";
import { fullMoney, koreanMoney } from "@/lib/format";

// 원 단위 금액을 1,500,000,000처럼 쉼표로 보여 주는 입력칸. 상태는 숫자(원)로만 다룬다.
export function MoneyInput({
  value,
  onValueChange,
  ...props
}: { value: number; onValueChange: (value: number) => void } & Omit<InputHTMLAttributes<HTMLInputElement>, "value" | "onChange" | "type">) {
  const inputRef = useRef<HTMLInputElement>(null);
  const caretDigitsRef = useRef<number | null>(null);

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
  }, [value]);

  return <input
    {...props}
    ref={inputRef}
    type="text"
    inputMode="numeric"
    autoComplete="off"
    value={fullMoney.format(value)}
    onChange={(event) => {
      const raw = event.target.value;
      caretDigitsRef.current = raw.slice(0, event.target.selectionStart ?? raw.length).replace(/\D/g, "").length;
      onValueChange(Number(raw.replace(/\D/g, "").slice(0, 13)) || 0);
    }}
  />;
}

// 이름표 + 쉼표 입력칸 + "3억 5,000만원" 읽는 말 + 빠른 더하기 버튼.
export function MoneyField({
  label,
  name,
  value,
  onValueChange,
}: {
  label: string;
  name: string;
  value: number;
  onValueChange: (value: number) => void;
}) {
  const id = useId();
  return <div className="money-field">
    <label htmlFor={id}>{label}</label>
    <div className="money-field-input"><MoneyInput id={id} name={name} value={value} onValueChange={onValueChange} /><span>원</span></div>
    <div className="money-field-foot">
      <span>{koreanMoney(value)}</span>
      <div className="money-quick">
        <button type="button" onClick={() => onValueChange(value + 100_000_000)}>+1억</button>
        <button type="button" onClick={() => onValueChange(value + 50_000_000)}>+5천만</button>
        <button type="button" onClick={() => onValueChange(0)}>지우기</button>
      </div>
    </div>
  </div>;
}
