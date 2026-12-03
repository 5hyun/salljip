"use client";

import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from "react";
import { Check, ExternalLink, Eye, LogOut, RefreshCw, RotateCw, X } from "lucide-react";
import {
  AdminAuthError, approveLoanRules, collectLoanSource, getLoanAdmin, getLoanAdminRule, getLoanAdminRules, previewLoanRules,
  rejectLoanRule, resolveLoanAlert, retireLoanRule,
} from "@/lib/api";
import {
  type AdminRule, type AdminRuleDetail, type AdminRuleRow, conditionText, ITEM_LABEL, type LoanAdminOverview, type LoanPreview,
  percent, PRODUCT_LABEL, STATUS_LABEL, won,
} from "@/lib/loan";
import styles from "./page.module.css";

// 사용량 관리자 화면과 같은 키를 써서 한 번만 로그인한다. 토큰은 이 브라우저에만 둔다.
const TOKEN_KEY = "housing-lab-admin-token";
const REVIEWER_KEY = "housing-lab-admin-reviewer";
let memoryToken = "";
const listeners = new Set<() => void>();
function readToken() { try { return localStorage.getItem(TOKEN_KEY) ?? memoryToken; } catch { return memoryToken; } }
function saveToken(token: string) {
  memoryToken = token;
  try { if (token) localStorage.setItem(TOKEN_KEY, token); else localStorage.removeItem(TOKEN_KEY); } catch { /* 메모리로 대신 */ }
  listeners.forEach((listener) => listener());
}
function subscribe(listener: () => void) { listeners.add(listener); return () => { listeners.delete(listener); }; }

const ALERT_LABEL: Record<string, string> = {
  SOURCE_CHANGED: "출처 내용 변경", NEW_DRAFTS: "검토할 규정 후보", FETCH_FAILED: "수집 실패", STRUCTURE_CHANGED: "페이지 구조 변경 의심",
  ROBOTS_BLOCKED: "robots.txt 차단", MANUAL_CHECK_DUE: "수동 확인 필요", RULE_EXPIRING: "규정 시행 종료 임박",
  EXTRACTION_REJECTED: "자동 추출 후보 탈락", MISSING_KEY: "API 키 없음",
};
const ORIGIN_LABEL: Record<string, string> = { SEED: "초기값", API: "공식 API", LLM: "자동 추출", MANUAL: "직접 입력" };
const TABS = [["draft", "검토 대기"], ["approved", "승인됨"], ["rejected", "반려"], ["retired", "내림"]] as const;
const time = (iso: string | null) => iso ? new Date(iso).toLocaleString("ko-KR", { timeZone: "Asia/Seoul", month: "numeric", day: "numeric", hour: "2-digit", minute: "2-digit" }) : "-";

function value(rule: AdminRule) {
  if (rule.valueNum === null) return rule.valueText ?? "-";
  if (rule.unit === "KRW") return `${won(rule.valueNum)}`;
  if (rule.unit === "%") return percent(rule.valueNum, 3);
  return `${rule.valueNum} ${rule.unit ?? ""}`.trim();
}

