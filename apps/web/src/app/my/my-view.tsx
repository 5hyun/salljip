"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { ArrowLeft } from "lucide-react";
import {
  type AlertSubscription, type AppNotification, type BuildingName, type CompareList, type DeletionPreview, type SavedResult,
  addAlert, buildingHref, deleteAccount, getAlerts, getBuildingNames, getCompareLists, getDeletionPreview, getFavorites, getNotifications,
  getSavedResults, logout, markNotificationsRead, removeAlert, removeCompareList, removeFavorite, removeSavedResult, updateSettings,
} from "@/lib/account";
import { LoginButtons } from "@/components/account/login-sheet";
import { afterLogin, useAccount } from "@/components/account/use-account";
import "@/components/account/account.css";

const REGIONS: Array<[string, string]> = [["11350", "서울 노원구"], ["11320", "서울 도봉구"], ["11305", "서울 강북구"], ["11260", "서울 중랑구"]];

/** 결과 다시 열기 주소. 그때라면·비교 화면이 쿼리로 조건을 받는다. */
function resultHref(r: SavedResult) {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(r.params)) if (v !== null && typeof v !== "object") q.set(k, String(v));
  return r.kind === "THEN" ? `/then?${q}` : `/compare?${q}`;
}

export default function MyView() {
  const router = useRouter();
  const { user, loading, refresh } = useAccount();
  const [favorites, setFavorites] = useState<string[]>([]);
  const [lists, setLists] = useState<CompareList[]>([]);
  const [results, setResults] = useState<SavedResult[]>([]);
  const [alerts, setAlerts] = useState<AlertSubscription[]>([]);
  const [notes, setNotes] = useState<AppNotification[]>([]);
  const [names, setNames] = useState<Record<string, BuildingName>>({});
  const [preview, setPreview] = useState<DeletionPreview | null>(null);
  const [region, setRegion] = useState(REGIONS[0][0]);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => Promise.all([getFavorites(), getCompareLists(), getSavedResults(), getAlerts(), getNotifications()])
    .then(async ([f, l, r, a, n]) => {
      setFavorites(f); setLists(l); setResults(r); setAlerts(a); setNotes(n);
      const found = await getBuildingNames([...new Set([...f, ...l.flatMap((x) => x.buildingIds)])]);
      setNames(Object.fromEntries(found.map((b) => [b.id, b])));
    })
    .catch((err) => setError(err instanceof Error ? err.message : "불러오지 못했어요.")), []);

  useEffect(() => {
    if (user?.agreed) load();
    else if (user && !user.agreed) router.replace("/login/welcome?next=/my");
  }, [user, load, router]);

  if (loading) return <main className="acc-page"><p className="acc-muted">불러오는 중…</p></main>;
  if (!user) {
    return <main className="acc-page">
      <Link href="/" className="acc-back"><ArrowLeft size={18} aria-hidden="true" /> 처음으로</Link>
      <h1>내 정보</h1>
      <p className="acc-muted">로그인하면 관심 단지·비교 목록·저장한 결과를 모아 볼 수 있어요.</p>
      <div className="acc-card"><LoginButtons returnTo="/my" onDevLogin={async () => { await afterLogin(); router.refresh(); }} /></div>
    </main>;
  }
  const name = (id: string) => names[id]?.name ?? "단지";
  const unread = notes.filter((n) => !n.read).length;

  return <main className="acc-page">
    <Link href="/" className="acc-back"><ArrowLeft size={18} aria-hidden="true" /> 처음으로</Link>
    <h1>{user.nickname}님</h1>
    {error ? <p className="acc-error" role="alert">{error}</p> : null}

    <h2>새 실거래 알림 {unread ? <span className="acc-badge-new">{unread}</span> : null}</h2>
    {notes.length ? <ul className="acc-list">{notes.map((n) => <li key={n.id}><Link href={n.link}>{n.title}</Link><small className="acc-muted">{new Date(n.createdAt).toLocaleDateString("ko-KR")}</small></li>)}</ul>
      : <p className="acc-muted">아직 새 알림이 없어요.</p>}
    {unread ? <button type="button" className="acc-link-btn" onClick={async () => { await markNotificationsRead(); void load(); }}>모두 읽음</button> : null}

    <h2>관심 지역</h2>
    <ul className="acc-list">{alerts.map((a) => <li key={a.id}><span>{a.regionName ?? a.regionCode} · {a.tradeType === "SALE" ? "매매" : "전세"}</span>
      <button type="button" className="acc-link-btn" onClick={async () => { await removeAlert(a.id); void load(); }}>빼기</button></li>)}</ul>
    <form style={{ display: "flex", gap: 8, marginTop: 8 }} onSubmit={async (e) => {
      e.preventDefault();
      try { await addAlert({ regionCode: region, tradeType: "SALE" }); void load(); } catch (err) { setError(err instanceof Error ? err.message : "추가하지 못했어요."); }
    }}>
      <label className="sr-only" htmlFor="alert-region">관심 지역</label>
      <select id="alert-region" className="acc-input" value={region} onChange={(e) => setRegion(e.target.value)} style={{ flex: 1 }}>
        {REGIONS.map(([code, label]) => <option key={code} value={code}>{label}</option>)}
      </select>
      <button type="submit" className="acc-save">추가</button>
    </form>
    <p className="acc-fine">새 실거래가 들어오면 다음 날 아침 여기에 알려 드려요. 문자·메일은 보내지 않아요.</p>

    <h2>관심 단지</h2>
    {favorites.length ? <ul className="acc-list">{favorites.map((id) => <li key={id}><Link href={buildingHref(id)}>{name(id)}</Link>
      <button type="button" className="acc-link-btn" onClick={async () => { await removeFavorite(id); void load(); }}>빼기</button></li>)}</ul>
      : <p className="acc-muted">단지 상세에서 ♡를 누르면 여기에 모여요.</p>}

    <h2>비교 목록</h2>
    {lists.length ? <ul className="acc-list">{lists.map((l) => <li key={l.id}><Link href={`/compare?buildings=${l.buildingIds.join(",")}`}>{l.buildingIds.map(name).join(" · ")}</Link>
      <button type="button" className="acc-link-btn" onClick={async () => { await removeCompareList(l.id); void load(); }}>지우기</button></li>)}</ul>
      : <p className="acc-muted">단지 2~3곳을 비교에 담고 저장하면 여기에 모여요.</p>}

    <h2>저장한 결과</h2>
    {results.length ? <ul className="acc-list">{results.map((r) => <li key={r.id}><Link href={resultHref(r)}>{r.title}</Link>
      <button type="button" className="acc-link-btn" onClick={async () => { await removeSavedResult(r.id); void load(); }}>지우기</button></li>)}</ul>
      : <p className="acc-muted">그때라면·비교 결과에서 &quot;이 결과 저장&quot;을 누르면 여기에 모여요.</p>}

    <h2>설정</h2>
    <div className="acc-card">
      {([["easyLanguage", "쉬운 말로 보기"], ["largeText", "글자 크게 보기"], ["alertsEnabled", "새 실거래 알림 받기"], ["showComplexBadge", "커뮤니티에 우리 단지 배지 보이기"], ["marketingOptIn", "새 기능 소식 받기"]] as const)
        .map(([key, label]) => <label key={key} className="acc-toggle"><span>{label}</span>
          <input type="checkbox" checked={user[key]} onChange={async (e) => { await updateSettings({ [key]: e.target.checked }); await refresh(); }} /></label>)}
    </div>

    <h2>계정</h2>
    <div style={{ display: "grid", gap: 10 }}>
      <button type="button" className="acc-later" onClick={async () => { await logout(); await refresh(); router.push("/"); }}>로그아웃</button>
      {preview === null ? <button type="button" className="acc-link-btn" onClick={async () => setPreview(await getDeletionPreview())}>회원 탈퇴</button> : <div className="acc-card" role="region" aria-label="회원 탈퇴">
        <p><strong>탈퇴하면 바로 지워져요.</strong> 되돌릴 수 없어요.</p>
        <ul>
          <li>관심 단지 {preview.favorites}곳, 비교 목록 {preview.compareLists}개, 저장한 결과 {preview.savedResults}개</li>
          <li>알림 {preview.notifications}건과 관심 지역</li>
          <li>{preview.verifiedComplex ? "단지 인증 기록" : "로그인 정보와 닉네임"}</li>
          {preview.posts + preview.comments > 0 ? <li>커뮤니티 글 {preview.posts}개·댓글 {preview.comments}개는 다른 이웃의 대화가 끊기지 않게 내용은 남고, 작성자가 &quot;탈퇴한 회원&quot;으로 바뀌어요. 먼저 지우고 싶으면 글에서 지워 주세요.</li> : null}
        </ul>
        <button type="button" className="acc-danger" onClick={async () => { await deleteAccount(); await refresh(); router.push("/"); }}>탈퇴하기</button>
        <button type="button" className="acc-link-btn" onClick={() => setPreview(null)}>취소</button>
      </div>}
    </div>
  </main>;
}
