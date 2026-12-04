"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { ArrowLeft } from "lucide-react";
import LoginSheet from "@/components/account/login-sheet";
import { useAccount } from "@/components/account/use-account";
import { getVerification, requestVerification, type VerificationState } from "@/lib/community";

const STATUS: Record<string, string> = { PENDING: "확인을 기다리고 있어요", APPROVED: "인증됐어요", REJECTED: "인증되지 않았어요. 다시 올려 주세요" };

/** 단지 상세의 "내 단지 인증하기"에서 ?building=<id>&name=<단지명> 으로 들어온다. */
export default function VerifyView() {
  const params = useSearchParams();
  const buildingId = params.get("building") ?? "";
  const name = params.get("name") ?? "이 단지";
  const { me, loading, requireLogin } = useAccount();
  const [state, setState] = useState<VerificationState | null>(null);
  const [file, setFile] = useState<File | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (loading) return;
    if (!me?.loggedIn) { requireLogin("단지 인증은 로그인한 뒤에 할 수 있어요."); return; }
    getVerification().then(setState).catch(() => setState({ status: "NONE" }));
  }, [loading, me?.loggedIn, requireLogin]);

  return <main className="cm-page">
    <Link href="/community" className="cm-back"><ArrowLeft size={18} aria-hidden="true" /> 커뮤니티</Link>
    <h1 style={{ fontFamily: "var(--font-serif)", fontSize: 23 }}>내 단지 인증</h1>
    {state && state.status !== "NONE" ? <p className="cm-card" role="status"><strong>{state.buildingName}</strong> · {STATUS[state.status]}</p> : null}
    <div className="cm-card">
      <p>인증은 계정당 한 단지예요. 이사하면 다시 인증해 주세요.</p>
      <ul>
        <li>관리비 고지서 사진 한 장을 올려 주세요. 단지 이름만 확인해요.</li>
        <li>동·호수와 이름은 가리고 찍어도 돼요. 저장하지 않아요.</li>
        <li>운영자가 확인하는 즉시 사진을 지워요. 남는 건 &quot;어느 단지·인증일&quot;뿐이에요.</li>
      </ul>
    </div>
    {buildingId ? <form className="cm-form" style={{ marginTop: 12 }} onSubmit={async (e) => {
      e.preventDefault();
      if (!file) return;
      setBusy(true); setMessage(null);
      try {
        await requestVerification(buildingId, file);
        setMessage("올렸어요. 확인되면 우리 단지 게시판이 열려요.");
        setState(await getVerification());
      } catch (err) {
        setMessage(err instanceof Error ? err.message : "올리지 못했어요.");
      } finally {
        setBusy(false);
      }
    }}>
      <label>{name} 관리비 고지서 사진 (JPG·PNG·WEBP·HEIC, 5MB까지)
        <input type="file" accept="image/jpeg,image/png,image/webp,image/heic" onChange={(e) => setFile(e.target.files?.[0] ?? null)} required />
      </label>
      {message ? <p className="cm-rule" role="status">{message}</p> : null}
      <button type="submit" className="cm-submit" disabled={!file || busy || !me?.loggedIn || state?.status === "PENDING"}>{busy ? "올리는 중…" : "인증 요청"}</button>
    </form> : <p className="cm-pin-meta" style={{ marginTop: 12 }}>단지 상세 화면의 &quot;내 단지 인증하기&quot;에서 시작해 주세요.</p>}
    <LoginSheet />
  </main>;
}
