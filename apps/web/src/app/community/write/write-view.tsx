"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { ArrowLeft } from "lucide-react";
import LoginSheet from "@/components/account/login-sheet";
import { useAccount } from "@/components/account/use-account";
import { CATEGORIES, writePost } from "@/lib/community";

export default function WriteView() {
  const params = useSearchParams();
  const router = useRouter();
  const { me, loading, requireLogin } = useAccount();
  const verified = me?.loggedIn ? me.verifiedBuildingId : "";
  const [board, setBoard] = useState<"ALL" | "COMPLEX">(params.get("board") === "complex" ? "COMPLEX" : "ALL");
  const [category, setCategory] = useState<string>("자유");
  const [title, setTitle] = useState("");
  const [body, setBody] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => { if (!loading && !me?.loggedIn) requireLogin("글을 쓰려면 로그인해 주세요."); }, [loading, me?.loggedIn, requireLogin]);

  return <main className="cm-page">
    <Link href="/community" className="cm-back"><ArrowLeft size={18} aria-hidden="true" /> 목록</Link>
    <h1 style={{ fontFamily: "var(--font-serif)", fontSize: 23 }}>글쓰기</h1>
    <p className="cm-rule">가격 담합·비방 글은 삭제돼요. 동·호수와 연락처는 자동으로 가려져요.</p>
    <form className="cm-form" onSubmit={async (e) => {
      e.preventDefault();
      setBusy(true); setError(null);
      try {
        const r = await writePost({ board, buildingId: board === "COMPLEX" ? verified : undefined, category, title, body });
        if (r.hidden) setError(r.message);
        else router.push(`/community/${r.id}`);
      } catch (err) {
        setError(err instanceof Error ? err.message : "올리지 못했어요.");
      } finally {
        setBusy(false);
      }
    }}>
      <label>게시판
        <select value={board} onChange={(e) => setBoard(e.target.value as "ALL" | "COMPLEX")}>
          <option value="ALL">전체</option>
          <option value="COMPLEX" disabled={!verified}>우리 단지{verified ? "" : " (단지 인증 후)"}</option>
        </select>
      </label>
      <label>말머리
        <select value={category} onChange={(e) => setCategory(e.target.value)}>{CATEGORIES.map((c) => <option key={c} value={c}>{c}</option>)}</select>
      </label>
      <label>제목<input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={80} required /></label>
      <label>본문<textarea value={body} onChange={(e) => setBody(e.target.value)} maxLength={5000} required /></label>
      {error ? <p className="cm-error" role="alert">{error}</p> : null}
      <button type="submit" className="cm-submit" disabled={busy || !me?.loggedIn || !title.trim() || !body.trim()}>{busy ? "올리는 중…" : "올리기"}</button>
    </form>
    <LoginSheet />
  </main>;
}
