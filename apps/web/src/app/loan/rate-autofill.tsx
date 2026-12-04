"use client";

import { useState } from "react";
import { suggestRate, type RateSuggestion } from "@/lib/complex";

const PRODUCTS = [
  { id: "BANK", label: "시중은행 평균" },
  { id: "DIDIMDOL", label: "디딤돌" },
  { id: "BOGEUMJARI", label: "보금자리론" },
] as const;

/**
 * 금리 자동 입력. 시중은행은 한국은행 평균, 정책대출은 사람이 확인한 공시 기본금리만 쓴다.
 * 소득은 금리 구간을 고르는 데만 쓰고(POST 본문) 저장하지 않는다. 채운 뒤에도 직접 고칠 수 있다.
 */
export default function RateAutofill({ incomeKrw, maturity, onFill }: { incomeKrw: number | null; maturity: number; onFill: (rate: string) => void }) {
  const [product, setProduct] = useState<(typeof PRODUCTS)[number]["id"]>("BANK");
  const [result, setResult] = useState<RateSuggestion | null>(null);
  const [busy, setBusy] = useState(false);

  async function fill() {
    setBusy(true);
    try {
      const r = await suggestRate(product, incomeKrw, maturity);
      setResult(r);
      if (r.ratePercent != null) onFill(String(r.ratePercent));
    } catch {
      setResult({ ratePercent: null, kind: "NONE", label: null, source: null, sourceUrl: null, disclosedOn: null, stale: false, message: "금리를 가져오지 못했어요. 직접 넣어 주세요." });
    } finally {
      setBusy(false);
    }
  }

  return <div className="rate-autofill">
    <div className="loan-segment" role="radiogroup" aria-label="금리를 가져올 상품">
      {PRODUCTS.map((p) => <button key={p.id} type="button" role="radio" aria-checked={product === p.id} onClick={() => { setProduct(p.id); setResult(null); }}>{p.label}</button>)}
    </div>
    <button type="button" className="rate-fill-btn" onClick={fill} disabled={busy}>{busy ? "가져오는 중…" : "공시 금리로 채우기"}</button>
    {result ? <p className="loan-hint" role="status">
      {result.ratePercent != null ? <>연 {result.ratePercent}% · {result.label} · 출처 {result.source}{result.sourceUrl ? <> (<a href={result.sourceUrl} target="_blank" rel="noreferrer">원문</a>)</> : null}{result.stale ? " · 공시가 오래됐을 수 있어요" : ""}. </> : null}
      {result.message}
    </p> : null}
  </div>;
}
