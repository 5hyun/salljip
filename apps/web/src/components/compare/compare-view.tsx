"use client";

import Link from "next/link";
import { Calculator, ChevronDown, CircleAlert, Pencil, RotateCcw, Share2 } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { SaveResultButton } from "@/components/account/save-button";
import AppHeader from "@/components/shell/app-header";
import EokInput from "@/components/shell/eok-input";
import { compare, createShare, type Assumption, type CompareRequest, type CompareResponse } from "@/lib/complex";
import { areaLabel, eok, koreanMoney, monthLabel } from "@/lib/format";
import { useSettings, useWords } from "@/lib/settings";

const KIND_LABEL: Record<Assumption["kind"], string> = { OBSERVED: "실제 값", ESTIMATED: "추정", ASSUMED: "기본 가정", USER: "직접 입력" };

export type CompareStart = { complex?: string; name?: string; area?: number; month?: string; price?: number; equity?: number; loan?: number };

function pct(v: number) {
  const s = Math.abs(v) < 0.05 ? "0%" : `${v > 0 ? "+" : "−"}${Math.abs(v).toFixed(1)}%`;
  return s;
}

/** 같은 기간·같은 돈으로 3가지를 한 줄씩. "유리하다"는 결론 없이 숫자와 조건만. */
export default function CompareView({ start }: { start: CompareStart }) {
  const { unit } = useSettings();
  const w = useWords();
  const defaultEquity = start.equity ?? (start.price ? Math.round(start.price * 0.5 / 10_000) * 10_000 : 300_000_000);
  const [req, setReq] = useState<CompareRequest>({
    complexId: start.complex ?? null, areaM2: start.area ?? null,
    startMonth: start.month ?? "2021-11", purchasePriceKrw: start.price ?? null,
    // 가진 돈을 모르면 집값의 절반(없으면 3억)으로 시작하고, 대출은 비워 두어 모자란 만큼 빌렸다고 계산한다.
    equityKrw: defaultEquity,
    loanKrw: start.loan ?? null,
  });
  const [data, setData] = useState<CompareResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [openAssume, setOpenAssume] = useState(false);
  const [showAmounts, setShowAmounts] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);

  const run = useCallback((r: CompareRequest) => {
    setError(null);
    compare(r).then(setData).catch((e) => setError(e instanceof Error ? e.message : "계산하지 못했어요."));
  }, []);
  // 첫 계산(응답이 오면 상태를 바꾼다)
  useEffect(() => {
    compare(req).then(setData).catch((e) => setError(e instanceof Error ? e.message : "계산하지 못했어요."));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const assumption = (key: string) => data?.assumptions.find((a) => a.key === key);
  const setNum = (key: keyof CompareRequest, v: number | null) => setReq((r) => ({ ...r, [key]: v }));

  async function share() {
    if (!data) return;
    setMsg("만드는 중…");
    try {
      const { id } = await createShare("COMPARE", {
        name: start.name ?? null, areaM2: req.areaM2, startMonth: data.startMonth, endMonth: data.endMonth,
        rows: data.rows.map((r) => ({ key: r.key, label: r.label, available: r.available, gainPercent: r.gainPercent, ...(showAmounts ? { finalNetWorthKrw: r.finalNetWorthKrw, gainKrw: r.gainKrw } : {}) })),
        showAmounts, equityKrw: req.equityKrw, loanKrw: Number(assumption("loan")?.value) || 0, version: data.version,
      });
      const url = `${window.location.origin}/s/${id}`;
      if (navigator.share) await navigator.share({ title: "샀다면 vs 전세+투자", url }).catch(() => undefined);
      else await navigator.clipboard.writeText(url);
      setMsg("공유 링크를 복사했어요");
    } catch {
      setMsg("공유 링크를 만들지 못했어요");
    }
  }

  const price = assumption("purchasePrice")?.value;
  return <div className="screen compare-screen past-mode">
    <AppHeader />
    <main className="screen-main" id="main">
      <h1 className="page-title">샀다면 vs 전세+투자</h1>
      <p className="lead">{start.name ? <><b>{start.name}</b>{req.areaM2 ? ` ${areaLabel(req.areaM2, unit)}` : ""} · </> : null}{monthLabel(req.startMonth)}부터 지금까지, 같은 돈으로 세 가지를 나란히 봐요.</p>

      {error ? <div className="notice-box" role="alert"><CircleAlert size={18} aria-hidden="true" />{error}</div> : null}
      {!data && !error ? <div aria-busy="true"><div className="skeleton-block" /></div> : null}

      {data ? <>
        <ul className="result-lines" aria-label="결과">
          {data.rows.map((r) => <li key={r.key} className={r.available ? "" : "off"}>
            <span className="rl-label">{r.label}</span>
            {r.available ? <>
              <strong className="rl-amount">{koreanMoney(r.finalNetWorthKrw)}</strong>
              <em className={`rl-pct ${r.gainPercent > 0.05 ? "up" : r.gainPercent < -0.05 ? "down" : ""}`}>{pct(r.gainPercent)}</em>
              <small className="rl-basis">{r.gainKrw >= 0 ? "+" : "−"}{eok(Math.abs(r.gainKrw))} · {r.basis}</small>
            </> : <small className="rl-basis">자료 연결 전 · {r.missingReason}</small>}
          </li>)}
        </ul>
        <p className="hint">{w(`${monthLabel(data.startMonth)} → ${monthLabel(data.endMonth)} (${data.months}개월). 금액은 지금 시점에 남는 순자산이에요.`, `${data.months}개월 동안 각각 했다면, 지금 내 몫으로 남는 돈이에요.`)}</p>
        <p className="hint">매달 나가는 돈: 샀다면 {eok(data.monthlyOutlayBuyKrw)} · 전세라면 {eok(data.monthlyOutlayJeonseKrw)}{data.jeonseLoanKrw > 0 ? ` (전세대출 ${eok(data.jeonseLoanKrw)} 가정)` : ""}</p>

        <section className="assume">
          <button type="button" className="assume-toggle" aria-expanded={openAssume} onClick={() => setOpenAssume(!openAssume)}>
            가정 펼치기 · 금리·취득세·보유비·전세보증금<ChevronDown size={18} aria-hidden="true" />
          </button>
          {openAssume ? <div className="assume-body">
            <table className="assume-tbl">
              <caption className="sr-only">계산에 쓴 값</caption>
              <tbody>{data.assumptions.map((a) => <tr key={a.key}>
                <th scope="row">{a.label}</th>
                <td>{typeof a.value === "number" ? (a.key.endsWith("Rate") ? `${a.value}%` : koreanMoney(a.value)) : a.value}</td>
                {a.key === "equity" && start.equity == null && req.equityKrw === defaultEquity
                  ? <td><i className="kind assumed">기본 가정</i><small>그때 집값의 절반으로 시작했어요. 아래에서 바꿀 수 있어요.</small></td>
                  : <td><i className={`kind ${a.kind.toLowerCase()}`}>{KIND_LABEL[a.kind]}</i>{a.note ? <small>{a.note}</small> : null}</td>}
              </tr>)}</tbody>
            </table>
            <form className="form-stack" onSubmit={(e) => { e.preventDefault(); run(req); }}>
              <EokInput name="equity" label="가진 돈" value={req.equityKrw} onChange={(v) => setNum("equityKrw", v)} />
              <EokInput name="loan" label="대출 가정" value={req.loanKrw ?? (Number(assumption("loan")?.value) || 0)} onChange={(v) => setNum("loanKrw", v)} hint={req.loanKrw == null ? "지금은 모자란 만큼으로 계산했어요" : "정확히 모르면 0"} />
              <EokInput name="price" label="그때 집값" value={req.purchasePriceKrw ?? (typeof price === "number" ? price : 0)} onChange={(v) => setNum("purchasePriceKrw", v || null)} />
              <EokInput name="deposit" label="그때 전세보증금" value={req.jeonseDepositKrw ?? (Number(assumption("jeonseDeposit")?.value) || 0)} onChange={(v) => setNum("jeonseDepositKrw", v || null)} />
              <label className="num-field">대출 금리(연, %)
                <input inputMode="decimal" value={req.loanRatePercent ?? (Number(assumption("loanRate")?.value) || "")} onChange={(e) => setNum("loanRatePercent", e.target.value === "" ? null : Number(e.target.value.replace(/[^\d.]/g, "")))} />
              </label>
              <EokInput name="acq" label="취득세 등" value={req.acquisitionCostKrw ?? (Number(assumption("acquisitionCost")?.value) || 0)} onChange={(v) => setNum("acquisitionCostKrw", v)} />
              <label className="num-field">보유비(월, 만원)
                <input inputMode="numeric" value={req.holdingCostMonthlyKrw != null ? req.holdingCostMonthlyKrw / 10_000 : Math.round((Number(assumption("holdingCost")?.value) || 0) / 10_000)}
                  onChange={(e) => setNum("holdingCostMonthlyKrw", Number(e.target.value.replace(/\D/g, "")) * 10_000)} />
              </label>
              <div className="row-actions">
                <button type="submit" className="primary-btn">이 값으로 다시 계산</button>
                <button type="button" className="ghost-btn" onClick={() => { const base = { complexId: req.complexId, areaM2: req.areaM2, startMonth: req.startMonth, purchasePriceKrw: start.price ?? null, equityKrw: req.equityKrw, loanKrw: req.loanKrw }; setReq(base); run(base); }}><RotateCcw size={15} aria-hidden="true" />기본값으로</button>
              </div>
            </form>
          </div> : null}
        </section>

        <div className="data-caution"><CircleAlert size={16} aria-hidden="true" /><p><strong>알아두세요</strong>수수료·세금 일부는 빠져 있고, 과거 결과일 뿐 앞으로도 같다는 뜻이 아니에요. {data.notices.join(" ")} <Link href="/about#compare">계산 방법</Link></p></div>
        <p className="source-line">출처: {data.sources.join(" · ")} · 계산 버전 {data.version}</p>

        <Link className="link-card" href={`/loan?${new URLSearchParams({ price: String(req.purchasePriceKrw ?? (typeof price === "number" ? price : 0)), name: start.name ?? "" })}`}>
          <Calculator size={20} aria-hidden="true" /><span><strong>대출 예상 한도 보기</strong><small>지금 규정으로 이 가격이면 얼마까지인지 계산해요</small></span>
        </Link>

        <section className="share-row">
          <label className="check"><input type="checkbox" checked={showAmounts} onChange={(e) => setShowAmounts(e.target.checked)} />공유할 때 가진 돈·대출 금액도 보이기</label>
          <div className="row-actions">
            <button type="button" className="ghost-btn" onClick={share}><Share2 size={16} aria-hidden="true" />공유 카드 만들기</button>
            <SaveResultButton kind="compare" title={`${start.name ?? "비교"} ${monthLabel(req.startMonth)}`} params={{ complex: req.complexId ?? "", area: req.areaM2 ? String(req.areaM2) : "", month: req.startMonth }} />
          </div>
          {msg ? <p className="small-status" role="status">{msg}</p> : null}
        </section>
      </> : null}
      <Link href={start.complex ? `/complex/${start.complex}` : "/then"} className="text-link"><Pencil size={15} aria-hidden="true" />{start.complex ? "단지로 돌아가기" : "그때라면 다시"}</Link>
    </main>
  </div>;
}
