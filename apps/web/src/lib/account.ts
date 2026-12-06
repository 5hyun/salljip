// 로그인·내 정보. 세션은 httpOnly 쿠키(mp_session)라 모든 요청에 credentials: "include".
// 로그인 전 관심 단지·비교 목록은 이 기기(localStorage)에만 두고, 로그인하면 계정으로 합친다.

export const API_BASE = process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:18080";

export type Account = {
  id: string; provider: string; nickname: string; agreed: boolean; marketingOptIn: boolean;
  easyLanguage: boolean; largeText: boolean; alertsEnabled: boolean; showComplexBadge: boolean; communityStatus: string; createdAt: string;
};
export type MeState = { loggedIn: false } | { loggedIn: true; user: Account; verifiedBuildingId: string; identityVerified?: boolean };
export type ProviderInfo = { id: "kakao" | "naver" | "apple" | "dev" | "local"; label: string; available: boolean };
export type CompareList = { id: string; buildingIds: string[]; createdAt: string };
export type SavedResult = { id: string; kind: "THEN" | "COMPARE"; title: string; params: Record<string, unknown>; createdAt: string };
export type DeletionPreview = { favorites: number; compareLists: number; savedResults: number; notifications: number; posts: number; comments: number; verifiedComplex: boolean };
export type AlertSubscription = { id: string; regionCode: string; regionName: string | null; tradeType: "SALE" | "JEONSE"; areaMin: number | null; areaMax: number | null };
export type AppNotification = { id: string; title: string; link: string; tradeCount: number; read: boolean; createdAt: string };

export class HttpError extends Error {
  constructor(public status: number, message: string) { super(message); }
}

export async function api<T>(path: string, init: RequestInit & { json?: unknown } = {}): Promise<T> {
  const { json, headers, ...rest } = init;
  const response = await fetch(`${API_BASE}${path}`, {
    ...rest,
    credentials: "include",
    headers: { ...(json === undefined ? {} : { "Content-Type": "application/json" }), ...headers },
    body: json === undefined ? rest.body : JSON.stringify(json),
  });
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new HttpError(response.status, data?.message ?? `요청이 실패했어요 (${response.status})`);
  return data as T;
}

export const getMe = () => api<MeState>("/api/v1/auth/me");
export const getProviders = () => api<ProviderInfo[]>("/api/v1/auth/providers");
export const devLogin = (nickname: string) => api<{ user: Account }>("/api/v1/auth/dev-login", { method: "POST", json: { nickname } });
// 아이디·비밀번호. 비밀번호는 이 요청 본문으로만 오가고(HTTPS 필요) 브라우저에 저장하지 않는다.
export const localSignup = (username: string, password: string) =>
  api<{ user: Account }>("/api/v1/auth/local/signup", { method: "POST", json: { username, password }, cache: "no-store" });
export const localLogin = (username: string, password: string) =>
  api<{ user: Account }>("/api/v1/auth/local/login", { method: "POST", json: { username, password }, cache: "no-store" });
// 휴대폰 본인인증(PASS 등, 포트원). storeId·channelKey는 공개값이고 비밀키는 서버에만 있다.
export type IdentityConfig = { enabled: false } | { enabled: true; storeId: string; channelKey: string };
export const getIdentityConfig = () => api<IdentityConfig>("/api/v1/auth/identity/config");
export const startIdentity = (purpose: "signup" | "reset") =>
  api<{ identityVerificationId: string }>("/api/v1/auth/identity/start", { method: "POST", json: { purpose }, cache: "no-store" });
export const completeIdentity = (identityVerificationId: string) =>
  api<{ verified: boolean }>("/api/v1/auth/identity/complete", { method: "POST", json: { identityVerificationId }, cache: "no-store" });
export const resetPassword = (identityVerificationId: string, username: string, password: string) =>
  api<{ ok: boolean }>("/api/v1/auth/local/reset", { method: "POST", json: { identityVerificationId, username, password }, cache: "no-store" });
export const logout = () => api<{ ok: boolean }>("/api/v1/auth/logout", { method: "POST" });
export const agree = (body: { terms: boolean; privacy: boolean; marketing: boolean; nickname: string }) =>
  api<{ ok: boolean }>("/api/v1/me/agreement", { method: "POST", json: body });
export const updateSettings = (body: Partial<Pick<Account, "easyLanguage" | "largeText" | "marketingOptIn" | "alertsEnabled" | "showComplexBadge" | "nickname">>) =>
  api<Account>("/api/v1/me/settings", { method: "PATCH", json: body });
export const getFavorites = () => api<string[]>("/api/v1/me/favorites");
export const addFavorite = (id: string) => api(`/api/v1/me/favorites/${id}`, { method: "PUT" });
export const removeFavorite = (id: string) => api(`/api/v1/me/favorites/${id}`, { method: "DELETE" });
export const getCompareLists = () => api<CompareList[]>("/api/v1/me/compare-lists");
export const addCompareList = (buildingIds: string[]) => api<{ id: string }>("/api/v1/me/compare-lists", { method: "POST", json: { buildingIds } });
export const removeCompareList = (id: string) => api(`/api/v1/me/compare-lists/${id}`, { method: "DELETE" });
export const getSavedResults = () => api<SavedResult[]>("/api/v1/me/saved-results");
export const saveResult = (kind: "then" | "compare", title: string, params: Record<string, unknown>) =>
  api<{ id: string }>("/api/v1/me/saved-results", { method: "POST", json: { kind, title, params } });
