"use client";

import { useCallback, useEffect, useState } from "react";
import { useLocalRaw } from "@/components/account/use-local";
import { AD_CATEGORIES, admin, type ReportedItem, type Verification } from "@/lib/community";

// 다른 관리자 화면과 같은 키를 써서 한 번만 로그인한다.
const TOKEN_KEY = "housing-lab-admin-token";

export default function AdminCommunity() {
  const token = useLocalRaw(TOKEN_KEY) ?? "";
  const [draft, setDraft] = useState("");
  const [verifs, setVerifs] = useState<Verification[]>([]);
  const [reports, setReports] = useState<ReportedItem[]>([]);
  const [pins, setPins] = useState<Array<Record<string, string | boolean | null>>>([]);
  const [image, setImage] = useState<{ id: string; url: string } | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [pin, setPin] = useState({ kind: "AD", board: "ALL", regionCode: "", adCategory: AD_CATEGORIES[0] as string, advertiser: "", title: "", body: "", linkUrl: "" });

  const load = useCallback(() => {
    if (!token) return Promise.resolve();
    return Promise.all([admin.verifications(token), admin.reports(token), admin.pins(token)])
      .then(([v, r, p]) => { setVerifs(v); setReports(r); setPins(p); setMessage(null); })
      .catch((err) => setMessage(err instanceof Error ? err.message : "불러오지 못했어요."));
  }, [token]);
  useEffect(() => { load(); }, [load]);

  const act = async (fn: () => Promise<unknown>, ok: string) => {
    try { await fn(); setMessage(ok); await load(); } catch (err) { setMessage(err instanceof Error ? err.message : "실패했어요."); }
  };

  async function showImage(id: string) {
    const res = await fetch(admin.fileUrl(id), { headers: { "X-Admin-Token": token }, credentials: "include" });
    if (!res.ok) { setMessage("사진을 불러오지 못했어요(이미 지워졌을 수 있어요)."); return; }
    if (image) URL.revokeObjectURL(image.url);
    setImage({ id, url: URL.createObjectURL(await res.blob()) });
  }

  if (!token) return <main className="cm-page"><form className="cm-form" onSubmit={(e) => { e.preventDefault(); localStorage.setItem(TOKEN_KEY, draft); window.dispatchEvent(new Event("mp-local")); }}>
    <h1>커뮤니티 운영</h1><label>관리자 토큰<input type="password" value={draft} onChange={(e) => setDraft(e.target.value)} /></label>
    <button type="submit" className="cm-submit">들어가기</button></form></main>;

  return <main className="cm-page" style={{ maxWidth: 900 }}>
    <h1 style={{ fontFamily: "var(--font-serif)" }}>커뮤니티 운영</h1>
    {message ? <p className="cm-rule" role="status">{message}</p> : null}

    <h2>단지 인증 대기 {verifs.length}</h2>
    <p className="cm-pin-meta">승인·반려하는 즉시 사진 파일을 지워요. 동·호수는 확인하지 않고 단지 이름만 봐요.</p>
    <ul className="cm-list">{verifs.map((v) => <li key={v.id} className="cm-row">
      <strong>{v.buildingName ?? v.buildingId}</strong>
      <small>{v.nickname} · {new Date(v.createdAt).toLocaleString("ko-KR")}</small>
      <div className="cm-actions">
        <button type="button" className="cm-btn" onClick={() => showImage(v.id)}>사진 보기</button>
        <button type="button" className="cm-btn" onClick={() => act(() => admin.review(token, v.id, true), "승인하고 사진을 지웠어요.")}>승인</button>
        <button type="button" className="cm-btn" onClick={() => { const r = window.prompt("반려 사유"); if (r) void act(() => admin.review(token, v.id, false, r), "반려하고 사진을 지웠어요."); }}>반려</button>
      </div>
      {/* 검토용 임시 blob 이미지라 next/image 를 쓰지 않는다 */}
      {/* eslint-disable-next-line @next/next/no-img-element */}
      {image?.id === v.id ? <img src={image.url} alt="인증 사진(검토 후 삭제됨)" style={{ maxWidth: "100%", borderRadius: 12 }} /> : null}
    </li>)}</ul>

    <h2>신고·숨김 글 {reports.length}</h2>
    <ul className="cm-list">{reports.map((r) => <li key={r.targetId} className="cm-row">
      <strong>[{r.targetType === "POST" ? "글" : "댓글"}] {r.title ?? ""} <span className="cm-badge">{r.status}</span></strong>
      <p style={{ whiteSpace: "pre-wrap", margin: 0 }}>{r.body}</p>
      <small>{r.authorNickname} · 신고 {r.reportCount} · 사유 {r.reasons.join(", ")}</small>
      <div className="cm-actions">
        {(["KEEP", "HIDE", "DELETE"] as const).map((d) => <button key={d} type="button" className="cm-btn" onClick={() => act(() => admin.moderate(token, r.targetType, r.targetId, d), "처리했어요.")}>
          {d === "KEEP" ? "다시 보이기" : d === "HIDE" ? "숨김 유지" : "삭제"}</button>)}
        {r.authorId ? (["WARN", "RESTRICT", "BAN"] as const).map((a) => <button key={a} type="button" className="cm-btn" onClick={() => {
          const reason = window.prompt("제재 사유");
          if (reason) void act(() => admin.sanction(token, r.authorId!, a, reason), "제재를 기록했어요.");
        }}>{a === "WARN" ? "경고" : a === "RESTRICT" ? "글쓰기 제한" : "탈퇴 처리"}</button>) : null}
      </div>
    </li>)}</ul>

    <h2>광고·공지 고정글</h2>
    <p className="cm-pin-meta">광고는 게시판마다 1개만 보여요. 생활 제휴만 받고 분양·매물·중개사 광고는 서버에서 거부해요. 지역은 그 게시판·단지의 지역으로만 맞춰요.</p>
    <ul className="cm-list">{pins.map((p) => <li key={String(p.id)} className="cm-row">
      <strong>{p.kind === "AD" ? "광고" : "공지"} · {String(p.title)} {p.active ? "" : "(꺼짐)"}</strong>
      <small>{String(p.board)} · {String(p.regionCode ?? "전체 지역")} · {String(p.advertiser ?? "")}</small>
      <div className="cm-actions"><button type="button" className="cm-btn" onClick={() => act(() => admin.setPinActive(token, String(p.id), !p.active), "바꿨어요.")}>{p.active ? "끄기" : "켜기"}</button></div>
    </li>)}</ul>
    <form className="cm-form cm-card" style={{ marginTop: 12 }} onSubmit={(e) => { e.preventDefault(); void act(() => admin.createPin(token, pin), "등록했어요."); }}>
      <label>종류<select value={pin.kind} onChange={(e) => setPin({ ...pin, kind: e.target.value })}><option value="AD">광고</option><option value="NOTICE">운영 공지</option></select></label>
      <label>게시판<select value={pin.board} onChange={(e) => setPin({ ...pin, board: e.target.value })}><option value="ALL">전체</option><option value="COMPLEX">우리 단지</option></select></label>
      <label>지역 코드(비우면 전체)<input value={pin.regionCode} onChange={(e) => setPin({ ...pin, regionCode: e.target.value })} placeholder="11350" /></label>
      {pin.kind === "AD" ? <>
        <label>광고 분류<select value={pin.adCategory} onChange={(e) => setPin({ ...pin, adCategory: e.target.value })}>{AD_CATEGORIES.map((c) => <option key={c}>{c}</option>)}</select></label>
        <label>광고주<input value={pin.advertiser} onChange={(e) => setPin({ ...pin, advertiser: e.target.value })} /></label>
        <label>링크(https)<input value={pin.linkUrl} onChange={(e) => setPin({ ...pin, linkUrl: e.target.value })} /></label>
      </> : null}
      <label>제목<input value={pin.title} onChange={(e) => setPin({ ...pin, title: e.target.value })} maxLength={80} required /></label>
      <label>내용<textarea value={pin.body} onChange={(e) => setPin({ ...pin, body: e.target.value })} maxLength={1000} required /></label>
      <button type="submit" className="cm-submit">등록</button>
    </form>
  </main>;
}
