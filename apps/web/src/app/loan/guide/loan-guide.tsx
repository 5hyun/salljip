"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ArrowLeft, Calculator, CircleAlert, ExternalLink } from "lucide-react";
import Term from "@/components/loan-term";
import { getLoanRules } from "@/lib/api";
import { conditionPlain, type GuideRule, type GuideRules, ITEM_LABEL, percent, won } from "@/lib/loan";

/** 상품 설명 글은 고정, 숫자는 모두 승인된 규정에서 가져온다. */
const PRODUCTS = [
  { key: "DIDIMDOL", title: "디딤돌 대출", who: "집이 없고 소득이 많지 않은 가구가 처음 집을 살 때 쓰는 정부 기금 대출이에요.",
    how: "주택도시기금에서 빌려주고 은행 창구에서 신청해요. 소득이 낮을수록, 만기가 짧을수록 금리가 낮아요." },
  { key: "BOGEUMJARI", title: "보금자리론", who: "집이 없거나 1주택을 처분할 가구가 쓰는 한국주택금융공사의 고정금리 대출이에요.",
    how: "대출 기간 내내 금리가 같아요. 디딤돌보다 소득 기준이 넓은 대신 금리는 조금 높은 편이에요." },
  { key: "NEWBORN_DIDIMDOL", title: "신생아 특례 디딤돌", who: "2년 안에 아이를 낳은(입양 포함) 무주택 가구를 위한 디딤돌 대출이에요.",
    how: "소득·집값 기준이 일반 디딤돌보다 넓고, 정해진 기간 동안 특례 금리가 적용돼요." },
  { key: "BANK", title: "은행 주택담보대출", who: "정책대출 조건에 맞지 않을 때 은행에서 받는 일반 주택담보대출이에요.",
    how: "금리는 은행과 개인 신용에 따라 달라요. 소득 대비 모든 빚의 상환액(DSR) 기준을 지켜야 해요." },
] as const;

const KEY_ITEMS = ["INCOME_MAX", "HOUSE_PRICE_MAX", "PRODUCT_MAX", "LTV_MAX", "DTI_MAX", "DSR_MAX", "NET_ASSET_MAX", "RATE_BASE", "PRICE_CAP"];

function valueText(rule: GuideRule) {
  if (rule.valueNum === null) return rule.valueText ?? "-";
  if (rule.unit === "%") return percent(rule.valueNum);
  if (rule.unit === "KRW") return won(rule.valueNum);
  if (rule.unit === "%p") return `${percent(rule.valueNum).replace("%", "")}%p`;
  if (rule.unit === "m2") return `${rule.valueNum}㎡`;
  return `${rule.valueNum}${rule.unit ?? ""}`;
}

