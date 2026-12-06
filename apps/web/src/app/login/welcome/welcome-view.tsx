"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { BadgeCheck, Smartphone } from "lucide-react";
import { agree, completeIdentity, getIdentityConfig, getProviders } from "@/lib/account";
import { identityResultFromUrl, openIdentityVerification } from "@/lib/identity";
import { LocalForm } from "@/components/account/login-sheet";
import { afterLogin, refreshAccount, useAccount } from "@/components/account/use-account";
import "@/components/account/account.css";

/**
 * 회원가입 한 화면. 위에서부터 차례로:
 *   ① 아이디·비밀번호 만들기 (카카오·네이버로 들어왔으면 건너뜀)
 *   ② 휴대폰 본인인증 (서버에 포트원 키가 있을 때만)
 *   ③ 약관 동의와 닉네임 → 시작
 * 앞 단계를 마쳐야 다음 단계가 열린다.
 */
export default function WelcomeView() {
  const params = useSearchParams();
  const router = useRouter();
  const rawNext = params.get("next");
  const next = rawNext?.startsWith("/") && !rawNext.startsWith("//") ? rawNext : "/";
  const { me, user, loading } = useAccount();
  const [identityOn, setIdentityOn] = useState<boolean | null>(null);
  const [localOn, setLocalOn] = useState<boolean | null>(null);
  // 휴대폰 방식으로 돌아왔으면 주소에 결과가 있다(처음 그릴 때 한 번만 읽는다).
  const [fromUrl] = useState(() => identityResultFromUrl(new URLSearchParams(params.toString())));
  const [verifying, setVerifying] = useState(Boolean(fromUrl && "id" in fromUrl));
  const [terms, setTerms] = useState(false);
  const [privacy, setPrivacy] = useState(false);
  const [marketing, setMarketing] = useState(false);
  const [nicknameDraft, setNickname] = useState<string | null>(null);
  const nickname = nicknameDraft ?? user?.nickname ?? "";
  const [error, setError] = useState<string | null>(fromUrl && "error" in fromUrl ? fromUrl.error : null);
  const [busy, setBusy] = useState(false);
  const handledRedirect = useRef(false);
  const identityRef = useRef<HTMLButtonElement>(null);
  const termsRef = useRef<HTMLInputElement>(null);
  const verified = Boolean(me?.loggedIn && me.identityVerified);
  const selfPath = `/login/welcome?next=${encodeURIComponent(next)}`;

  useEffect(() => { if (user?.agreed) router.replace(next); }, [user?.agreed, router, next]);
  useEffect(() => { getIdentityConfig().then((c) => setIdentityOn(c.enabled)).catch(() => setIdentityOn(false)); }, []);
  useEffect(() => {
    getProviders().then((list) => setLocalOn(list.some((p) => p.id === "local" && p.available))).catch(() => setLocalOn(false));
  }, []);
  // 아이디 가입을 못 하는 서버인데 로그인도 안 했으면 로그인 화면(카카오·네이버)으로.
  useEffect(() => {
    if (!loading && !user && localOn === false) router.replace(`/login?next=${encodeURIComponent(next)}`);
  }, [loading, user, localOn, router, next]);

  // 휴대폰 방식: 인증 페이지에서 돌아오면 주소의 결과를 서버에서 확인하고 주소를 정리한다.
  useEffect(() => {
    if (handledRedirect.current || !user || !fromUrl) return;
    handledRedirect.current = true;
    router.replace(selfPath);
    if ("error" in fromUrl) return;
    completeIdentity(fromUrl.id)
      .then(() => refreshAccount())
      .catch((err) => setError(err instanceof Error ? err.message : "본인인증을 확인하지 못했어요."))
      .finally(() => setVerifying(false));
  }, [fromUrl, user, router, selfPath]);

  const verifyNow = async () => {
    setError(null);
    setVerifying(true);
    try {
      const result = await openIdentityVerification("signup", selfPath);
      if (result) {
        await completeIdentity(result.id);
        await refreshAccount();
        termsRef.current?.focus();
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "본인인증을 마치지 못했어요.");
    } finally {
      setVerifying(false);
    }
  };

  const accountMade = async () => {
    await refreshAccount();
    // 다음 단계로 초점을 옮긴다(화면 읽기 프로그램이 이어서 읽게).
    requestAnimationFrame(() => (identityOn ? identityRef.current : termsRef.current)?.focus());
  };

  if (loading || identityOn === null || (!user && localOn === null)) return <main className="acc-page"><p className="acc-muted">불러오는 중…</p></main>;

  const needAccount = !user;
  const needIdentity = identityOn === true && !verified;
  let step = 0;
  const accountStep = needAccount ? ++step : 0;
  const identityStep = identityOn ? ++step : 0;
  const termsStep = ++step;
  const all = terms && privacy && marketing;

  return <main className="acc-page">
    <h1>회원가입</h1>
    <p className="acc-muted">{needAccount ? "아이디를 만들고, " : ""}{identityOn ? "본인인증과 " : ""}두 가지 동의를 마치면 바로 시작해요.</p>

    {needAccount ? <section className="acc-card" aria-labelledby="signup-title">
      <h2 id="signup-title" className="acc-step">{accountStep}. 아이디·비밀번호 만들기</h2>
      <LocalForm mode="signup" onDone={accountMade} />
      <p className="acc-fine">이미 아이디가 있거나 카카오·네이버로 시작하려면 <Link href={`/login?next=${encodeURIComponent(next)}`}>로그인</Link></p>
    </section> : null}

    {identityOn ? <section className={`acc-card acc-identity ${needAccount ? "acc-step-off" : ""}`} aria-labelledby="idv-title">
      <h2 id="idv-title" className="acc-step">{verified ? <><BadgeCheck size={20} aria-hidden="true" /> 본인인증을 마쳤어요</> : `${identityStep}. 휴대폰 본인인증`}</h2>
      {verified ? <p className="acc-muted">한 사람이 한 계정만 쓸 수 있게 확인했어요.</p> : <>
        <p className="acc-muted">PASS 앱이나 문자로 인증해요. 한 사람 한 계정, 만 14세 이상만 가입할 수 있어요.</p>
        <button ref={identityRef} type="button" className="acc-primary acc-with-icon" disabled={verifying || needAccount} aria-busy={verifying || undefined} onClick={verifyNow}>
          <Smartphone size={18} aria-hidden="true" />{verifying ? "확인하는 중…" : "PASS로 본인인증"}
        </button>
        {needAccount ? <p className="acc-fine">아이디를 먼저 만들어 주세요.</p> : null}
        <p className="acc-fine">이름·생년월일·전화번호는 저장하지 않아요. 중복 가입을 막는 식별값(암호화)과 만 14세 이상 여부만 남겨요.
          인증은 (주)코리아포트원과 통신사 인증 대행사가 처리해요.</p>
      </>}
    </section> : null}

    <form className={`acc-card ${needAccount || needIdentity ? "acc-step-off" : ""}`} aria-labelledby="terms-title" onSubmit={async (e) => {
      e.preventDefault();
      if (!terms || !privacy) { setError("필수 항목 두 가지에 동의해 주세요."); termsRef.current?.focus(); return; }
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
      <h2 id="terms-title" className="acc-step">{termsStep}. 약관 동의와 닉네임</h2>
      <fieldset disabled={needAccount || needIdentity} style={{ border: 0, margin: 0, padding: 0, minWidth: 0 }}>
        <label className="acc-check"><input ref={termsRef} type="checkbox" checked={all} onChange={(e) => { setTerms(e.target.checked); setPrivacy(e.target.checked); setMarketing(e.target.checked); }} /><span><strong>모두 동의</strong></span></label>
        <label className="acc-check"><input type="checkbox" checked={terms} onChange={(e) => setTerms(e.target.checked)} /><span><em>필수</em>이용약관 <Link href="/terms" target="_blank">보기</Link></span></label>
        <label className="acc-check"><input type="checkbox" checked={privacy} onChange={(e) => setPrivacy(e.target.checked)} /><span><em>필수</em>개인정보 처리방침 <Link href="/privacy" target="_blank">보기</Link></span></label>
        <label className="acc-check"><input type="checkbox" checked={marketing} onChange={(e) => setMarketing(e.target.checked)} /><span>선택 · 새 기능 소식 받기(언제든 끌 수 있어요)</span></label>
        <label style={{ display: "grid", gap: 6, marginTop: 16 }}>
          <span>닉네임 (한글·영문·숫자 2~12자)</span>
          <input className="acc-input" name="nickname" autoComplete="nickname" value={nickname} onChange={(e) => setNickname(e.target.value)} maxLength={12} required />
        </label>
        <p className="acc-error acc-status" role="status">{error ?? ""}</p>
        {needAccount ? <p className="acc-fine">아이디를 먼저 만들어 주세요.</p> : needIdentity ? <p className="acc-fine">본인인증을 먼저 마쳐 주세요.</p> : null}
        <button type="submit" className="acc-primary" aria-busy={busy || undefined}>{busy ? "저장하는 중…" : "시작하기"}</button>
      </fieldset>
    </form>
  </main>;
}
