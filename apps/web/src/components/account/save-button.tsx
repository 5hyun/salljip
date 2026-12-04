"use client";

import { useEffect, useState } from "react";
import { Check, Heart, Layers, Bookmark } from "lucide-react";
import { addFavorite, CMP_KEY, FAV_KEY, getFavorites, removeFavorite, saveResult, stripPersonalFinance, toggleLocalCompare, toggleLocalFavorite } from "@/lib/account";
import { useLocalJson } from "./use-local";
import { useAccount } from "./use-account";
import "./account.css";

/**
 * ♡ 관심 단지. 로그인 전에는 이 기기에만 두고(로그인 묻지 않음), 로그인하면 계정으로 합친다.
 * "다른 기기에서도 보기"를 원하면 그때 로그인을 묻는다.
 */
export function FavoriteButton({ buildingId, buildingName }: { buildingId: string; buildingName: string }) {
  const { user, requireLogin } = useAccount();
  const local = useLocalJson<string[]>(FAV_KEY, []);
  const [server, setServer] = useState<boolean | null>(null);
  useEffect(() => {
    let cancelled = false;
    if (user?.agreed) getFavorites().then((ids) => { if (!cancelled) setServer(ids.includes(buildingId)); }).catch(() => {});
    return () => { cancelled = true; };
  }, [buildingId, user?.agreed]);
  const on = user?.agreed ? Boolean(server) : local.includes(buildingId);

  async function toggle() {
    if (user?.agreed) {
      const next = !on;
      setServer(next);
      try { await (next ? addFavorite(buildingId) : removeFavorite(buildingId)); } catch { setServer(!next); }
      return;
    }
    const next = toggleLocalFavorite(buildingId);
    if (next) requireLogin(`${buildingName}을(를) 관심 단지로 저장해 두면 다른 기기에서도 볼 수 있어요. 로그인 안 해도 이 기기에는 남아요.`, undefined,
      { type: "favorite", buildingId });
  }

  return <button type="button" className={`acc-save ${on ? "on" : ""}`} aria-pressed={on} onClick={toggle}>
    <Heart size={18} aria-hidden="true" fill={on ? "currentColor" : "none"} /> {on ? "관심 단지" : "관심 단지 ♡"}
  </button>;
}

/** 비교에 담기(2~3곳). 이 기기 바구니에 담고, 2곳 이상이면 저장할 때 로그인을 묻는다. */
export function CompareButton({ buildingId, onChange }: { buildingId: string; onChange?: (ids: string[]) => void }) {
  const ids = useLocalJson<string[]>(CMP_KEY, []);
  const on = ids.includes(buildingId);
  return <button type="button" className={`acc-save ${on ? "on" : ""}`} aria-pressed={on} onClick={() => {
    const next = toggleLocalCompare(buildingId);
    onChange?.(next);
  }}>
    <Layers size={18} aria-hidden="true" /> {on ? `비교에 담음 (${ids.length}/3)` : "비교에 담기"}
  </button>;
}

/** 비교 목록 저장(2~3곳 이상 담았을 때). */
export function SaveCompareListButton({ buildingIds }: { buildingIds: string[] }) {
  const { requireLogin } = useAccount();
  const [saved, setSaved] = useState(false);
  if (buildingIds.length < 2) return null;
  return <button type="button" className={`acc-save ${saved ? "on" : ""}`} onClick={() => {
    requireLogin("비교 목록을 저장해 두면 나중에 다시 열 수 있어요.", async () => {
      const { addCompareList } = await import("@/lib/account");
      await addCompareList(buildingIds);
      setSaved(true);
    }, { type: "compare", buildingIds });
  }}>{saved ? <><Check size={18} aria-hidden="true" /> 저장했어요</> : <><Bookmark size={18} aria-hidden="true" /> 비교 목록 저장</>}</button>;
}

/**
 * 그때라면·비교 결과 저장. params 에 소득·자산이 섞여 있어도 자동으로 뺀다(대출 계산기 입력은 저장하지 않음).
 * 가진 돈·대출 가정은 사용자가 이 버튼을 누를 때만 저장된다.
 */
export function SaveResultButton({ kind, title, params }: { kind: "then" | "compare"; title: string; params: Record<string, unknown> }) {
  const { requireLogin } = useAccount();
  const [state, setState] = useState<"idle" | "saving" | "saved" | "error">("idle");
  const clean = stripPersonalFinance(params);
  return <button type="button" className={`acc-save ${state === "saved" ? "on" : ""}`} disabled={state === "saving"} onClick={() => {
    requireLogin("이 결과를 저장해 두면 같은 조건으로 다시 열 수 있어요.", async () => {
      setState("saving");
      try {
        await saveResult(kind, title, clean);
        setState("saved");
      } catch {
        setState("error");
      }
    }, { type: "result", kind, title, params: clean });
  }}>
    {state === "saved" ? <><Check size={18} aria-hidden="true" /> 저장했어요</> : <><Bookmark size={18} aria-hidden="true" /> {state === "error" ? "다시 저장하기" : "이 결과 저장"}</>}
  </button>;
}
