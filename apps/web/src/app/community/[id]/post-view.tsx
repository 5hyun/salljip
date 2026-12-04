"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { ArrowLeft, Flag, Heart } from "lucide-react";
import LoginSheet from "@/components/account/login-sheet";
import { useAccount } from "@/components/account/use-account";
import { type Comment, deletePost, getPost, type PostDetail, relativeDate, report, REPORT_REASONS, toggleLike, writeComment } from "@/lib/community";

function ReportButton({ onReport }: { onReport: (reason: string) => Promise<string> }) {
  const [open, setOpen] = useState(false);
  const [done, setDone] = useState<string | null>(null);
  if (done) return <span className="cm-pin-meta" role="status">{done}</span>;
  return <>
    <button type="button" className="cm-btn" aria-expanded={open} onClick={() => setOpen((v) => !v)}><Flag size={16} aria-hidden="true" /> 신고</button>
    {open ? <div className="cm-actions" role="group" aria-label="신고 사유">{REPORT_REASONS.map((r) => <button key={r} type="button" className="cm-btn"
      onClick={async () => setDone(await onReport(r))}>{r}</button>)}</div> : null}
  </>;
}

export default function PostView() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const { user, requireLogin } = useAccount();
  const [post, setPost] = useState<PostDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [text, setText] = useState("");
  const [replyTo, setReplyTo] = useState<Comment | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const load = useCallback(() => getPost(id).then(setPost).catch((e) => setError(e instanceof Error ? e.message : "글을 불러오지 못했어요.")), [id]);
  useEffect(() => { void load(); }, [load, user?.id]);

  const doReport = (type: "posts" | "comments", targetId: string) => async (reason: string) => {
    let message = "";
    await new Promise<void>((resolve) => {
      requireLogin("신고하려면 로그인해 주세요.", async () => {
        const r = await report(type, targetId, reason);
        message = r.alreadyReported ? "이미 신고했어요." : "신고했어요. 운영자가 확인할게요.";
        resolve();
      });
      resolve();
    });
    return message || "로그인 후 다시 눌러 주세요.";
  };

  if (error) return <main className="cm-page"><Link href="/community" className="cm-back"><ArrowLeft size={18} aria-hidden="true" /> 목록</Link><p className="cm-error" role="alert">{error}</p><LoginSheet /></main>;
  if (!post) return <main className="cm-page"><p className="cm-empty">불러오는 중…</p></main>;
  const top = post.comments.filter((c) => !c.parentId);
  const replies = (pid: string) => post.comments.filter((c) => c.parentId === pid);

  return <main className="cm-page">
    <Link href={post.board === "COMPLEX" ? "/community?tab=complex" : "/community"} className="cm-back"><ArrowLeft size={18} aria-hidden="true" /> 목록</Link>
    <article className="cm-card cm-post">
      <span className="cm-cat">{post.category}</span>
      <h2>{post.title}</h2>
      <p className="cm-pin-meta">{post.authorNickname}{post.badge ? <span className="cm-badge">{post.badge.buildingName ?? "단지"} 거주</span> : null} · {relativeDate(post.createdAt)}</p>
      {post.hidden ? <p className="cm-rule">{post.hiddenMessage} 다른 사람에게는 보이지 않아요.</p> : null}
      <div className="cm-body">{post.body}</div>
      <div className="cm-actions">
        <button type="button" className="cm-btn" aria-pressed={post.liked} onClick={() => requireLogin("공감하려면 로그인해 주세요.", async () => {
          const r = await toggleLike(post.id);
          setPost({ ...post, liked: !post.liked, likeCount: r.likeCount });
        })}><Heart size={16} aria-hidden="true" fill={post.liked ? "currentColor" : "none"} /> 공감 {post.likeCount}</button>
        {!post.mine ? <ReportButton onReport={doReport("posts", post.id)} /> : <button type="button" className="cm-btn" onClick={async () => {
          if (!window.confirm("이 글을 지울까요?")) return;
          await deletePost(post.id);
          router.push("/community");
        }}>지우기</button>}
      </div>
    </article>

    <section aria-label="댓글">
      <ul className="cm-comments">{top.map((c) => <li key={c.id}>
        <CommentItem comment={c} onReply={() => setReplyTo(c)} onReport={doReport("comments", c.id)} />
        {replies(c.id).map((r) => <CommentItem key={r.id} comment={r} reply onReport={doReport("comments", r.id)} />)}
      </li>)}</ul>
      {!post.hidden ? <form className="cm-form" style={{ marginTop: 12 }} onSubmit={(e) => {
        e.preventDefault();
        requireLogin("댓글을 쓰려면 로그인해 주세요.", async () => {
          try {
            const r = await writeComment(post.id, text, replyTo?.id);
            setText(""); setReplyTo(null);
            setNotice(r.hidden ? r.message : null);
            void load();
          } catch (err) {
            setNotice(err instanceof Error ? err.message : "댓글을 남기지 못했어요.");
          }
        });
      }}>
        <label>{replyTo ? <>{replyTo.authorNickname}님께 답글 <button type="button" className="cm-hide-ad" onClick={() => setReplyTo(null)}>취소</button></> : "댓글"}
          <textarea value={text} onChange={(e) => setText(e.target.value)} maxLength={1000} required style={{ minHeight: 88 }} />
        </label>
        <p className="cm-pin-meta">가격 담합·비방 글은 삭제돼요. 동·호수와 연락처는 자동으로 가려져요.</p>
        {notice ? <p className="cm-rule" role="status">{notice}</p> : null}
        <button type="submit" className="cm-submit" disabled={!text.trim()}>남기기</button>
      </form> : null}
    </section>
    <LoginSheet />
  </main>;
}

function CommentItem({ comment, reply, onReply, onReport }: { comment: Comment; reply?: boolean; onReply?: () => void; onReport: (r: string) => Promise<string> }) {
  return <div className={`cm-comment ${reply ? "reply" : ""}`}>
    <small className="cm-pin-meta">{comment.authorNickname} · {relativeDate(comment.createdAt)}</small>
    <p className={comment.hidden ? "cm-hidden" : ""}>{comment.body}</p>
    <div className="cm-actions">
      {onReply ? <button type="button" className="cm-hide-ad" onClick={onReply}>답글</button> : null}
      {!comment.mine ? <ReportButton onReport={onReport} /> : null}
    </div>
  </div>;
}