export default function LoanAdmin() {
  const token = useSyncExternalStore(subscribe, readToken, () => null);
  const [draftToken, setDraftToken] = useState("");
  const [overview, setOverview] = useState<LoanAdminOverview | null>(null);
  const [rows, setRows] = useState<AdminRuleRow[]>([]);
  const [tab, setTab] = useState<string>("draft");
  const [product, setProduct] = useState("");
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [preview, setPreview] = useState<{ ids: string; data: LoanPreview } | null>(null);
  const [detail, setDetail] = useState<AdminRuleDetail | null>(null);
  const [reviewer, setReviewer] = useState(() => { if (typeof window === "undefined") return ""; try { return localStorage.getItem(REVIEWER_KEY) ?? ""; } catch { return ""; } });
  const [busy, setBusy] = useState<string | null>(null);
  const [message, setMessage] = useState<{ kind: "ok" | "error"; text: string } | null>(null);
  const [reloadKey, setReloadKey] = useState(0);

  const fail = useCallback((err: unknown) => {
    if (err instanceof AdminAuthError) { saveToken(""); setMessage({ kind: "error", text: err.message }); return; }
    setMessage({ kind: "error", text: err instanceof Error ? err.message : "요청이 실패했어요." });
  }, []);

  useEffect(() => {
    if (!token) return;
    let cancelled = false;
    Promise.all([getLoanAdmin(token), getLoanAdminRules(token, tab, product || undefined)])
      .then(([nextOverview, nextRows]) => { if (cancelled) return; setOverview(nextOverview); setRows(nextRows); })
      .catch((err) => { if (!cancelled) fail(err); });
    return () => { cancelled = true; };
  }, [token, tab, product, reloadKey, fail]);

  const visible = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return rows;
    return rows.filter(({ rule }) => [rule.product, rule.item, ITEM_LABEL[rule.item], conditionText(rule.conditions), rule.note, rule.sourceUrl]
      .some((text) => text?.toLowerCase().includes(q)));
  }, [rows, query]);
  const selectedIds = useMemo(() => [...selected].sort(), [selected]);
  const selectionKey = selectedIds.join(",");
  const previewFresh = preview !== null && preview.ids === selectionKey;

  if (token === null) return null;
  if (!token) {
    return <main className={styles.page}>
      <form className={styles.login} onSubmit={(event) => { event.preventDefault(); if (draftToken.trim()) { setMessage(null); saveToken(draftToken.trim()); } }}>
        <h1>대출 규정 검토</h1>
        <p>관리자 토큰(ADMIN_TOKEN)을 넣어 주세요. 이 브라우저에만 저장돼요.</p>
        {message?.kind === "error" ? <p className={styles.error}>{message.text}</p> : null}
        <input type="password" value={draftToken} onChange={(event) => setDraftToken(event.target.value)} placeholder="관리자 토큰" autoComplete="current-password" />
        <button type="submit" className={styles.primary}>들어가기</button>
      </form>
    </main>;
  }

  const reload = () => setReloadKey((key) => key + 1);
  const rememberReviewer = (name: string) => { setReviewer(name); try { localStorage.setItem(REVIEWER_KEY, name); } catch { /* 무시 */ } };
  const toggle = (id: string) => setSelected((current) => { const next = new Set(current); if (next.has(id)) next.delete(id); else next.add(id); return next; });
  const toggleAll = () => setSelected((current) => current.size === visible.length ? new Set() : new Set(visible.map((row) => row.rule.id)));

  async function run<T>(label: string, action: () => Promise<T>, done: (result: T) => string) {
    setBusy(label);
    setMessage(null);
    try {
      const result = await action();
      setMessage({ kind: "ok", text: done(result) });
      return result;
    } catch (err) {
      fail(err);
      return null;
    } finally {
      setBusy(null);
    }
  }

  const doPreview = () => run("preview", () => previewLoanRules(token, selectedIds), (data) => {
    setPreview({ ids: selectionKey, data });
    const changed = data.personas.filter((p) => p.changed.length).length;
    return `미리보기: 표준 가구 ${data.personas.length}곳 가운데 ${changed}곳의 결과가 달라져요.`;
  });

  const doApprove = async (ids: string[]) => {
    if (!reviewer.trim()) { setMessage({ kind: "error", text: "검토자 이름을 먼저 적어 주세요." }); return; }
    if (!window.confirm(`${ids.length}개 규정을 승인할까요? 승인하면 바로 계산에 쓰여요.`)) return;
    const result = await run("approve", () => approveLoanRules(token, ids, reviewer.trim(), ""), (r) => `${r.approved}개 승인. 새 규정 버전 ${r.rulesetVersionId}`);
    if (result) { setSelected(new Set()); setPreview(null); setDetail(null); reload(); }
  };

  const doReject = async (id: string) => {
    const note = window.prompt("반려 사유를 적어 주세요.");
    if (!note?.trim()) return;
    const result = await run("reject", () => rejectLoanRule(token, id, reviewer.trim() || "admin", note.trim()), () => "반려했어요.");
    if (result) { setDetail(null); reload(); }
  };

  const doRetire = async (id: string) => {
    const note = window.prompt("이 규정을 내리는 사유를 적어 주세요. 내리면 새 버전부터 계산에 쓰이지 않아요.");
    if (!note?.trim()) return;
    const result = await run("retire", () => retireLoanRule(token, id, reviewer.trim() || "admin", note.trim()), (r) => `내렸어요. 새 규정 버전 ${r.rulesetVersionId}`);
    if (result) { setDetail(null); reload(); }
  };

  const openDetail = (id: string) => { getLoanAdminRule(token, id).then(setDetail).catch(fail); };

  return <main className={styles.page}>
    <header className={styles.header}>
      <div><h1>대출 규정 검토</h1><p>승인한 규정만 계산에 쓰여요. 자동 수집·추출 결과도 여기서 사람이 확인한 뒤에만 반영돼요.</p></div>
      <div className={styles.headerActions}>
        <label className={styles.reviewer}>검토자 <input value={reviewer} onChange={(event) => rememberReviewer(event.target.value)} placeholder="이름" /></label>
        <button type="button" className={styles.ghost} onClick={reload}><RefreshCw size={16} aria-hidden="true" /> 새로고침</button>
        <button type="button" className={styles.ghost} onClick={() => saveToken("")}><LogOut size={16} aria-hidden="true" /> 나가기</button>
      </div>
    </header>

    {message?.text ? <p className={message.kind === "ok" ? styles.okBox : styles.error} role="status">{message.text}</p> : null}

    {overview ? <div className={styles.cards}>
      <div className={styles.card}><h3>계산에 쓰는 규정</h3><p className={styles.big}>v{overview.rulesetVersionId}<small>{overview.approved}개</small></p></div>
      <div className={styles.card}><h3>검토 대기</h3><p className={styles.big}>{overview.drafts}<small>건</small></p></div>
      <div className={styles.card}><h3>열린 알림</h3><p className={styles.big}>{overview.openAlerts}<small>건</small></p></div>
      <div className={styles.card}><h3>자동 수집</h3>
        <p>{overview.scheduledCollect ? <span className={styles.ok}>켜짐</span> : <span className={styles.muted}>꺼짐 (LOAN_COLLECT_ENABLED)</span>}</p>
        <p>LLM 후보 추출: {overview.llmEnabled ? <span className={styles.ok}>켜짐 · {overview.llmModel}</span> : <span className={styles.muted}>꺼짐 (OPENAI_API_KEY 없음)</span>}</p>
        <p>외부 알림: {overview.webhookEnabled ? <span className={styles.ok}>웹훅 켜짐</span> : <span className={styles.muted}>화면 알림만</span>}</p>
      </div>
    </div> : null}

    {overview?.alerts.length ? <section className={styles.section}>
      <h2>알림</h2>
      <ul className={styles.alerts}>{overview.alerts.map((alert) => <li key={alert.id}>
        <div><strong>{ALERT_LABEL[alert.kind] ?? alert.kind}</strong>{alert.sourceId ? <span className={styles.tag}>{alert.sourceId}</span> : null}<span className={styles.muted}>{time(alert.createdAt)}</span></div>
        <p>{alert.message}</p>
        <button type="button" className={styles.ghost} onClick={() => run("resolve", () => resolveLoanAlert(token, alert.id), () => "알림을 처리 완료로 표시했어요.").then(reload)}><Check size={15} aria-hidden="true" /> 처리 완료</button>
      </li>)}</ul>
    </section> : null}

    <section className={styles.section}>
      <div className={styles.toolbar}>
        <div className={styles.tabs} role="tablist">{TABS.map(([key, label]) => <button key={key} role="tab" aria-selected={tab === key} type="button" onClick={() => { setTab(key); setSelected(new Set()); setPreview(null); }}>{label}</button>)}</div>
        <select value={product} onChange={(event) => { setProduct(event.target.value); setSelected(new Set()); }} aria-label="상품">
          <option value="">모든 상품</option>
          {["COMMON", "BANK", "DIDIMDOL", "BOGEUMJARI", "NEWBORN_DIDIMDOL"].map((p) => <option key={p} value={p}>{PRODUCT_LABEL[p]}</option>)}
        </select>
        <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="항목·조건·메모 검색" aria-label="검색" />
      </div>

      {tab === "draft" && selected.size ? <div className={styles.selectionBar}>
        <strong>{selected.size}개 선택</strong>
        <button type="button" className={styles.ghost} disabled={busy !== null} onClick={doPreview}><Eye size={16} aria-hidden="true" /> 영향 미리보기</button>
        <button type="button" className={styles.primary} disabled={busy !== null || !previewFresh} onClick={() => doApprove(selectedIds)} title={previewFresh ? "" : "먼저 영향 미리보기를 확인해 주세요"}><Check size={16} aria-hidden="true" /> 선택 승인</button>
        {!previewFresh ? <span className={styles.muted}>승인 전에 미리보기를 먼저 봐요.</span> : null}
      </div> : null}

      {previewFresh && preview ? <PreviewTable data={preview.data} /> : null}

      <div className={styles.tableWrap}>
        <table className={styles.table}>
          <thead><tr>
            {tab === "draft" ? <th><input type="checkbox" aria-label="모두 선택" checked={visible.length > 0 && selected.size === visible.length} onChange={toggleAll} /></th> : null}
            <th>상품</th><th>항목</th><th>값</th><th>조건</th><th>시행</th><th>경로</th><th>출처</th>
          </tr></thead>
          <tbody>{visible.map(({ rule, origin }) => <tr key={rule.id} className={selected.has(rule.id) ? styles.selectedRow : ""}>
            {tab === "draft" ? <td><input type="checkbox" aria-label="선택" checked={selected.has(rule.id)} onChange={() => toggle(rule.id)} /></td> : null}
            <td>{PRODUCT_LABEL[rule.product] ?? rule.product}</td>
            <td><button type="button" className={styles.linkButton} onClick={() => openDetail(rule.id)}>{ITEM_LABEL[rule.item] ?? rule.item}</button></td>
            <td className={styles.num}>{value(rule)}</td>
            <td className={styles.cond}>{conditionText(rule.conditions)}</td>
            <td>{rule.effectiveFrom}{rule.effectiveTo ? ` ~ ${rule.effectiveTo}` : ""}</td>
            <td><span className={`${styles.tag} ${styles[`origin${origin}`] ?? ""}`}>{ORIGIN_LABEL[origin] ?? origin}</span></td>
            <td><a href={rule.sourceUrl} target="_blank" rel="noopener noreferrer" className={styles.source}>{new URL(rule.sourceUrl).hostname.replace(/^www\./, "")} <ExternalLink size={12} aria-hidden="true" /></a></td>
          </tr>)}</tbody>
        </table>
        {!visible.length ? <p className={styles.muted}>해당하는 규정이 없어요.</p> : null}
      </div>
    </section>

    {overview ? <section className={styles.section}>
      <h2>출처 수집 상태</h2>
      <div className={styles.tableWrap}><table className={styles.table}>
        <thead><tr><th>출처</th><th>종류</th><th>robots.txt</th><th>마지막 성공</th><th>마지막 변경</th><th>연속 실패</th><th>최근 오류</th><th /></tr></thead>
        <tbody>{overview.sources.map((source) => <tr key={source.id}>
          <td><a href={source.url} target="_blank" rel="noopener noreferrer" className={styles.source}>{source.name} <ExternalLink size={12} aria-hidden="true" /></a><br /><small className={styles.muted}>{source.termsNote}</small></td>
          <td>{source.kind}{source.tier === 2 ? " · 2순위" : ""}{source.enabled ? "" : " · 꺼짐"}</td>
          <td>{source.kind !== "PAGE" ? "-" : source.robotsAllowed === null ? "확인 전" : source.robotsAllowed ? <span className={styles.ok}>허용</span> : <span className={styles.fail}>차단</span>}</td>
          <td>{time(source.lastSuccessAt)}</td><td>{time(source.lastChangedAt)}</td>
          <td className={source.consecutiveFailures ? styles.fail : ""}>{source.consecutiveFailures}</td>
          <td className={styles.cond}>{source.lastError ?? ""}</td>
          <td>{source.enabled ? <button type="button" className={styles.ghost} disabled={busy !== null} onClick={() => run(`collect-${source.id}`, () => collectLoanSource(token, source.id), (o) => `${source.name}: ${o.message}${o.newDrafts ? ` · 새 후보 ${o.newDrafts}건` : ""}`).then(reload)}>
            <RotateCw size={15} aria-hidden="true" className={busy === `collect-${source.id}` ? styles.spin : ""} /> 지금 수집</button> : null}</td>
        </tr>)}</tbody>
      </table></div>
    </section> : null}

    {detail ? <RuleDrawer detail={detail} busy={busy !== null} onClose={() => setDetail(null)} onApprove={() => doApprove([detail.row.rule.id])}
      onReject={() => doReject(detail.row.rule.id)} onRetire={() => doRetire(detail.row.rule.id)}
      onPreview={() => run("preview", () => previewLoanRules(token, [detail.row.rule.id]), (data) => { setSelected(new Set([detail.row.rule.id])); setPreview({ ids: detail.row.rule.id, data }); setDetail(null); return "미리보기를 표 위에 띄웠어요."; })} /> : null}
  </main>;
}

