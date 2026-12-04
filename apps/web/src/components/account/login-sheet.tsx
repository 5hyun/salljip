"use client";

import { useEffect, useRef, useState } from "react";
import { usePathname } from "next/navigation";
import { X } from "lucide-react";
import { devLogin, getProviders, loginUrl, type ProviderInfo } from "@/lib/account";
import { useAccount } from "./use-account";
import "./account.css";

const PROVIDER_STYLE: Record<string, string> = { kakao: "kakao", naver: "naver", apple: "apple", dev: "dev" };

/** 로그인 버튼 묶음. 키가 없는 제공자는 숨긴다. */
export function LoginButtons({ returnTo, onDevLogin }: { returnTo: string; onDevLogin?: () => void }) {
  const [providers, setProviders] = useState<ProviderInfo[] | null>(null);
  const [nickname, setNickname] = useState("");
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    getProviders().then(setProviders).catch(() => setProviders([]));
  }, []);
  const available = (providers ?? []).filter((p) => p.available);
  if (providers === null) return <p className="acc-muted">로그인 방법을 불러오는 중…</p>;
  if (available.length === 0) return <p className="acc-muted">지금은 로그인을 준비하고 있어요. 저장 없이 모든 화면은 그대로 쓸 수 있어요.</p>;
  return <div className="acc-providers">
    {available.filter((p) => p.id !== "dev").map((p) => <a key={p.id} className={`acc-provider ${PROVIDER_STYLE[p.id]}`} href={loginUrl(p.id, returnTo)}>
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