export const removeSavedResult = (id: string) => api(`/api/v1/me/saved-results/${id}`, { method: "DELETE" });
export const mergeLocal = (favorites: string[], compareLists: string[][]) =>
  api<{ favorites: number; compareLists: number }>("/api/v1/me/merge", { method: "POST", json: { favorites, compareLists } });
export const getDeletionPreview = () => api<DeletionPreview>("/api/v1/me/deletion-preview");
export const deleteAccount = () => api<{ ok: boolean }>("/api/v1/me", { method: "DELETE", json: { confirm: true } });
export const getAlerts = () => api<AlertSubscription[]>("/api/v1/me/alerts");
export const addAlert = (body: { regionCode: string; tradeType: "SALE" | "JEONSE"; areaMin?: number | null; areaMax?: number | null }) =>
  api<{ id: string }>("/api/v1/me/alerts", { method: "POST", json: body });
export const removeAlert = (id: string) => api(`/api/v1/me/alerts/${id}`, { method: "DELETE" });
export const getNotifications = () => api<AppNotification[]>("/api/v1/me/notifications");
export const markNotificationsRead = () => api("/api/v1/me/notifications/read", { method: "POST" });

/** 소셜 로그인 시작 주소. 로그인 뒤 returnTo 로 돌아온다. */
export function loginUrl(provider: string, returnTo: string) {
  return `${API_BASE}/api/v1/auth/${provider}/start?returnTo=${encodeURIComponent(returnTo)}`;
}

// ---------------------------------------------------------------- 이 기기 임시 보관

export const FAV_KEY = "mp-local-favorites";
export const CMP_KEY = "mp-local-compare";
const PENDING_KEY = "mp-pending-action";

function readJson<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}
function writeJson(key: string, value: unknown) {
  try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* 저장이 막혀 있으면 넘어간다 */ }
  if (typeof window !== "undefined") window.dispatchEvent(new Event("mp-local"));
}

export const localFavorites = () => readJson<string[]>(FAV_KEY, []);
export function toggleLocalFavorite(id: string) {
  const now = localFavorites();
  const next = now.includes(id) ? now.filter((x) => x !== id) : [id, ...now].slice(0, 200);
  writeJson(FAV_KEY, next);
  return next.includes(id);
}
/** 비교 바구니(이 기기). 최대 3곳. */
export const localCompare = () => readJson<string[]>(CMP_KEY, []);
export function toggleLocalCompare(id: string) {
  const now = localCompare();
  const next = now.includes(id) ? now.filter((x) => x !== id) : [...now, id].slice(-3);
  writeJson(CMP_KEY, next);
  return next;
}
export function clearLocal() {
  try { localStorage.removeItem(FAV_KEY); localStorage.removeItem(CMP_KEY); } catch { /* 무시 */ }
}

/** 로그인하러 다른 사이트에 다녀오는 동안 하려던 일을 기억한다(이 탭에만). */
export type PendingAction =
  | { type: "favorite"; buildingId: string }
  | { type: "compare"; buildingIds: string[] }
  | { type: "result"; kind: "then" | "compare"; title: string; params: Record<string, unknown> };
export function setPendingAction(action: PendingAction | null) {
  try {
    if (action) sessionStorage.setItem(PENDING_KEY, JSON.stringify(action));
    else sessionStorage.removeItem(PENDING_KEY);
  } catch { /* 무시 */ }
}
export function takePendingAction(): PendingAction | null {
  try {
    const raw = sessionStorage.getItem(PENDING_KEY);
    sessionStorage.removeItem(PENDING_KEY);
    return raw ? (JSON.parse(raw) as PendingAction) : null;
  } catch {
    return null;
  }
}

/** 대출 계산기 입력(소득·자산)은 어떤 경우에도 저장 요청에 넣지 않는다. */
const FORBIDDEN = ["income", "incomekrw", "applicantkrw", "spousekrw", "netassets", "netassetskrw", "assets", "salary", "annualincome", "existingloans", "monthlypaymentkrw"];
export function stripPersonalFinance(params: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(params)) {
    if (FORBIDDEN.includes(k.toLowerCase().replace(/_/g, ""))) continue;
    out[k] = v && typeof v === "object" && !Array.isArray(v) ? stripPersonalFinance(v as Record<string, unknown>) : v;
  }
  return out;
}
export type BuildingName = { id: string; name: string; regionCode: string };
export const getBuildingNames = (ids: string[]) =>
  ids.length ? api<BuildingName[]>(`/api/v1/me/building-names?ids=${ids.map(encodeURIComponent).join(",")}`) : Promise.resolve([] as BuildingName[]);
/** 단지 상세로 가는 주소. 단지 상세 경로가 바뀌면 여기만 고친다. */
export const buildingHref = (id: string) => `/complex/${encodeURIComponent(id)}`;