function PreviewTable({ data }: { data: LoanPreview }) {
  return <div className={styles.preview}>
    <h3>영향 미리보기 <small className={styles.muted}>지금 규정(v{data.baseVersionId}) → 선택한 {data.draftCount}개를 더했을 때 · 가상의 표준 가구 기준</small></h3>
    {data.personas.map((persona) => <details key={persona.key} open={persona.changed.length > 0}>
      <summary><strong>{persona.label}</strong> {persona.changed.length ? <span className={styles.changed}>{persona.changed.length}개 상품 달라짐</span> : <span className={styles.muted}>변화 없음</span>}</summary>
      <table className={styles.table}>
        <thead><tr><th>상품</th><th>지금</th><th>승인하면</th></tr></thead>
        <tbody>{persona.before.map((before, index) => {
          const after = persona.after[index];
          const changed = persona.changed.includes(before.scenario);
          const cell = (c: typeof before) => `${STATUS_LABEL[c.status]} · ${c.limitKrw === null ? "한도 -" : won(c.limitKrw)}${c.ratePercent === null ? "" : ` · ${percent(c.ratePercent)}`}`;
          return <tr key={before.scenario} className={changed ? styles.changedRow : ""}><td>{PRODUCT_LABEL[before.scenario] ?? before.scenario}</td><td>{cell(before)}</td><td>{cell(after)}</td></tr>;
        })}</tbody>
      </table>
    </details>)}
  </div>;
}

