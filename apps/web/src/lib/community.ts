import { api, API_BASE, HttpError } from "@/lib/account";

export const CATEGORIES = ["이사", "학교", "육아", "대출", "자유"] as const;
export const REPORT_REASONS = ["담합", "비방", "개인정보", "홍보", "기타"] as const;
export const AD_CATEGORIES = ["이사", "입주청소", "인테리어", "가전가구렌탈", "생활서비스"] as const;

export type Badge = { buildingId: string; buildingName: string | null };
export type PostSummary = { id: string; board: "ALL" | "COMPLEX"; category: string; title: string; authorNickname: string; badge: Badge | null; likeCount: number; commentCount: number; hidden: boolean; createdAt: string };
export type Pin = { id: string; kind: "AD" | "NOTICE"; title: string; body: string; linkUrl: string | null; advertiser: string | null; adCategory: string | null };
export type BoardPage = { pins: Pin[]; posts: PostSummary[]; hasMore: boolean; nextOffset: number; rule: string };
export type Comment = { id: string; parentId: string | null; authorNickname: string; body: string; hidden: boolean; mine: boolean; createdAt: string };
export type PostDetail = { id: string; board: "ALL" | "COMPLEX"; buildingId: string | null; category: string; title: string; body: string; authorNickname: string; badge: Badge | null; likeCount: number; liked: boolean; mine: boolean; hidden: boolean; hiddenMessage: string | null; createdAt: string; comments: Comment[] };
export type WriteResult = { id: string; hidden: boolean; message: string | null };
export type VerificationState = { status: "NONE" | "PENDING" | "APPROVED" | "REJECTED"; buildingId?: string; buildingName?: string };

export function getBoard(params: { board: "ALL" | "COMPLEX"; buildingId?: string; category?: string; complex?: string; offset?: number }) {
  const q = new URLSearchParams({ board: params.board, offset: String(params.offset ?? 0) });
  if (params.buildingId) q.set("buildingId", params.buildingId);
  if (params.category) q.set("category", params.category);
  if (params.complex) q.set("complex", params.complex);
  return api<BoardPage>(`/api/v1/community/posts?${q}`);
}
export const getPost = (id: string) => api<PostDetail>(`/api/v1/community/posts/${id}`);
export const writePost = (body: { board: "ALL" | "COMPLEX"; buildingId?: string; category: string; title: string; body: string }) =>
  api<WriteResult>("/api/v1/community/posts", { method: "POST", json: body });
export const deletePost = (id: string) => api(`/api/v1/community/posts/${id}`, { method: "DELETE" });
export const writeComment = (postId: string, body: string, parentId?: string) =>
  api<WriteResult>(`/api/v1/community/posts/${postId}/comments`, { method: "POST", json: { body, parentId } });
export const toggleLike = (postId: string) => api<{ likeCount: number }>(`/api/v1/community/posts/${postId}/like`, { method: "POST" });
export const report = (type: "posts" | "comments", id: string, reason: string) =>
  api<{ ok: boolean; alreadyReported: boolean }>(`/api/v1/community/${type}/${id}/report`, { method: "POST", json: { reason } });
export const getVerification = () => api<VerificationState>("/api/v1/community/verification");
export async function requestVerification(buildingId: string, file: File) {
  const form = new FormData();
  form.set("buildingId", buildingId);
  form.set("file", file);
  const response = await fetch(`${API_BASE}/api/v1/community/verification`, { method: "POST", body: form, credentials: "include" });
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new HttpError(response.status, data?.message ?? "올리지 못했어요.");
  return data as { id: string };
}

// 광고 숨기기(이 기기만)
export const HIDDEN_ADS = "mp-hidden-ads";
export function hiddenAds(): string[] {
  try { return JSON.parse(localStorage.getItem(HIDDEN_ADS) ?? "[]"); } catch { return []; }
}
export function hideAd(id: string) {
  try { localStorage.setItem(HIDDEN_ADS, JSON.stringify([...new Set([...hiddenAds(), id])])); } catch { /* 무시 */ }
  window.dispatchEvent(new Event("mp-local"));
}

export function relativeDate(iso: string) {
  const d = new Date(iso);
  const diff = (Date.now() - d.getTime()) / 1000;
  if (diff < 60) return "방금";
  if (diff < 3600) return `${Math.floor(diff / 60)}분 전`;
  if (diff < 86400) return `${Math.floor(diff / 3600)}시간 전`;
  return d.toLocaleDateString("ko-KR", { timeZone: "Asia/Seoul", month: "numeric", day: "numeric" });
}

// 운영자
async function adminApi<T>(path: string, token: string, init: RequestInit & { json?: unknown } = {}) {
  return api<T>(path, { ...init, headers: { "X-Admin-Token": token } });
}
export type Verification = { id: string; userId: string; nickname: string | null; buildingId: string; buildingName: string | null; status: string; hasFile: boolean; createdAt: string };
export type ReportedItem = { targetType: "POST" | "COMMENT"; targetId: string; title: string | null; body: string; status: string; hiddenReason: string | null; reportCount: number; reasons: string[]; authorId: string | null; authorNickname: string };
export const admin = {
  verifications: (t: string) => adminApi<Verification[]>("/api/admin/community/verifications", t),
  fileUrl: (id: string) => `${API_BASE}/api/admin/community/verifications/${id}/file`,
  review: (t: string, id: string, approve: boolean, reason?: string) => adminApi(`/api/admin/community/verifications/${id}/review`, t, { method: "POST", json: { approve, reason } }),
  reports: (t: string) => adminApi<ReportedItem[]>("/api/admin/community/reports", t),
  moderate: (t: string, targetType: string, targetId: string, decision: "KEEP" | "HIDE" | "DELETE") => adminApi("/api/admin/community/moderate", t, { method: "POST", json: { targetType, targetId, decision } }),
  sanction: (t: string, userId: string, action: "WARN" | "RESTRICT" | "BAN", reason: string) => adminApi("/api/admin/community/sanctions", t, { method: "POST", json: { userId, action, reason } }),
  sanctions: (t: string) => adminApi<Array<Record<string, string>>>("/api/admin/community/sanctions", t),
  pins: (t: string) => adminApi<Array<Record<string, string | boolean | null>>>("/api/admin/community/pins", t),
  createPin: (t: string, body: Record<string, unknown>) => adminApi<{ id: string }>("/api/admin/community/pins", t, { method: "POST", json: body }),
  setPinActive: (t: string, id: string, active: boolean) => adminApi(`/api/admin/community/pins/${id}/active?active=${active}`, t, { method: "POST" }),
};
