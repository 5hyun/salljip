"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import RateAutofill from "./rate-autofill";
import { type FormEvent, useMemo, useRef, useState } from "react";
import { ArrowLeft, BookOpen, Calculator, ChevronDown, CircleAlert, CircleCheck, CircleHelp, CircleX, ExternalLink, Info, Minus, Plus } from "lucide-react";
import Term from "@/components/loan-term";
import { estimateLoan } from "@/lib/api";
import {
  type Check, type EstimateRequest, type EstimateResponse, type HomeStatus, type Repayment, type Scenario,
  fromEokMan, ITEM_LABEL, percent, PRODUCT_LABEL, REGION_CLASS_LABEL, REGION_GROUPS, regionName, REPAYMENT_LABEL, STATUS_LABEL, toEokMan, won, wonExact,
} from "@/lib/loan";

type Form = {
  priceEok: string; priceMan: string; regionCode: string; area: string; houseName: string;
  cashEok: string; cashMan: string; applicantMan: string; spouseMan: string; age: string;
  home: HomeStatus; firstTime: boolean; newlywed: boolean; newborn2y: boolean; children: number; head: "yes" | "no" | "unknown";
  netEok: string; netMan: string; otherMonthlyMan: string; maturity: number; repayment: Repayment; bankRate: string;
};

const MATURITIES = [10, 15, 20, 30, 40, 50];
const COMPONENT_TERM: Record<string, string> = { LTV: "LTV", DTI: "DTI", DSR: "DSR", PRICE_CAP: "PRICE_CAP" };

function initialForm(params: URLSearchParams): Form {
  const price = Number(params.get("price"));
  const p = Number.isFinite(price) && price > 0 ? toEokMan(price) : { eok: "", man: "" };
  const region = params.get("region") ?? "11350";
  const area = params.get("area");
  return {
    priceEok: p.eok, priceMan: p.man, regionCode: /^\d{5}$/.test(region) ? region : "11350", area: area && Number(area) > 0 ? area : "",
    houseName: (params.get("name") ?? "").slice(0, 100),
    cashEok: "", cashMan: "", applicantMan: "", spouseMan: "", age: "",
    home: "NONE", firstTime: false, newlywed: false, newborn2y: false, children: 0, head: "unknown",
    netEok: "", netMan: "", otherMonthlyMan: "", maturity: 30, repayment: "EQUAL_PAYMENT", bankRate: "",
  };
}

function toRequest(form: Form): { request?: EstimateRequest; error?: string } {
  const price = fromEokMan(form.priceEok, form.priceMan);
  if (!price || price <= 0) return { error: "집값을 넣어 주세요." };
  const cash = fromEokMan(form.cashEok, form.cashMan) ?? 0;
  const applicant = form.applicantMan.trim() === "" ? null : Math.round(Number(form.applicantMan) * 10_000);
  if (applicant === null || !Number.isFinite(applicant) || applicant < 0) return { error: "본인 연소득을 넣어 주세요. 소득이 없으면 0을 넣어요." };
  const spouse = form.spouseMan.trim() === "" ? null : Math.round(Number(form.spouseMan) * 10_000);
  if (spouse !== null && (!Number.isFinite(spouse) || spouse < 0)) return { error: "배우자 연소득을 확인해 주세요." };
  const age = form.age.trim() === "" ? null : Number(form.age);
  if (age !== null && (!Number.isInteger(age) || age < 19 || age > 100)) return { error: "나이는 19~100 사이 숫자로 넣어 주세요." };
  const area = form.area.trim() === "" ? null : Number(form.area);
  if (area !== null && (!Number.isFinite(area) || area < 1 || area > 1000)) return { error: "전용면적을 확인해 주세요." };
  const monthly = form.otherMonthlyMan.trim() === "" ? 0 : Math.round(Number(form.otherMonthlyMan) * 10_000);
  if (!Number.isFinite(monthly) || monthly < 0) return { error: "다른 대출 월 상환액을 확인해 주세요." };
  const bankRate = form.bankRate.trim() === "" ? null : Number(form.bankRate);
  if (bankRate !== null && (!Number.isFinite(bankRate) || bankRate < 0 || bankRate > 30)) return { error: "은행 예상 금리는 0~30% 사이로 넣어 주세요." };
  return {
    request: {
      house: { priceKrw: price, regionCode: form.regionCode, exclusiveAreaM2: area, name: form.houseName || null },
      cashKrw: cash,
      income: { applicantKrw: applicant, spouseKrw: spouse, applicantAge: age },
      household: {
        home: form.home, firstTime: form.firstTime, newlywed: form.newlywed, children: form.children, newborn2y: form.newborn2y,
        householdHead: form.head === "unknown" ? null : form.head === "yes", netAssetsKrw: fromEokMan(form.netEok, form.netMan),
      },
      existingLoans: monthly > 0 ? [{ kind: "OTHER", monthlyPaymentKrw: monthly, balanceKrw: 0 }] : [],
      maturityYears: form.maturity,
      repayment: form.repayment,
      bankRateAssumptionPercent: bankRate,
    },
  };
}

