/**
 * 서버(페이지·OG 이미지)에서 API 를 부를 때. 배포에서는 클러스터 안 api 서비스(API_INTERNAL_URL)로 바로 간다.
 * 실패하면 null(4초 시간 초과).
 */
export async function serverGet<T>(path: string): Promise<T | null> {
  const base = process.env.API_INTERNAL_URL ?? "http://localhost:18080";
  try {
    const response = await fetch(`${base}${path}`, { signal: AbortSignal.timeout(4000) });
    if (!response.ok) return null;
    return (await response.json()) as T;
  } catch {
    return null;
  }
}
