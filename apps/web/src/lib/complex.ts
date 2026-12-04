// 단지 상세·검색·공유·비교·학교 상세 API 타입과 호출(서버: complex/share/compare/school 패키지)
const API_BASE = process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:18080";

async function call<T>(path: string, init?: RequestInit & { signal?: AbortSignal }): Promise<T> {
  const response = await fetch(`${API_BASE}${path}`, { ...init, headers: { ...(init?.body ? { "Content-Type": "application/json" } : {}), ...(init?.headers ?? {}) } });
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new Error(data?.message ?? `잠시 문제가 생겼어요 (${response.status})`);
  return data as T;
}

export type TradeType = "SALE" | "JEONSE" | "MONTHLY";
export type ComplexInfo = { id: string; regionCode: string; regionName: string; name: string; address: string; umdName: string | null; longitude: number | null; latitude: number | null; builtYear: number | null; propertyType: string };
export type AreaType = { areaM2: number; pyeong: number; saleCount: number; jeonseCount: number; monthlyCount: number; lastTradeDate: string | null };
export type TradeRow = { id: string; contractDate: string; areaM2: number; pyeong: number; floor: number | null; priceKrw: number; monthlyRentKrw: number; tradeType: TradeType; canceled: boolean; canceledOn: string | null; dealKind: string | null; registeredOn: string | null; contractKind: string | null };
export type PriceCard = { tradeType: TradeType; latest: TradeRow; median3mKrw: number | null; median3mCount: number; median3mFrom: string; maxPriceKrw: number | null; maxPriceDate: string | null; diffFromMaxKrw: number | null };
export type ComplexDetail = { info: ComplexInfo; areas: AreaType[]; sale: PriceCard | null; jeonse: PriceCard | null; saleCount: number; jeonseCount: number; monthlyCount: number; dataAsOf: string | null; source: string; sourceUrl: string };
export type TradePage = { items: TradeRow[]; total: number; page: number; size: number; dataAsOf: string | null; source: string };
export type SeriesPoint = { date: string; priceKrw: number; areaM2: number; floor: number | null };
export type Series = { tradeType: TradeType; points: SeriesPoint[]; dataAsOf: string | null; source: string };
export type SearchResult = {
  complexes: Array<{ id: string; name: string; umdName: string | null; regionName: string; builtYear: number | null; latestSaleKrw: number | null; latestSaleDate: string | null }>;
  places: Array<{ umdName: string; regionCode: string; regionName: string; longitude: number; latitude: number; complexCount: number }>;
  schools: Array<{ id: string; name: string; level: string; address: string | null }>;
};
export type CompareRow = { key: string; label: string; available: boolean; missingReason: string | null; finalNetWorthKrw: number; gainKrw: number; gainPercent: number; yearlyNetWorthKrw: number[]; basis: string };
export type Assumption = { key: string; label: string; value: number | string; kind: "OBSERVED" | "ESTIMATED" | "ASSUMED" | "USER"; note: string | null };
export type CompareResponse = { startMonth: string; endMonth: string; months: number; rows: CompareRow[]; assumptions: Assumption[]; monthlyOutlayBuyKrw: number; monthlyOutlayJeonseKrw: number; jeonseLoanKrw: number; buyerCashLeftKrw: number; sources: string[]; notices: string[]; version: string };
export type CompareRequest = { complexId?: string | null; areaM2?: number | null; startMonth: string; purchasePriceKrw?: number | null; currentValueKrw?: number | null; equityKrw: number; loanKrw?: number | null; loanRatePercent?: number | null; jeonseDepositKrw?: number | null; acquisitionCostKrw?: number | null; holdingCostMonthlyKrw?: number | null };
export type SchoolDetail = { id: string; name: string; level: string; foundingType: string | null; address: string | null; longitude: number; latitude: number; programs: Array<{ type: string; label: string; designationYear: number; sourceUrl: string }>; programsNote: string; stats: { students: number | null; classes: number | null; studentsPerClass: number | null; districtAvgStudentsPerClass: number | null; year: number | null } | null; statsNote: string; source: string; dataAsOf: string | null; schoolInfoUrl: string; notices: string[] };
export type RateSuggestion = { ratePercent: number | null; kind: "APPROVED_RULE" | "BANK_AVERAGE" | "NONE"; label: string | null; source: string | null; sourceUrl: string | null; disclosedOn: string | null; stale: boolean; message: string | null };
export type Share = { id: string; kind: "THEN" | "COMPARE" | "COMPLEX"; payload: Record<string, unknown>; createdAt: string };

export const getComplex = (id: string, signal?: AbortSignal) => call<ComplexDetail>(`/api/v1/complexes/${encodeURIComponent(id)}`, { signal });
export function getComplexTrades(id: string, q: { type: TradeType; areas: number[]; period: string; sort: "recent" | "price"; page: number; size: number }, signal?: AbortSignal) {
  const p = new URLSearchParams({ type: q.type, period: q.period, sort: q.sort, page: String(q.page), size: String(q.size) });
  if (q.areas.length) p.set("areas", q.areas.join(","));
  return call<TradePage>(`/api/v1/complexes/${encodeURIComponent(id)}/trades?${p}`, { signal });
}
export function getComplexSeries(id: string, q: { type: TradeType; areas: number[]; period: string }, signal?: AbortSignal) {
  const p = new URLSearchParams({ type: q.type, period: q.period });
  if (q.areas.length) p.set("areas", q.areas.join(","));
  return call<Series>(`/api/v1/complexes/${encodeURIComponent(id)}/series?${p}`, { signal });
}
export const search = (q: string, signal?: AbortSignal) => call<SearchResult>(`/api/v1/search?${new URLSearchParams({ q })}`, { signal });
export const compare = (body: CompareRequest) => call<CompareResponse>("/api/v1/compare", { method: "POST", body: JSON.stringify(body) });
export const createShare = (kind: Share["kind"], payload: Record<string, unknown>) => call<{ id: string }>("/api/v1/shares", { method: "POST", body: JSON.stringify({ kind, payload }) });
export const getShare = (id: string) => call<Share>(`/api/v1/shares/${encodeURIComponent(id)}`);
export const getSchool = (id: string) => call<SchoolDetail>(`/api/v1/schools/${encodeURIComponent(id)}`);
export const suggestRate = (product: string, incomeKrw: number | null, maturity: number) =>
  call<RateSuggestion>("/api/v1/loans/rate-suggestion", { method: "POST", body: JSON.stringify({ product, incomeKrw, maturity }) });
export const getStatus = (signal?: AbortSignal) => call<{ dataAsOf?: string; source: string }>("/api/v1/status", { signal });
