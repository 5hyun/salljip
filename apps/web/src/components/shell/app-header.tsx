"use client";

import Link from "next/link";
import { CircleUserRound } from "lucide-react";
import BrandMark from "@/components/brand-mark";
import { updateSettings, useSettings } from "@/lib/settings";

/**
 * 모든 화면 위쪽 줄. 큰 제목 없이 로고 · (가운데 슬롯) · 쉬운 말 · 글자 크게 · 내 정보.
 * 토글 값은 이 기기에만 저장한다.
 */
export default function AppHeader({ children, className = "" }: { children?: React.ReactNode; className?: string }) {
  const settings = useSettings();
  return <header className={`app-header shell-header ${className}`}>
    <Link href="/" className="brand" aria-label="맘편한 우리집 처음 화면">
      <BrandMark />
      <strong className="wordmark">맘편한 <em>우리집</em></strong>
    </Link>
    {children ? <div className="shell-slot">{children}</div> : <span className="shell-spacer" />}
    <div className="shell-tools" role="group" aria-label="보기 설정">
      <button type="button" className="shell-toggle" aria-pressed={settings.easy} onClick={() => updateSettings({ easy: !settings.easy })}>
        쉬운 말
      </button>
      <button type="button" className="shell-toggle" aria-pressed={settings.large} onClick={() => updateSettings({ large: !settings.large })}>
        글자 크게
      </button>
      <Link href="/my" className="shell-me" aria-label="내 정보"><CircleUserRound size={22} aria-hidden="true" /></Link>
    </div>
  </header>;
}
