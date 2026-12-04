"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { ArrowLeft, PenLine } from "lucide-react";
import LoginSheet from "@/components/account/login-sheet";
import { useAccount } from "@/components/account/use-account";
import PinnedPosts from "@/components/community/pinned";
import { type BoardPage, CATEGORIES, getBoard, type PostSummary, relativeDate } from "@/lib/community";

export default function CommunityView() {
  const params = useSearchParams();
  const router = useRouter();
  const complexFilter = params.get("complex") ?? undefined; // 단지 상세 "이 단지 이야기"
  const tab = params.get("tab") === "complex" ? "COMPLEX" : "ALL";
  const { me, requireLogin } = useAccount();
  const verified = me?.loggedIn ? me.verifiedBuildingId : "";
  const [category, setCategory] = useState<string | undefined>();
  const [page, setPage] = useState<BoardPage | null>(null);
  const [posts, setPosts] = useState<PostSummary[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);

  const load = useCallback((offset: number) => {
    if (tab === "COMPLEX" && !verified) return Promise.resolve();
    return getBoard({ board: tab, buildingId: tab === "COMPLEX" ? verified : undefined, category, complex: tab === "ALL" ? complexFilter : undefined, offset })
      .then((next) => {
        setPage(next);
        setPosts((prev) => (offset === 0 ? next.posts : [...prev, ...next.posts]));
        setError(null);
      })
      .catch((err) => setError(err instanceof Error ? err.message : "글을 불러오지 못했어요."));
  }, [tab, verified, category, complexFilter]);

  useEffect(() => { load(0); }, [load]);

  const setTab = (next: "ALL" | "COMPLEX") => router.replace(next === "COMPLEX" ? "/community?tab=complex" : "/community");

  return <main className="cm-page">
    <div className="cm-top">
      <Link href="/" className="cm-back"><ArrowLeft size={18} aria-hidden="true" /> 처음으로</Link>
      <Link href="/my" className="cm-back">내 정보</Link>
    </div>
    <h1 style={{ fontFamily: "var(--font-serif)", fontSize: 24, margin: "4px 0" }}>{complexFilter ? "이 단지 이야기" : "이웃 이야기"}</h1>
    {complexFilter ? <p className="cm-pin-meta">이 단지를 인증한 이웃이 전체 게시판에 쓴 글이에요. <Link href="/community">전체 보기</Link></p> : <div className="cm-tabs" role="tablist" aria-label="게시판">
      <button type="button" role="tab" aria-selected={tab === "ALL"} onClick={() => setTab("ALL")}>전체</button>
      <button type="button" role="tab" aria-selected={tab === "COMPLEX"} onClick={() => setTab("COMPLEX")}>우리 단지</button>
    </div>}

    {tab === "COMPLEX" && !verified ? <div className="cm-card">
      <p><strong>내 단지를 인증하고 이웃과 이야기해요.</strong></p>
      <p className="cm-pin-meta">단지 상세 화면의 &quot;내 단지 인증하기&quot;에서 시작해요. 관리비 고지서 사진은 확인하는 즉시 지우고, 동·호수는 저장하지 않아요.</p>
      {!me?.loggedIn ? <button type="button" className="cm-btn" onClick={() => requireLogin("단지 인증은 로그인한 뒤에 할 수 있어요.")}>로그인</button>
        : <Link className="cm-btn" href="/community/verify">인증 상태 보기</Link>}
    </div> : <>
      {tab === "ALL" ? <div className="cm-chips" role="group" aria-label="말머리">
        <button type="button" aria-pressed={!category} onClick={() => setCategory(undefined)}>전체</button>
        {CATEGORIES.map((c) => <button key={c} type="button" aria-pressed={category === c} onClick={() => setCategory(c)}>{c}</button>)}
      </div> : null}
      {page ? <PinnedPosts pins={page.pins} /> : null}
      {error ? <p className="cm-error" role="alert">{error}</p> : null}
      {page && posts.length === 0 ? <div className="cm-empty">아직 글이 없어요. 첫 이야기를 남겨 보세요.</div> : null}
      {posts.length ? <ul className="cm-list">{posts.map((p) => <li key={p.id}>
        <Link className="cm-row" href={`/community/${p.id}`}>
          <strong><span className="cm-cat">{p.category}</span>{p.hidden ? <span className="cm-hidden">(숨겨진 내 글) </span> : null}{p.title}</strong>
          <small>{p.authorNickname}{p.badge ? <span className="cm-badge">{p.badge.buildingName ?? "단지"} 거주</span> : null} · {relativeDate(p.createdAt)} · 공감 {p.likeCount} · 댓글 {p.commentCount}</small>
        </Link>
      </li>)}</ul> : null}
      {page?.hasMore ? <button type="button" className="cm-more" disabled={loadingMore} onClick={async () => { setLoadingMore(true); await load(page.nextOffset); setLoadingMore(false); }}>
        {loadingMore ? "불러오는 중…" : "더보기"}</button> : null}
    </>}

    <button type="button" className="cm-fab" onClick={() => requireLogin("글을 쓰려면 로그인해 주세요.", () => router.push(`/community/write${tab === "COMPLEX" ? "?board=complex" : ""}`))}>
      <PenLine size={18} aria-hidden="true" /> 글쓰기
    </button>
    <LoginSheet />
  </main>;
}
