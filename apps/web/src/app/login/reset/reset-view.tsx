"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useId, useRef, useState } from "react";
import { ArrowLeft, BadgeCheck, Eye, EyeOff, Smartphone } from "lucide-react";
import { getIdentityConfig, resetPassword } from "@/lib/account";
import { identityResultFromUrl, openIdentityVerification } from "@/lib/identity";
import "@/components/account/account.css";

/**
 * 비밀번호 찾기: ① 본인인증 ② 아이디 + 새 비밀번호.
 * 인증 번호는 서버가 한 번만 받아 주고(30분 안), 바꾸면 모든 기기에서 로그아웃된다.
 */
export default function ResetView() {
  const id = useId();
  const params = useSearchParams();
  const router = useRouter();
  const [enabled, setEnabled] = useState<boolean | null>(null);
  // 휴대폰 방식으로 돌아왔으면 주소에 결과가 있다(처음 그릴 때 한 번만 읽는다).
  const [fromUrl] = useState(() => identityResultFromUrl(new URLSearchParams(params.toString())));
  const [verificationId, setVerificationId] = useState<string | null>(fromUrl && "id" in fromUrl ? fromUrl.id : null);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [show, setShow] = useState(false);
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState<string | null>(fromUrl && "error" in fromUrl ? fromUrl.error : null);
  const userRef = useRef<HTMLInputElement>(null);

  useEffect(() => { getIdentityConfig().then((c) => setEnabled(c.enabled)).catch(() => setEnabled(false)); }, []);
  useEffect(() => { if (fromUrl) router.replace("/login/reset"); }, [fromUrl, router]);
  useEffect(() => { if (verificationId) userRef.current?.focus(); }, [verificationId]);

  if (done) return <main className="acc-page">
    <h1>비밀번호를 바꿨어요</h1>
    <p className="acc-muted">모든 기기에서 로그아웃했어요. 새 비밀번호로 다시 로그인해 주세요.</p>
    <Link className="acc-primary acc-link-primary" href="/login">로그인하러 가기</Link>
  </main>;

  return <main className="acc-page">
    <Link href="/login" className="acc-back"><ArrowLeft size={18} aria-hidden="true" /> 로그인</Link>
    <h1>비밀번호 다시 정하기</h1>
    <p className="acc-muted">가입할 때 한 휴대폰 본인인증으로 계정 주인인지 확인해요.</p>
    {enabled === false ? <p className="acc-card acc-muted">지금은 본인인증을 준비하고 있어서 비밀번호를 다시 정할 수 없어요.</p> : null}

    {enabled ? <section className="acc-card acc-identity" aria-labelledby={`${id}-s1`}>
      <h2 id={`${id}-s1`} className="acc-step">{verificationId ? <><BadgeCheck size={20} aria-hidden="true" /> 본인인증을 마쳤어요</> : "1. 휴대폰 본인인증"}</h2>
      {verificationId ? null : <button type="button" className="acc-primary acc-with-icon" disabled={busy} onClick={async () => {
        setError(null);
        setBusy(true);
        try {
          const result = await openIdentityVerification("reset", "/login/reset");
          if (result) setVerificationId(result.id);
        } catch (err) {
          setError(err instanceof Error ? err.message : "본인인증을 마치지 못했어요.");
        } finally {
          setBusy(false);
        }
      }}><Smartphone size={18} aria-hidden="true" />PASS로 본인인증</button>}
    </section> : null}

    {enabled ? <form className="acc-card acc-local" noValidate onSubmit={async (e) => {
      e.preventDefault();
      if (!verificationId) return setError("본인인증을 먼저 해 주세요.");
      setBusy(true);
      setError(null);
      try {
        await resetPassword(verificationId, username.trim().toLowerCase(), password);
        setPassword("");
        setDone(true);
      } catch (err) {
        setError(err instanceof Error ? err.message : "바꾸지 못했어요.");
        // 서버가 인증 번호를 이미 썼을 수 있으니 처음부터 다시 하게 한다(형식 오류 400은 번호를 쓰기 전에 걸러진다).
        if (err instanceof Error && /만료|다시|맞지 않아요/.test(err.message)) setVerificationId(null);
      } finally {
        setBusy(false);
      }
    }}>
      <h2 className="acc-step">2. 아이디와 새 비밀번호</h2>
      <label className="acc-field" htmlFor={`${id}-u`}>
        <span>아이디</span>
        <input ref={userRef} id={`${id}-u`} className="acc-input" name="username" value={username} onChange={(e) => setUsername(e.target.value)}
          autoComplete="username" autoCapitalize="none" autoCorrect="off" spellCheck={false} maxLength={20} disabled={!verificationId} />
      </label>
      <div className="acc-field">
        <label htmlFor={`${id}-p`}>새 비밀번호</label>
        <div className="acc-pass">
          <input id={`${id}-p`} className="acc-input" name="new-password" type={show ? "text" : "password"} value={password}
            onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" maxLength={64} disabled={!verificationId}
            aria-describedby={`${id}-hint ${id}-err`} />
          <button type="button" className="acc-eye" onClick={() => setShow((v) => !v)} aria-pressed={show} aria-label="비밀번호 보기">
            {show ? <EyeOff size={20} aria-hidden="true" /> : <Eye size={20} aria-hidden="true" />}
          </button>
        </div>
        <small id={`${id}-hint`} className="acc-hint">10자 이상. 아이디는 넣지 말고, 외우기 쉬운 문장형을 추천해요.</small>
      </div>
      <p id={`${id}-err`} className="acc-error" role="status">{error ?? ""}</p>
      <button type="submit" className="acc-primary" disabled={!verificationId || busy}>{busy ? "바꾸는 중…" : "비밀번호 바꾸기"}</button>
    </form> : null}
  </main>;
}
