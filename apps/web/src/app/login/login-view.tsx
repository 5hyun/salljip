"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { ArrowLeft } from "lucide-react";
import { LoginButtons } from "@/components/account/login-sheet";
import { afterLogin } from "@/components/account/use-account";
import "@/components/account/account.css";

const ERRORS: Record<string, string> = {
  cancelled: "로그인을 취소했어요.",
  state: "로그인 요청이 오래돼서 다시 시작해야 해요.",
  kakao: "카카오 로그인 중 문제가 생겼어요. 잠시 뒤 다시 해 주세요.",
  naver: "네이버 로그인 중 문제가 생겼어요. 잠시 뒤 다시 해 주세요.",
  apple: "Apple 로그인 중 문제가 생겼어요. 잠시 뒤 다시 해 주세요.",
};

export default function LoginView() {
  const params = useSearchParams();
  const router = useRouter();
  const next = params.get("next") ?? "/my";
  const error = params.get("error");
  return <main className="acc-page">
    <Link href="/" className="acc-back"><ArrowLeft size={18} aria-hidden="true" /> 처음으로</Link>
    <h1>로그인</h1>
    <p className="acc-muted">보는 건 로그인 없이 다 쓸 수 있어요. 관심 단지·비교 목록·결과를 저장할 때만 필요해요.</p>
    {error ? <p className="acc-error" role="alert">{ERRORS[error] ?? "로그인하지 못했어요."}</p> : null}
    <div className="acc-card">
      <LoginButtons returnTo={next} onDevLogin={async () => {
        await afterLogin();
        const me = await import("@/lib/account").then((m) => m.getMe());
        router.push(me.loggedIn && !me.user.agreed ? `/login/welcome?next=${encodeURIComponent(next)}` : next);
      }} />
    </div>
    <p className="acc-fine">이메일·전화번호·생년월일은 저장하지 않아요. 자세한 내용은 <Link href="/privacy">개인정보 처리방침</Link>에 있어요.</p>
  </main>;
}
