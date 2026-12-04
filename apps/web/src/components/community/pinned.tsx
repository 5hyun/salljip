"use client";

import { ExternalLink, Megaphone, Pin as PinIcon } from "lucide-react";
import { HIDDEN_ADS, hideAd, type Pin } from "@/lib/community";
import { useLocalJson } from "@/components/account/use-local";

/**
 * 고정글: 광고(최대 1개) → 운영 공지. 광고는 "광고" 라벨을 제목 앞에 크게, 공지와 색·아이콘을 다르게.
 * 접힌 한 줄로 보여 주고 펼치면 내용·링크. "이 광고 숨기기"는 이 기기에만 적용.
 */
export default function PinnedPosts({ pins }: { pins: Pin[] }) {
  const hidden = useLocalJson<string[]>(HIDDEN_ADS, []);
  return <>{pins.filter((p) => !(p.kind === "AD" && hidden.includes(p.id))).map((p) => p.kind === "AD"
    ? <details key={p.id} className="cm-pin ad">
        <summary><Megaphone size={16} aria-hidden="true" /><span className="cm-label">광고</span><span className="cm-pin-title">{p.title}</span></summary>
        <div className="cm-pin-body">
          <p>{p.body}</p>
          <p className="cm-pin-meta">광고주 {p.advertiser} · {p.adCategory} · 보고 있는 지역 기준으로만 골라요</p>
          {p.linkUrl ? <a className="cm-pin-link" href={p.linkUrl} target="_blank" rel="noopener noreferrer sponsored">광고주 사이트 <ExternalLink size={13} aria-hidden="true" /></a> : null}
          <button type="button" className="cm-hide-ad" onClick={() => hideAd(p.id)}>이 광고 숨기기</button>
        </div>
      </details>
    : <details key={p.id} className="cm-pin notice">
        <summary><PinIcon size={16} aria-hidden="true" /><span className="cm-label">공지</span><span className="cm-pin-title">{p.title}</span></summary>
        <div className="cm-pin-body"><p>{p.body}</p></div>
      </details>)}</>;
}