export default function LoanCalculator() {
  const params = useSearchParams();
  const [form, setForm] = useState<Form>(() => initialForm(new URLSearchParams(params.toString())));
  const [result, setResult] = useState<{ response: EstimateResponse; priceKrw: number; cashKrw: number } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const resultRef = useRef<HTMLElement>(null);
  const set = <K extends keyof Form>(key: K, value: Form[K]) => setForm((current) => ({ ...current, [key]: value }));
  const pricePreview = fromEokMan(form.priceEok, form.priceMan);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const { request, error: invalid } = toRequest(form);
    if (!request) { setError(invalid ?? "입력값을 확인해 주세요."); return; }
    setLoading(true);
    setError(null);
    try {
      const next = await estimateLoan(request);
      setResult({ response: next, priceKrw: request.house.priceKrw, cashKrw: request.cashKrw });
      requestAnimationFrame(() => resultRef.current?.scrollIntoView({ behavior: "smooth", block: "start" }));
    } catch (err) {
      setError(err instanceof Error ? err.message : "계산하지 못했어요. 잠시 뒤 다시 해 주세요.");
    } finally {
      setLoading(false);
    }
  }

  return <main className="loan-page">
    <header className="loan-header">
      <Link href="/" className="loan-back"><ArrowLeft size={18} aria-hidden="true" /> 지도로</Link>
      <h1>대출, 얼마나 받을 수 있을까?</h1>
      <p>공개된 규정으로 계산한 <strong>예상 한도</strong>예요. 실제 승인 여부와 금액은 은행·기관 심사로 정해져요.</p>
      <Link href="/loan/guide" className="loan-guide-link"><BookOpen size={16} aria-hidden="true" /> 대출 종류와 용어 먼저 알아보기</Link>
    </header>

    <form className="loan-form" onSubmit={submit} noValidate>
      <section className="loan-card">
        <h2><span>1</span> 살 집</h2>
        {form.houseName ? <p className="loan-prefill">{form.houseName} 기준으로 채웠어요.</p> : null}
        <MoneyField label="집값" eok={form.priceEok} man={form.priceMan} onEok={(v) => set("priceEok", v)} onMan={(v) => set("priceMan", v)} required />
        <label className="loan-field">
          <span className="loan-label">지역</span>
          <div className="loan-select">
            <select value={form.regionCode} onChange={(event) => set("regionCode", event.target.value)}>
              {REGION_GROUPS.map((group) => <optgroup key={group.label} label={group.label}>
                {group.options.map((option) => <option key={option.code} value={option.code}>{group.label === "그 밖의 지역" ? option.name : `${group.label.slice(0, 2)} ${option.name}`}</option>)}
              </optgroup>)}
            </select>
            <ChevronDown size={16} aria-hidden="true" />
          </div>
        </label>
        <label className="loan-field">
          <span className="loan-label">전용면적 <small>선택</small></span>
          <div className="loan-input-unit"><input inputMode="decimal" value={form.area} onChange={(event) => set("area", event.target.value)} placeholder="예: 59.9" /><span>㎡</span></div>
          <small className="loan-hint">85㎡가 넘으면 디딤돌·세금 조건이 달라져요.</small>
        </label>
      </section>

      <section className="loan-card">
        <h2><span>2</span> 우리 가구</h2>
        <fieldset className="loan-field">
          <legend className="loan-label">지금 가진 집</legend>
          <div className="loan-segment" role="radiogroup">
            {([["NONE", "없어요"], ["ONE", "1채"], ["MULTI", "2채 이상"]] as const).map(([value, label]) =>
              <button key={value} type="button" role="radio" aria-checked={form.home === value} onClick={() => set("home", value)}>{label}</button>)}
          </div>
        </fieldset>
        <div className="loan-chips" role="group" aria-label="해당하는 항목">
          <Chip label="생애최초 구입" on={form.firstTime} onClick={() => set("firstTime", !form.firstTime)}><Term id="FIRST_TIME">생애최초 구입</Term></Chip>
          <Chip label="신혼(혼인 7년 이내)" on={form.newlywed} onClick={() => set("newlywed", !form.newlywed)}>신혼(혼인 7년 이내)</Chip>
          <Chip label="2년 안에 아이를 낳았어요" on={form.newborn2y} onClick={() => set("newborn2y", !form.newborn2y)}>2년 안에 아이를 낳았어요</Chip>
        </div>
        <div className="loan-row">
          <div className="loan-field">
            <span className="loan-label">자녀 수</span>
            <div className="loan-stepper">
              <button type="button" aria-label="자녀 수 줄이기" onClick={() => set("children", Math.max(0, form.children - 1))} disabled={form.children === 0}><Minus size={18} /></button>
              <output aria-live="polite">{form.children}명</output>
              <button type="button" aria-label="자녀 수 늘리기" onClick={() => set("children", Math.min(20, form.children + 1))}><Plus size={18} /></button>
            </div>
          </div>
          <label className="loan-field">
            <span className="loan-label">본인 나이 <small>선택</small></span>
            <div className="loan-input-unit"><input inputMode="numeric" value={form.age} onChange={(event) => set("age", event.target.value)} placeholder="만 나이" /><span>세</span></div>
          </label>
        </div>
        <fieldset className="loan-field">
          <legend className="loan-label">세대주인가요?</legend>
          <div className="loan-segment" role="radiogroup">
            {([["yes", "네"], ["no", "아니요"], ["unknown", "잘 모르겠어요"]] as const).map(([value, label]) =>
              <button key={value} type="button" role="radio" aria-checked={form.head === value} onClick={() => set("head", value)}>{label}</button>)}
          </div>
        </fieldset>
      </section>

      <section className="loan-card">
        <h2><span>3</span> 소득과 가진 돈</h2>
        <div className="loan-row">
          <label className="loan-field">
            <span className="loan-label">본인 연소득 <em>필수</em></span>
            <div className="loan-input-unit"><input inputMode="numeric" value={form.applicantMan} onChange={(event) => set("applicantMan", event.target.value)} placeholder="세전, 예: 5000" /><span>만원</span></div>
          </label>
          <label className="loan-field">
            <span className="loan-label">배우자 연소득 <small>선택</small></span>
            <div className="loan-input-unit"><input inputMode="numeric" value={form.spouseMan} onChange={(event) => set("spouseMan", event.target.value)} placeholder="없으면 비워요" /><span>만원</span></div>
          </label>
        </div>
        <MoneyField label="집 살 때 쓸 수 있는 현금" eok={form.cashEok} man={form.cashMan} onEok={(v) => set("cashEok", v)} onMan={(v) => set("cashMan", v)} />
        <MoneyField label={<Term id="NET_ASSETS">순자산</Term>} optional eok={form.netEok} man={form.netMan} onEok={(v) => set("netEok", v)} onMan={(v) => set("netMan", v)}
          hint="비워 두면 디딤돌 자산 조건은 '확인 필요'로 보여드려요." />
        <label className="loan-field">
          <span className="loan-label">다른 대출 월 상환액 <small>선택</small></span>
          <div className="loan-input-unit"><input inputMode="numeric" value={form.otherMonthlyMan} onChange={(event) => set("otherMonthlyMan", event.target.value)} placeholder="신용대출·차 할부 등" /><span>만원</span></div>
        </label>
      </section>

      <section className="loan-card">
        <h2><span>4</span> 갚는 방법</h2>
        <fieldset className="loan-field">
          <legend className="loan-label">만기</legend>
          <div className="loan-segment wrap" role="radiogroup">
            {MATURITIES.map((years) => <button key={years} type="button" role="radio" aria-checked={form.maturity === years} onClick={() => set("maturity", years)}>{years}년</button>)}
          </div>
        </fieldset>
        <fieldset className="loan-field">
          <legend className="loan-label">상환 방식</legend>
          <div className="loan-segment" role="radiogroup">
            {(["EQUAL_PAYMENT", "EQUAL_PRINCIPAL", "GRADUATED"] as const).map((value) =>
              <button key={value} type="button" role="radio" aria-checked={form.repayment === value} onClick={() => set("repayment", value)}>{REPAYMENT_LABEL[value]}</button>)}
          </div>
          <small className="loan-hint"><Term id={form.repayment}>{REPAYMENT_LABEL[form.repayment]}이란?</Term></small>
        </fieldset>
        <label className="loan-field">
          <span className="loan-label">은행 예상 금리 <small>선택</small></span>
          <div className="loan-input-unit"><input inputMode="decimal" value={form.bankRate} onChange={(event) => set("bankRate", event.target.value)} placeholder="예: 4.2" /><span>%</span></div>
          <small className="loan-hint">은행 공시 금리가 들어오기 전에는 이 금리로 은행 주담대를 계산해요.</small>
        </label>
        <RateAutofill
          incomeKrw={(Number(form.applicantMan.replace(/\D/g, "")) + Number(form.spouseMan.replace(/\D/g, ""))) * 10_000 || null}
          maturity={form.maturity}
          onFill={(rate) => set("bankRate", rate)} />
      </section>

      {error ? <p className="loan-error" role="alert"><CircleAlert size={18} aria-hidden="true" /> {error}</p> : null}
      <div className="loan-submit">
        <button type="submit" disabled={loading}><Calculator size={19} aria-hidden="true" /> {loading ? "계산하는 중…" : "예상 한도 계산하기"}</button>
        {pricePreview ? <small>{won(pricePreview)} · {regionName(form.regionCode)}</small> : null}
        <small>입력한 소득·자산은 계산에만 쓰고 저장하지 않아요.</small>
      </div>
    </form>

    {result ? <section className="loan-results" ref={resultRef} aria-label="계산 결과"><Results result={result.response} priceKrw={result.priceKrw} cashKrw={result.cashKrw} /></section> : null}
  </main>;
}

