import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import AppHeader from "@/components/shell/app-header";
import type { Share } from "@/lib/complex";
import { serverGet } from "@/lib/server-api";
import { shareSummary } from "@/lib/share-text";

type Params = Promise<{ id: string }>;

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const { id } = await params;
  const share = await serverGet<Share>(`/api/v1/shares/${encodeURIComponent(id)}`);
  if (!share) return { title: "공유 카드" };
  const s = shareSummary(share);
  return { title: s.title, description: s.lines.join(" · "), openGraph: { title: s.title, description: s.lines.join(" · ") }, robots: { index: false } };
}

export default function SharePage({ params }: { params: Params }) {
  return <Suspense fallback={<div className="screen-loading">불러오는 중…</div>}><Inner params={params} /></Suspense>;
}

async function Inner({ params }: { params: Params }) {
  const { id } = await params;
  const share = await serverGet<Share>(`/api/v1/shares/${encodeURIComponent(id)}`);
  return <div className="screen">
    <AppHeader />
    <main className="screen-main narrow" id="main">
      {share ? (() => {
        const s = shareSummary(share);
        return <article className="share-card">
          <p className="share-kind">{share.kind === "THEN" ? "그때라면?" : share.kind === "COMPARE" ? "샀다면 vs 전세+투자" : "단지 시세"}</p>
          <h1>{s.title}</h1>
          <ul>{s.lines.map((l) => <li key={l}>{l}</li>)}</ul>
          <p className="source-line">{s.note}</p>
          <Link className="primary-btn big" href={s.href}>나도 계산해 보기</Link>
        </article>;
      })() : <div className="notice-box">공유 카드를 찾을 수 없거나 기간(180일)이 지났어요. <Link href="/">처음으로</Link></div>}
    </main>
  </div>;
}
