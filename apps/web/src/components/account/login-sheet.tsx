"use client";

import { useEffect, useId, useRef, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import { Eye, EyeOff, X } from "lucide-react";
import { devLogin, getProviders, localLogin, localSignup, loginUrl, type Account, type ProviderInfo } from "@/lib/account";
import { useAccount } from "./use-account";
import "./account.css";

const PROVIDER_STYLE: Record<string, string> = { kakao: "kakao", naver: "naver", dev: "dev" };
const SOCIAL = new Set(["kakao", "naver"]);
const USERNAME = /^[a-z0-9_]{4,20}$/;

/**
 * 아이디·비밀번호 입력 한 벌. 로그인(mode="login")과 회원가입 첫 단계(mode="signup")가 같이 쓴다.
 * 오류는 입력칸에 연결해 읽어 준다(aria-describedby).
 */
export function LocalForm({ mode, onDone, signupHref }: { mode: "login" | "signup"; onDone: (user: Account) => void; signupHref?: string }) {
  const id = useId();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [show, setShow] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<{ field: "username" | "password" | "form"; text: string } | null>(null);
  const userRef = useRef<HTMLInputElement>(null);
  const passRef = useRef<HTMLInputElement>(null);
  const signup = mode === "signup";

  const fail = (field: "username" | "password" | "form", text: string) => {
    setError({ field, text });
    (field === "password" ? passRef : userRef).current?.focus();
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (busy) return;
    const u = username.trim().toLowerCase();
    if (signup && !USERNAME.test(u)) return fail("username", "아이디는 영문 소문자·숫자·밑줄(_) 4~20자로 정해 주세요. 이메일 주소는 쓸 수 없어요.");
    if (!u) return fail("username", "아이디를 입력해 주세요.");
    if (!password) return fail("password", "비밀번호를 입력해 주세요.");
    if (signup && [...password].length < 10) return fail("password", "비밀번호는 10자 이상으로 정해 주세요.");
    if (signup && password.toLowerCase().includes(u)) return fail("password", "비밀번호에 아이디를 넣을 수 없어요.");
    setBusy(true);
    setError(null);
    try {
      const { user }: { user: Account } = signup ? await localSignup(u, password) : await localLogin(u, password);
      setPassword("");
      onDone(user);
    } catch (err) {
      const text = err instanceof Error ? err.message : signup ? "가입하지 못했어요." : "로그인하지 못했어요.";
      fail(signup && /아이디/.test(text) && !/비밀번호/.test(text) ? "username" : signup ? "password" : "form", text);
    } finally {
      setBusy(false);
    }
  };

  const describedBy = (field: "username" | "password") =>
    [signup ? `${id}-hint-${field}` : null, error && (error.field === field || error.field === "form") ? `${id}-err` : null]
      .filter(Boolean).join(" ") || undefined;

  return <form className="acc-local" onSubmit={submit} noValidate>
    <div className="acc-field">
      <label htmlFor={`${id}-u`}>아이디</label>
      <input ref={userRef} id={`${id}-u`} className="acc-input" name="username" value={username} onChange={(e) => setUsername(e.target.value)}
        autoComplete="username" autoCapitalize="none" autoCorrect="off" spellCheck={false} maxLength={20}
        aria-invalid={error?.field === "username" || undefined} aria-describedby={describedBy("username")} />
      {signup ? <small id={`${id}-hint-username`} className="acc-hint">영문 소문자·숫자·밑줄(_) 4~20자</small> : null}
    </div>
    <div className="acc-field">
      <label htmlFor={`${id}-p`}>비밀번호</label>
      <div className="acc-pass">
        <input ref={passRef} id={`${id}-p`} className="acc-input" name="password" type={show ? "text" : "password"} value={password}
          onChange={(e) => setPassword(e.target.value)} autoComplete={signup ? "new-password" : "current-password"} maxLength={64}
          autoCapitalize="none" autoCorrect="off" spellCheck={false}
          aria-invalid={error?.field === "password" || undefined} aria-describedby={describedBy("password")} />
        <button type="button" className="acc-eye" onClick={() => setShow((v) => !v)} aria-pressed={show} aria-label="비밀번호 보기">
          {show ? <EyeOff size={20} aria-hidden="true" /> : <Eye size={20} aria-hidden="true" />}
        </button>
      </div>
      {signup ? <small id={`${id}-hint-password`} className="acc-hint">10자 이상. 아이디는 넣지 말고, 외우기 쉬운 문장형을 추천해요.</small> : null}
    </div>
    <p id={`${id}-err`} className="acc-error" role="status">{error?.text ?? ""}</p>
    {!signup ? <a className="acc-forgot" href="/login/reset">비밀번호를 잊었어요</a> : null}
    <button type="submit" className="acc-primary" aria-busy={busy || undefined}>{busy ? (signup ? "만드는 중…" : "로그인하는 중…") : signup ? "아이디 만들기" : "로그인"}</button>
    {!signup && signupHref ? <p className="acc-signup">처음이세요? <a href={signupHref}>회원가입</a></p> : null}
  </form>;
}

/** 로그인 버튼 묶음. 키가 없는 제공자는 숨긴다. */
export function LoginButtons({ returnTo, onDevLogin }: { returnTo: string; onDevLogin?: () => void }) {
  const router = useRouter();
  const [providers, setProviders] = useState<ProviderInfo[] | null>(null);
  const [nickname, setNickname] = useState("");
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    getProviders().then(setProviders).catch(() => setProviders([]));
  }, []);
  const available = (providers ?? []).filter((p) => p.available);
  if (providers === null) return <p className="acc-muted">로그인 방법을 불러오는 중…</p>;
  if (available.length === 0) return <p className="acc-muted">지금은 로그인을 준비하고 있어요. 저장 없이 모든 화면은 그대로 쓸 수 있어요.</p>;
  const hasLocal = available.some((p) => p.id === "local");
  const social = available.filter((p) => SOCIAL.has(p.id));
  return <div className="acc-providers">
    {hasLocal ? <LocalForm mode="login" signupHref={`/login/welcome?next=${encodeURIComponent(returnTo)}`} onDone={(user) => {
      if (!user.agreed) router.push(`/login/welcome?next=${encodeURIComponent(returnTo)}`);
      else onDevLogin?.();
    }} /> : null}
    {hasLocal && social.length ? <p className="acc-or"><span>또는</span></p> : null}
    {social.map((p) => <a key={p.id} className={`acc-provider ${PROVIDER_STYLE[p.id]}`} href={loginUrl(p.id, returnTo)}>
      {p.label}로 시작
    </a>)}
    {available.some((p) => p.id === "dev") ? <form className="acc-dev" onSubmit={async (e) => {
      e.preventDefault();
      try {
        await devLogin(nickname || "테스트");
        onDevLogin?.();
      } catch (err) {
        setError(err instanceof Error ? err.message : "로그인하지 못했어요.");
      }
    }}>
      <label><span>개발용 로그인(운영에서는 꺼짐)</span><input value={nickname} onChange={(e) => setNickname(e.target.value)} placeholder="닉네임" /></label>
      <button type="submit" className="acc-provider dev">개발용으로 시작</button>
      {error ? <p className="acc-error" role="alert">{error}</p> : null}
    </form> : null}
  </div>;
}