function MoneyField({ label, eok, man, onEok, onMan, required, optional, hint }: {
  label: React.ReactNode; eok: string; man: string; onEok: (v: string) => void; onMan: (v: string) => void; required?: boolean; optional?: boolean; hint?: string;
}) {
  const total = fromEokMan(eok, man);
  return <div className="loan-field">
    <span className="loan-label">{label} {required ? <em>필수</em> : optional ? <small>선택</small> : null}</span>
    <div className="loan-money">
      <div className="loan-input-unit"><input inputMode="numeric" aria-label="억" value={eok} onChange={(event) => onEok(event.target.value)} placeholder="0" /><span>억</span></div>
      <div className="loan-input-unit"><input inputMode="numeric" aria-label="만원" value={man} onChange={(event) => onMan(event.target.value)} placeholder="0" /><span>만원</span></div>
    </div>
    {hint ? <small className="loan-hint">{hint}</small> : total ? <small className="loan-hint">{won(total)}</small> : null}
  </div>;
}

function Chip({ label, on, onClick, children }: { label: string; on: boolean; onClick: () => void; children: React.ReactNode }) {
  // 용어 풀이 버튼이 안에 들어갈 수 있어 칩 전체를 버튼으로 만들지 않는다. 글자를 눌러도 켜지고 꺼진다.
  return <span className={`loan-chip ${on ? "on" : ""}`}>
    <button type="button" aria-pressed={on} aria-label={label} onClick={onClick}>{on ? <CircleCheck size={16} aria-hidden="true" /> : null}</button>
    <span onClick={onClick}>{children}</span>
  </span>;
}

