"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useId, useRef, useState } from "react";
import { CircleUserRound, Menu, X } from "lucide-react";
import BrandMark from "@/components/brand-mark";

/** 지도가 첫 화면. 나머지 화면은 여기서 간다. */
const NAV = [
  { href: "/", label: "지도" },
  { href: "/then", label: "그때라면?" },
  { href: "/compare", label: "비교" },
  { href: "/loan/guide", label: "대출 가이드" },
  { href: "/community", label: "이웃 이야기" },
];
const MORE = [
  { href: "/about", label: "데이터·계산 방법" },
  { href: "/terms", label: "이용약관" },
  { href: "/privacy", label: "개인정보처리방침" },
];

function isActive(pathname: string, href: string) {
  return href === "/" ? pathname === "/" : pathname === href || pathname.startsWith(`${href}/`);
}

/**
 * 모든 화면 위쪽 줄: 로고 · (가운데 슬롯) · 메뉴 · 내 정보.
 * 넓은 화면은 메뉴를 바로 보여 주고, 좁은 화면은 메뉴 버튼으로 연다.
 */
export default function AppHeader({ children, className = "" }: { children?: React.ReactNode; className?: string }) {
  const pathname = usePathname() ?? "/";
  const [open, setOpen] = useState(false);
  const menuId = useId();
  const wrapRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    wrapRef.current?.querySelector<HTMLElement>(".shell-menu a")?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") { setOpen(false); buttonRef.current?.focus(); }
    };
    const onDown = (e: PointerEvent) => {
      if (!wrapRef.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("keydown", onKey);
    document.addEventListener("pointerdown", onDown);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.removeEventListener("pointerdown", onDown);
    };
  }, [open]);

  return <header className={`app-header shell-header ${className}`}>
    <Link href="/" className="brand" aria-label="맘편한 우리집 지도 화면">
      <BrandMark />
      <strong className="wordmark">맘편한 <em>우리집</em></strong>
    </Link>
    {children ? <div className="shell-slot">{children}</div> : <span className="shell-spacer" />}
    <nav className="shell-nav" aria-label="주요 메뉴">
      {NAV.map((item) => <Link key={item.href} href={item.href} aria-current={isActive(pathname, item.href) ? "page" : undefined}>{item.label}</Link>)}
    </nav>
    <div className="shell-tools" ref={wrapRef}>
      <button ref={buttonRef} type="button" className="shell-me shell-menu-btn" aria-expanded={open} aria-controls={menuId}
        aria-label="메뉴" onClick={() => setOpen((v) => !v)}>
        {open ? <X size={22} aria-hidden="true" /> : <Menu size={22} aria-hidden="true" />}
      </button>
      {open ? <nav id={menuId} className="shell-menu" aria-label="전체 메뉴" onClick={(e) => { if ((e.target as HTMLElement).closest("a")) setOpen(false); }}>
        <ul>{NAV.map((item) => <li key={item.href}><Link href={item.href} aria-current={isActive(pathname, item.href) ? "page" : undefined}>{item.label}</Link></li>)}</ul>
        <ul className="shell-menu-more">{MORE.map((item) => <li key={item.href}><Link href={item.href}>{item.label}</Link></li>)}</ul>
      </nav> : null}
      <Link href="/my" className="shell-me" aria-label="내 정보" aria-current={isActive(pathname, "/my") ? "page" : undefined}><CircleUserRound size={22} aria-hidden="true" /></Link>
    </div>
  </header>;
}
