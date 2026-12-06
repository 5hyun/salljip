"use client";

import Link from "next/link";
import { CircleUserRound } from "lucide-react";
import BrandMark from "@/components/brand-mark";

/**
 * 모든 화면 위쪽 줄. 큰 제목 없이 로고 · (가운데 슬롯) · 내 정보.
 */
export default function AppHeader({ children, className = "" }: { children?: React.ReactNode; className?: string }) {
  return <header className={`app-header shell-header ${className}`}>
    <Link href="/" className="brand" aria-label="맘편한 우리집 처음 화면">
      <BrandMark />
      <strong className="wordmark">맘편한 <em>우리집</em></strong>
    </Link>
    {children ? <div className="shell-slot">{children}</div> : <span className="shell-spacer" />}
    <div className="shell-tools" role="group" aria-label="내 정보">
      <Link href="/my" className="shell-me" aria-label="내 정보"><CircleUserRound size={22} aria-hidden="true" /></Link>
    </div>
  </header>;
}
