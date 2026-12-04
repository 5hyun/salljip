"use client";

import Link from "next/link";
import { ChevronRight, History, Landmark, MapPin, X } from "lucide-react";
import { useEffect, useState } from "react";
import { getStatus } from "@/lib/complex";
import AppHeader from "@/components/shell/app-header";
import SearchBox from "@/components/shell/search-box";
import { updateSettings, useSettings, useWords } from "@/lib/settings";

/** 처음 화면. 큰 제목 없이 검색 → 버튼 두 개(각각 한 줄 설명) → 작은 대출 가이드 입구. 팝업 없음. */
export default function HomeView() {
  const { introSeen } = useSettings();
  const [dataAsOf, setDataAsOf] = useState<string | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    getStatus(controller.signal).then((s) => setDataAsOf(s.dataAsOf ?? null)).catch(() => undefined);
    return () => controller.abort();
  }, []);
  const w = useWords();
  return <div className="screen home-screen">
    <AppHeader />
    <main className="home-main" id="main">
      <SearchBox />
      {!introSeen ? <p className="home-intro">
        <span>{w("국토교통부 실거래가로 단지·동네 시세를 보고, 그때 그 돈이면 지금 얼마일지 계산해 봐요.", "실제로 팔린 값으로 집값을 보고, 예전에 샀다면 지금 얼마일지 알아봐요.")}</span>
        <button type="button" onClick={() => updateSettings({ introSeen: true })} aria-label="소개 문구 닫기"><X size={16} aria-hidden="true" /></button>
      </p> : null}
      <nav className="home-actions" aria-label="바로 가기">
        <Link href="/map" className="home-action now">
          <MapPin size={26} aria-hidden="true" />
          <span><strong>지금 시세 보기</strong><small>{w("단지·동네 실거래가", "요즘 실제로 팔린 값")}</small></span>
          <ChevronRight size={20} aria-hidden="true" />
        </Link>
        <Link href="/then" className="home-action then">
          <History size={26} aria-hidden="true" />
          <span><strong>그때라면?</strong><small>그때 그 돈이면 지금 얼마?</small></span>
          <ChevronRight size={20} aria-hidden="true" />
        </Link>
      </nav>
      <Link href="/loan/guide" className="home-loan"><Landmark size={18} aria-hidden="true" />대출 가이드<ChevronRight size={16} aria-hidden="true" /></Link>
      <footer className="home-foot">
        <p>시세: 국토교통부 실거래가 공개시스템{dataAsOf ? ` · ${dataAsOf} 반영` : ""}</p>
        <p><Link href="/about">데이터·계산 방법</Link> · <Link href="/community">이웃 이야기</Link> · <Link href="/terms">이용약관</Link> · <Link href="/privacy"><b>개인정보처리방침</b></Link></p>
      </footer>
    </main>
  </div>;
}