function RuleDrawer({ detail, busy, onClose, onApprove, onReject, onRetire, onPreview }: {
  detail: AdminRuleDetail; busy: boolean; onClose: () => void; onApprove: () => void; onReject: () => void; onRetire: () => void; onPreview: () => void;
}) {
  const { row, currentApproved, snapshotExcerpt, snapshotDiff } = detail;
  const rule = row.rule;
  return <div className={styles.drawerBackdrop} onClick={onClose}>
    <aside className={styles.drawer} onClick={(event) => event.stopPropagation()} role="dialog" aria-label="규정 상세">
      <header><h2>{PRODUCT_LABEL[rule.product] ?? rule.product} · {ITEM_LABEL[rule.item] ?? rule.item}</h2><button type="button" className={styles.ghost} onClick={onClose} aria-label="닫기"><X size={18} /></button></header>
      <dl className={styles.dl}>
        <dt>상태</dt><dd>{rule.status} · {ORIGIN_LABEL[row.origin] ?? row.origin}</dd>
        <dt>값</dt><dd className={styles.num}><strong>{value(rule)}</strong>{rule.valueText && rule.valueNum !== null ? <small> ({rule.valueText})</small> : null}</dd>
        <dt>조건</dt><dd>{conditionText(rule.conditions)}</dd>
        <dt>시행</dt><dd>{rule.effectiveFrom}{rule.effectiveTo ? ` ~ ${rule.effectiveTo}` : " ~"}</dd>
        <dt>출처</dt><dd><a href={rule.sourceUrl} target="_blank" rel="noopener noreferrer" className={styles.source}>{rule.sourceUrl} <ExternalLink size={12} aria-hidden="true" /></a>{rule.sourcePublishedAt ? ` · ${rule.sourcePublishedAt} 공시` : ""}</dd>
        {rule.note ? <><dt>메모</dt><dd>{rule.note}</dd></> : null}
        {row.reviewedBy ? <><dt>검토</dt><dd>{row.reviewedBy} · {time(row.reviewedAt)}{row.reviewNote ? ` · ${row.reviewNote}` : ""}</dd></> : null}
      </dl>
      <h3>지금 승인된 같은 기준</h3>
      {currentApproved.length ? <ul className={styles.compare}>{currentApproved.map((old) => <li key={old.id}><span>{value(old)}</span> → <strong>{value(rule)}</strong> <small className={styles.muted}>{old.effectiveFrom} 시행분과 비교</small></li>)}</ul>
        : <p className={styles.muted}>없음 (새 기준)</p>}
      {row.evidenceQuote ? <><h3>근거 문장 (원문 그대로)</h3><blockquote className={styles.quote}>{row.evidenceQuote}</blockquote></> : null}
      {snapshotExcerpt ? <><h3>수집한 원문 일부</h3><pre className={styles.pre}>{snapshotExcerpt}</pre></> : null}
      {snapshotDiff ? <><h3>그때 바뀐 줄</h3><pre className={styles.pre}>{snapshotDiff}</pre></> : null}
      <div className={styles.drawerActions}>
        {rule.status === "draft" ? <>
          <button type="button" className={styles.ghost} disabled={busy} onClick={onPreview}><Eye size={16} aria-hidden="true" /> 영향 미리보기</button>
          <button type="button" className={styles.ghost} disabled={busy} onClick={onReject}><X size={16} aria-hidden="true" /> 반려</button>
          <button type="button" className={styles.primary} disabled={busy} onClick={onApprove}><Check size={16} aria-hidden="true" /> 승인</button>
        </> : rule.status === "approved" ? <button type="button" className={styles.ghost} disabled={busy} onClick={onRetire}>이 규정 내리기</button> : null}
      </div>
    </aside>
  </div>;
}
