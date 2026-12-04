"use client";

import { useSyncExternalStore } from "react";

/**
 * 이 기기에만 저장하는 화면 설정. 서버로 보내지 않는다.
 * easy: 쉬운 말 / large: 글자 크게 / unit: 면적 단위(㎡·평) / introSeen: 첫 방문 소개 한 줄을 봤는지
 */
export type Settings = { easy: boolean; large: boolean; unit: "m2" | "py"; introSeen: boolean };
const KEY = "mompyeon-settings-v1";
const DEFAULTS: Settings = { easy: false, large: false, unit: "m2", introSeen: false };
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

function apply(s: Settings) {
  const root = document.documentElement;
  root.dataset.largeText = s.large ? "true" : "false";
  root.dataset.easy = s.easy ? "true" : "false";
}

export function updateSettings(patch: Partial<Settings>) {
  const next = { ...read(), ...patch };
  cache = next;
  try { localStorage.setItem(KEY, JSON.stringify(next)); } catch { /* 저장이 막혀도 이번 화면에서는 쓴다 */ }
  apply(next);
  listeners.forEach((l) => l());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  apply(read());
  return () => { listeners.delete(listener); };
}

export function useSettings(): Settings {
  return useSyncExternalStore(subscribe, read, () => DEFAULTS);
}

/** 쉬운 말 토글: 켜져 있으면 easy 문구를 쓴다. */
export function useWords() {
  const { easy } = useSettings();
  return (normal: string, plain: string) => (easy ? plain : normal);
}
