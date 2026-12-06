"use client";

import { getIdentityConfig, startIdentity } from "@/lib/account";

/**
 * 포트원 본인인증창(PASS·통신사 인증)을 연다.
 * - PC: 창(팝업)에서 끝나고 결과를 바로 돌려준다 → { id }.
 * - 휴대폰: 인증 페이지로 넘어갔다가 redirectPath 로 돌아온다(주소에 identityVerificationId) → 여기서는 null.
 * 성공 여부는 브라우저 응답이 아니라 서버가 포트원에 직접 확인한다.
 */
export async function openIdentityVerification(purpose: "signup" | "reset", redirectPath: string): Promise<{ id: string } | null> {
  const config = await getIdentityConfig();
  if (!config.enabled) throw new Error("본인인증은 아직 준비 중이에요.");
  const { identityVerificationId } = await startIdentity(purpose);
  const PortOne = await import("@portone/browser-sdk/v2");
  const redirectUrl = new URL(redirectPath, window.location.origin).toString();
  const response = await PortOne.requestIdentityVerification({
    storeId: config.storeId,
    channelKey: config.channelKey,
    identityVerificationId,
    redirectUrl,
  });
  if (!response) return null; // 휴대폰: 페이지가 넘어감
  if (response.code !== undefined) throw new Error(response.message ?? "본인인증을 마치지 못했어요.");
  return { id: response.identityVerificationId };
}

/** 휴대폰 방식으로 돌아왔을 때 주소에서 결과 읽기. 실패면 message, 성공이면 id. */
export function identityResultFromUrl(params: URLSearchParams): { id: string } | { error: string } | null {
  const id = params.get("identityVerificationId");
  if (!id) return null;
  if (params.get("code")) return { error: params.get("message") || "본인인증을 마치지 못했어요." };
  return { id };
}