function Results({ result, priceKrw, cashKrw }: { result: EstimateResponse; priceKrw: number; cashKrw: number }) {
  const noRules = result.rulesetVersionId === "0";
  const costs = result.costs;
  return <>
    {noRules ? <div className="loan-banner warn"><CircleAlert size={18} aria-hidden="true" /><div><strong>아직 검토를 마친 규정이 없어요</strong>
      <p>대출 규정은 관리자가 공식 원문과 맞춰 본 뒤에만 계산에 써요. 지금은 숫자 대신 &apos;확인 필요&apos;로 보여드려요.</p></div></div> : null}

    <div className="loan-summary">
      <div><span>집값</span><strong>{won(priceKrw)}</strong></div>
      <div><span>+ 부대비용</span><strong>{won(costs.totalKrw)}</strong></div>
      <div><span>− 가진 현금</span><strong>{won(cashKrw)}</strong></div>
      <div className="total"><span>대출로 채워야 할 돈</span><strong className="need">{won(Math.max(0, result.needKrw))}</strong></div>
      <small>지역: {REGION_CLASS_LABEL[result.regionClass] ?? result.regionClass} · 기준일 {result.asOfDate}</small>
    </div>

    <details className="loan-costs">
      <summary>부대비용 {won(costs.totalKrw)} <ChevronDown size={16} aria-hidden="true" /></summary>
      <dl>
        <dt>취득세</dt><dd>{won(costs.acquisitionTaxKrw)}</dd>
        <dt>지방교육세</dt><dd>{won(costs.educationTaxKrw)}</dd>
        {costs.ruralTaxKrw ? <><dt>농어촌특별세</dt><dd>{won(costs.ruralTaxKrw)}</dd></> : null}
        {costs.reliefKrw ? <><dt>생애최초 감면</dt><dd>-{won(costs.reliefKrw)}</dd></> : null}
        <dt>중개보수(상한)</dt><dd>{won(costs.brokerFeeKrw)}</dd>
      </dl>
      {costs.notes.length ? <ul className="loan-notes">{costs.notes.map((note) => <li key={note}>{note}</li>)}</ul> : null}
    </details>

    <h2 className="loan-results-title">상품별 예상 한도</h2>
    <p className="loan-results-sub">순서는 항상 같아요. 금액이 크다고 더 좋은 상품이라는 뜻은 아니에요.</p>
    <div className="loan-scenarios">{result.scenarios.map((scenario) => <ScenarioCard key={scenario.key} scenario={scenario} />)}</div>

    <footer className="loan-disclaimer">
      <ul>{result.disclaimers.map((text) => <li key={text}>{text}</li>)}</ul>
      <p>규정 버전 {result.rulesetVersionId} · 계산 엔진 {result.engineVersion}{result.pendingRuleDrafts ? ` · 검토 중인 규정 ${result.pendingRuleDrafts}건은 아직 반영하지 않았어요` : ""}</p>
    </footer>
  </>;
}

