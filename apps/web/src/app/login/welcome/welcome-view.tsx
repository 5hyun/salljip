"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { agree } from "@/lib/account";
import { afterLogin, useAccount } from "@/components/account/use-account";
import "@/components/account/account.css";

/** 첫 가입 한 화면: 필수 2개 + 선택 1개 + 닉네임 확인 → 끝. 설문·관심 지역 입력은 없다. */
export default function WelcomeView() {
  const params = useSearchParams();
  const router = useRouter();
  const next = params.get("next")?.startsWith("/") ? params.get("next")! : "/";
  const { user, loading } = useAccount();
  const [terms, setTerms] = useState(false);
  const [privacy, setPrivacy] = useState(false);
  const [marketing, setMarketing] = useState(false);
  const [nicknameDraft, setNickname] = useState<string | null>(null);
  const nickname = nicknameDraft ?? user?.nickname ?? "";
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => { if (!loading && !user) router.replace(`/login?next=${encodeURIComponent(next)}`); }, [loading, user, router, next]);
  useEffect(() => { if (user?.agreed) router.replace(next); }, [user?.agreed, router, next]);

  const all = terms && privacy && marketing;
  return <main className="acc-page">
    <h1>반가워요</h1>
    <p className="acc-muted">아래 두 가지에 동의하면 바로 시작해요.</p>
    <form className="acc-card" onSubmit={async (e) => {
      e.preventDefault();
      setBusy(true);
      setError(null);
      try {
        await agree({ terms, privacy, marketing, nickname });
        await afterLogin();
        router.replace(next);
      } catch (err) {
        setError(err instanceof Error ? err.message : "저장하지 못했어요.");
      } finally {
        setBusy(false);
      }
    }}>
      <label className="acc-check"><input type="checkbox" checked={all} onChange={(e) => { setTerms(e.target.checked); setPrivacy(e.target.checked); setMarketing(e.target.checked); }} /><span><strong>모두 동의</strong></span></label>
      <label className="acc-check"><input type="checkbox" checked={terms} onChange={(e) => setTerms(e.target.checked)} /><span><em>필수</em>이용약관 <Link href="/terms" target="_blank">보기</Link></span></label>
      <label className="acc-check"><input type="checkbox" checked={privacy} onChange={(e) => setPrivacy(e.target.checked)} /><span><em>필수</em>개인정보 처리방침 <Link href="/privacy" target="_blank">보기</Link></span></label>
      <label className="acc-check"><input type="checkbox" checked={marketing} onChange={(e) => setMarketing(e.target.checked)} /><span>선택 · 새 기능 소식 받기(언제든 끌 수 있어요)</span></label>
      <label style={{ display: "grid", gap: 6, marginTop: 16 }}>
        <span>닉네임 (한글·영문·숫자 2~12자)</span>
        <input className="acc-input" value={nickname} onChange={(e) => setNickname(e.target.value)} maxLength={12} required />
      </label>
      {error ? <p className="acc-error" role="alert">{error}</p> : null}
      <button type="submit" className="acc-primary" disabled={!terms || !privacy || busy}>{busy ? "저장하는 중…" : "시작하기"}</button>
    </form>
  </main>;
}