/**
 * 저장할 때만 뜨는 로그인 바텀시트. 화면 아무 데나 한 번 두면 된다(layout 또는 페이지).
 * Esc·바깥 누르기·"다음에 할게요"로 닫으면 하던 화면 그대로.
 */
export default function LoginSheet() {
  const { sheet, closeSheet, completeInPlace, user } = useAccount();
  const pathname = usePathname();
  const panelRef = useRef<HTMLDivElement>(null);
  const lastFocus = useRef<HTMLElement | null>(null);

  useEffect(() => {
    if (!sheet.open) return;
    lastFocus.current = document.activeElement as HTMLElement | null;
    const panel = panelRef.current;
    panel?.querySelector<HTMLElement>("a, button, input")?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") closeSheet();
      if (e.key !== "Tab" || !panel) return;
      const items = [...panel.querySelectorAll<HTMLElement>("a[href], button:not([disabled]), input")];
      if (items.length === 0) return;
      const first = items[0];
      const last = items[items.length - 1];
      if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
      else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
    };
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("keydown", onKey);
      lastFocus.current?.focus?.();
    };
  }, [sheet.open, closeSheet]);

  if (!sheet.open) return null;
  const returnTo = typeof window === "undefined" ? pathname : `${window.location.pathname}${window.location.search}`;
  const needsAgreement = user && !user.agreed;
  return <div className="acc-backdrop" onClick={closeSheet}>
    <div ref={panelRef} className="acc-sheet" role="dialog" aria-modal="true" aria-labelledby="acc-sheet-title" onClick={(e) => e.stopPropagation()}>
      <div className="acc-grabber" aria-hidden="true" />
      <button type="button" className="acc-close" onClick={closeSheet} aria-label="닫기"><X size={20} aria-hidden="true" /></button>
      <h2 id="acc-sheet-title">저장해 두려면 로그인해 주세요</h2>
      <p className="acc-reason">{sheet.reason}</p>
      {needsAgreement ? <a className="acc-provider dev" href={`/login/welcome?next=${encodeURIComponent(returnTo)}`}>약관 동의 마치기</a>
        : <LoginButtons returnTo={returnTo} onDevLogin={completeInPlace} />}
      <p className="acc-fine">이메일·전화번호는 받지 않아요. 닉네임과 로그인 식별값만 저장해요.</p>
      <button type="button" className="acc-later" onClick={closeSheet}>다음에 할게요</button>
    </div>
  </div>;
}