const STATUS_ICON = { ELIGIBLE: CircleCheck, NOT_ELIGIBLE: CircleX, NEEDS_CHECK: CircleHelp } as const;
const CHECK_ICON = { PASS: CircleCheck, FAIL: CircleX, UNKNOWN: CircleHelp } as const;

function ScenarioCard({ scenario }: { scenario: Scenario }) {
  const Icon = STATUS_ICON[scenario.status];
  const failed = scenario.checks.filter((c) => c.result === "FAIL");
  const unknown = scenario.checks.filter((c) => c.result === "UNKNOWN");
  const amount = scenario.limit.amountKrw;
  const short = scenario.cashGapKrw !== null && scenario.cashGapKrw < 0;
  const sources = useMemo(() => [...new Map(scenario.rules.map((rule) => [rule.sourceUrl, rule])).values()], [scenario.rules]);
  return <article className={`loan-scenario ${scenario.status.toLowerCase()}`}>
    <header>
      <h3>{scenario.title}</h3>
      <span className={`loan-status ${scenario.status.toLowerCase()}`}><Icon size={15} aria-hidden="true" /> {STATUS_LABEL[scenario.status]}</span>
    </header>

    {scenario.status === "NOT_ELIGIBLE" ? <ul className="loan-reasons">{failed.map((c) => <CheckLine key={c.code + c.message} check={c} />)}</ul> : <>
      <div className="loan-amount">
        <span>예상 한도</span>
        <strong>{amount === null ? "계산 보류" : won(amount)}</strong>
        {scenario.rate?.appliedPercent !== null && scenario.rate?.appliedPercent !== undefined ? <small>금리 {percent(scenario.rate.appliedPercent)}{scenario.rate.minPercent !== null && scenario.rate.maxPercent !== null && scenario.rate.minPercent !== scenario.rate.maxPercent ? ` (공시 ${percent(scenario.rate.minPercent)}~${percent(scenario.rate.maxPercent)})` : ""}</small> : null}
      </div>
      {scenario.loanKrw !== null && scenario.payment ? <div className="loan-facts">
        <div><span>이 상품으로 빌릴 돈</span><strong>{won(scenario.loanKrw)}</strong></div>
        <div><span>첫 달 상환액</span><strong>{wonExact(scenario.payment.firstMonthKrw)}</strong></div>
        {/* cashGapKrw = 가진 현금 − 필요한 현금. 음수면 모자람 */}
        <div><span>{short ? "모자라는 현금" : "남는 현금"}</span><strong className={short ? "short" : ""}>{won(Math.abs(scenario.cashGapKrw ?? 0))}</strong></div>
      </div> : null}
      {unknown.length ? <ul className="loan-reasons unknown">{unknown.map((c) => <CheckLine key={c.code + c.message} check={c} />)}</ul> : null}
    </>}

    <details className="loan-more">
      <summary>계산 근거 보기 <ChevronDown size={16} aria-hidden="true" /></summary>
      {scenario.limit.components.length ? <>
        <h4>한도를 정한 기준</h4>
        <ul className="loan-components">
          {scenario.limit.components.map((component) => {
            const binding = scenario.limit.binding.includes(component.item);
            const term = COMPONENT_TERM[component.item];
            return <li key={component.item} className={binding ? "binding" : ""}>
              <span>{term ? <Term id={term}>{component.label}</Term> : component.label}{binding ? <em>이 기준으로 정해짐</em> : null}</span>
              <strong>{component.amountKrw === null ? "-" : won(component.amountKrw)}</strong>
              <small>{component.detail}</small>
            </li>;
          })}
        </ul>
      </> : null}
      {scenario.checks.length ? <><h4>조건 확인</h4>
        <ul className="loan-checks">{scenario.checks.map((c) => <CheckLine key={c.code + c.message} check={c} />)}</ul></> : null}
      {scenario.parts && scenario.parts.length > 1 ? <><h4>나눠 받는 금액</h4><ul className="loan-notes">{scenario.parts.map((part) => <li key={part.product}>{PRODUCT_LABEL[part.product] ?? part.product} {won(part.amountKrw)} · {percent(part.ratePercent)}</li>)}</ul></> : null}
      {scenario.payment ? <>
        <h4>{REPAYMENT_LABEL[scenario.payment.repayment]} · {scenario.payment.months / 12}년 상환</h4>
        <p className="loan-pay-line">마지막 달 {wonExact(scenario.payment.lastMonthKrw)} · 이자 합계 {won(scenario.payment.totalInterestKrw)}</p>
        <div className="loan-table-wrap"><table className="loan-years">
          <thead><tr><th>연차</th><th>원금</th><th>이자</th><th>남은 돈</th></tr></thead>
          <tbody>{scenario.payment.years.slice(0, 5).map((row) => <tr key={row.year}><td>{row.year}년</td><td>{won(row.principalKrw)}</td><td>{won(row.interestKrw)}</td><td>{won(row.balanceKrw)}</td></tr>)}</tbody>
        </table></div>
      </> : null}
      {scenario.rate?.basis ? <p className="loan-pay-line"><Info size={14} aria-hidden="true" /> {scenario.rate.basis}</p> : null}
      {scenario.notes.length ? <><h4>함께 알아 둘 점</h4><ul className="loan-notes">{scenario.notes.map((note) => <li key={note}>{note}</li>)}</ul></> : null}
      {sources.length ? <><h4>근거 규정 출처</h4><ul className="loan-sources">{sources.map((rule) => <li key={rule.sourceUrl}>
        <a href={rule.sourceUrl} target="_blank" rel="noopener noreferrer">{hostLabel(rule.sourceUrl)} <ExternalLink size={13} aria-hidden="true" /></a>
        {rule.sourcePublishedAt ? <small>{rule.sourcePublishedAt} 공시</small> : null}
        <small>{ITEM_LABEL[rule.item] ?? rule.item}</small>
      </li>)}</ul></> : null}
    </details>
  </article>;
}

function CheckLine({ check }: { check: Check }) {
  const Icon = CHECK_ICON[check.result];
  return <li className={`loan-check ${check.result.toLowerCase()}`}><Icon size={16} aria-hidden="true" /><span>{check.message}</span></li>;
}

function hostLabel(url: string) {
  try {
    const host = new URL(url).hostname.replace(/^www\./, "");
    if (host.includes("fsc.go.kr")) return "금융위원회";
    if (host.includes("nhuf.molit.go.kr")) return "주택도시기금";
    if (host.includes("hf.go.kr")) return "한국주택금융공사";
    if (host.includes("fss.or.kr")) return "금융감독원 금융상품한눈에";
    if (host.includes("molit.go.kr")) return "국토교통부";
    if (host.includes("law.go.kr")) return "국가법령정보센터";
    return host;
  } catch {
    return url;
  }
}