export default function LoanGuide() {
  const [rules, setRules] = useState<GuideRules | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    getLoanRules().then((data) => { if (!cancelled) setRules(data); }).catch((err) => { if (!cancelled) setError(err instanceof Error ? err.message : "규정을 불러오지 못했어요."); });
    return () => { cancelled = true; };
  }, []);

  const byProduct = (product: string) => (rules?.current ?? [])
    .filter((rule) => rule.product === product && KEY_ITEMS.includes(rule.item) && rule.item !== "RATE_BASE")
    .sort((a, b) => KEY_ITEMS.indexOf(a.item) - KEY_ITEMS.indexOf(b.item) || Object.keys(a.conditions).length - Object.keys(b.conditions).length);
  const rateRange = (product: string) => {
    const rates = (rules?.current ?? []).filter((rule) => rule.product === product && (rule.item === "RATE_BASE" || rule.item === "BANK_RATE") && rule.valueNum !== null).map((rule) => Number(rule.valueNum));
    return rates.length ? `${percent(Math.min(...rates))} ~ ${percent(Math.max(...rates))}` : null;
  };

  return <main className="loan-page loan-guide">
    <header className="loan-header">
      <Link href="/loan" className="loan-back"><ArrowLeft size={18} aria-hidden="true" /> 계산기로</Link>
      <h1>대출 가이드</h1>
      <p>집 살 때 많이 쓰는 대출 네 가지와 꼭 알아야 할 용어를 정리했어요. 숫자는 관리자가 공식 원문과 맞춰 본 규정에서만 가져와요.</p>
    </header>

    <section className="loan-card">
      <h2>한도는 이렇게 정해져요</h2>
      <ol className="loan-steps">
        <li><Term id="LTV">집값 기준</Term>: 집값의 몇 %까지 빌릴 수 있는지</li>
        <li><Term id="DSR">소득 기준</Term>: 1년 소득 가운데 빚 갚는 데 쓸 수 있는 비율(정책대출은 <Term id="DTI">DTI</Term>)</li>
        <li><Term id="PRICE_CAP">집값 구간별 한도</Term>와 상품마다 정한 최대 금액</li>
        <li>이 가운데 <strong>가장 작은 금액</strong>이 예상 한도가 돼요.</li>
      </ol>
      <p className="loan-hint">은행 주담대는 DSR을 계산할 때 <Term id="STRESS">스트레스 금리</Term>를 더해요. 실제로 내는 이자는 늘지 않아요.</p>
    </section>

    {error ? <p className="loan-error" role="alert"><CircleAlert size={18} aria-hidden="true" /> {error}</p> : null}
    {rules && rules.rulesetVersionId === "0" ? <div className="loan-banner warn"><CircleAlert size={18} aria-hidden="true" /><div><strong>검토를 마친 규정이 아직 없어요</strong><p>공식 원문 확인이 끝나면 상품별 기준 숫자가 여기에 나와요{rules.pendingRuleDrafts ? ` (검토 중 ${rules.pendingRuleDrafts}건)` : ""}.</p></div></div> : null}

    {PRODUCTS.map((product) => {
      const items = byProduct(product.key);
      const range = rateRange(product.key);
      return <section className="loan-card" key={product.key}>
        <h2>{product.title}</h2>
        <dl>
          <dt>누구를 위한 대출인가요?</dt><dd>{product.who}</dd>
          <dt>어떻게 다른가요?</dt><dd>{product.how}</dd>
          {range ? <><dt>공시 금리 범위</dt><dd>{range} <small className="loan-hint">(소득·만기·우대 조건에 따라 달라요)</small></dd></> : null}
        </dl>
        {items.length ? <ul className="loan-rule-list">{items.map((rule) => <li key={rule.id}>
          <div><span>{ITEM_LABEL[rule.item] ?? rule.item}</span><strong>{valueText(rule)}</strong></div>
          <p>{conditionPlain(rule.conditions)}</p>
          <small>{rule.effectiveFrom} 시행 · <a href={rule.sourceUrl} target="_blank" rel="noopener noreferrer">공식 원문 <ExternalLink size={12} aria-hidden="true" /></a></small>
        </li>)}</ul> : rules ? <p className="loan-hint">검토를 마친 기준이 아직 없어요.</p> : <p className="loan-hint">불러오는 중…</p>}
      </section>;
    })}

    {rules?.upcoming.length ? <section className="loan-card">
      <h2>곧 바뀌는 규정</h2>
      <ul className="loan-notes">{rules.upcoming.map((rule) => <li key={rule.id}>{rule.effectiveFrom}부터 {ITEM_LABEL[rule.item] ?? rule.item} {valueText(rule)} ({conditionPlain(rule.conditions)})</li>)}</ul>
    </section> : null}

    <section className="loan-card">
      <h2>계산 결과를 볼 때 알아 둘 점</h2>
      <ul className="loan-notes">
        <li>예상 한도는 대출 승인 판정이 아니에요. 실제 한도와 금리는 은행·기관 심사로 정해져요.</li>
        <li>신용점수, 다른 빚의 실제 조건, 집의 감정가에 따라 결과가 달라질 수 있어요.</li>
        <li>규정이 바뀌면 관리자가 확인한 뒤 계산에 반영해요. 결과 아래에 규정 버전과 기준일이 적혀 있어요.</li>
      </ul>
      <Link href="/loan" className="loan-cta"><Calculator size={18} aria-hidden="true" /> 우리 집 예상 한도 계산해 보기</Link>
    </section>
  </main>;
}
