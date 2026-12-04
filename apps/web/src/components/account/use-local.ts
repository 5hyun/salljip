"use client";

import { useMemo, useSyncExternalStore } from "react";

/** localStorage 값을 렌더에서 안전하게 읽는다(서버 렌더 때는 기본값, 바뀌면 다시 그림). */
const listeners = new Set<() => void>();
export function notifyLocalChange() { listeners.forEach((l) => l()); }
function subscribe(l: () => void) {
  listeners.add(l);
  window.addEventListener("storage", l);
  window.addEventListener("mp-local", l);
  return () => { listeners.delete(l); window.removeEventListener("storage", l); window.removeEventListener("mp-local", l); };
}

export function useLocalRaw(key: string): string | null {
  return useSyncExternalStore(subscribe, () => { try { return localStorage.getItem(key); } catch { return null; } }, () => null);
}

export function useLocalJson<T>(key: string, fallback: T): T {
  const raw = useLocalRaw(key);
  return useMemo(() => {
    if (!raw) return fallback;
    try { return JSON.parse(raw) as T; } catch { return fallback; }
    // fallback 은 고정값으로 넘긴다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [raw]);
}
