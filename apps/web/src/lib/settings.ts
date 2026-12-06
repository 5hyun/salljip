"use client";

import { useSyncExternalStore } from "react";

/**
 * 이 기기에만 저장하는 화면 설정. 서버로 보내지 않는다.
 * unit: 면적 단위(㎡·평) / introSeen: 첫 방문 소개 한 줄을 봤는지
 * areaChip: 단지 상세 평수 필터를 ㎡로 볼지, 흔히 말하는 평형으로 볼지
 */
export type Settings = { unit: "m2" | "py"; introSeen: boolean; areaChip: "m2" | "type" };
const KEY = "mompyeon-settings-v1";
const DEFAULTS: Settings = { unit: "m2", introSeen: false, areaChip: "type" };
let cache: Settings | null = null;
const listeners = new Set<() => void>();

function read(): Settings {
  if (cache) return cache;
  try {
    cache = { ...DEFAULTS, ...JSON.parse(localStorage.getItem(KEY) ?? "{}") };
  } catch {
    cache = { ...DEFAULTS };
  }
  return cache!;
}


export function updateSettings(patch: Partial<Settings>) {
  const next = { ...read(), ...patch };
  cache = next;
  try { localStorage.setItem(KEY, JSON.stringify(next)); } catch { /* 저장이 막혀도 이번 화면에서는 쓴다 */ }
  listeners.forEach((l) => l());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => { listeners.delete(listener); };
}

export function useSettings(): Settings {
  return useSyncExternalStore(subscribe, read, () => DEFAULTS);
}

