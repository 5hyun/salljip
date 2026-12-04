"use client";

import { useCallback, useEffect, useSyncExternalStore } from "react";
import {
  addCompareList, addFavorite, clearLocal, getMe, localCompare, localFavorites, mergeLocal, type MeState, type PendingAction,
  saveResult, setPendingAction, stripPersonalFinance, takePendingAction,
} from "@/lib/account";

/** 로그인 상태와 로그인 바텀시트를 한 곳에서 관리한다(화면 어디서나 같은 상태). */
type Sheet = { open: boolean; reason: string; action: PendingAction | null; onDone: (() => void) | null };
type Store = { me: MeState | null; sheet: Sheet };

let store: Store = { me: null, sheet: { open: false, reason: "", action: null, onDone: null } };
const listeners = new Set<() => void>();
const emit = () => listeners.forEach((l) => l());
const set = (patch: Partial<Store>) => { store = { ...store, ...patch }; emit(); };
const subscribe = (l: () => void) => { listeners.add(l); return () => { listeners.delete(l); }; };
let loading: Promise<void> | null = null;

export async function refreshAccount() {
  try {
    set({ me: await getMe() });
  } catch {
    set({ me: { loggedIn: false } });
  }
}

/** 하려던 일을 계정에 실제로 반영한다. */
export async function runAction(action: PendingAction) {
  if (action.type === "favorite") await addFavorite(action.buildingId);
  else if (action.type === "compare") await addCompareList(action.buildingIds);
  else await saveResult(action.kind, action.title, stripPersonalFinance(action.params));
}

/** 로그인 직후: 이 기기에 모아 둔 것 합치기 + 로그인 전에 누른 동작 마저 하기. 약관 동의 전이면 기다린다. */
export async function afterLogin() {
  await refreshAccount();
  const me = store.me;
  if (!me?.loggedIn || !me.user.agreed) return;
  const favs = localFavorites();
  const cmp = localCompare();
  if (favs.length || cmp.length >= 2) {
    try {
      await mergeLocal(favs, cmp.length >= 2 ? [cmp] : []);
      clearLocal();
    } catch { /* 다음 로그인 때 다시 시도 */ }
  }
  const pending = takePendingAction();
  if (pending) {
    try { await runAction(pending); } catch { /* 실패하면 사용자가 다시 누르면 된다 */ }
  }
}

export function useAccount() {
  const snapshot = useSyncExternalStore(subscribe, () => store, () => store);
  useEffect(() => {
    if (!store.me && !loading) loading = afterLogin().finally(() => { loading = null; });
  }, []);

  /**
   * 저장하려는 순간에만 로그인을 묻는다. 이미 로그인(약관 동의 완료)했으면 바로 onDone.
   * action 을 넘기면 소셜 로그인으로 다른 사이트에 다녀와도 돌아와서 그 동작을 마저 한다.
   */
  const requireLogin = useCallback((reason: string, onDone?: () => void, action?: PendingAction) => {
    const me = store.me;
    if (me?.loggedIn && me.user.agreed) {
      onDone?.();
      return true;
    }
    setPendingAction(action ?? null);
    set({ sheet: { open: true, reason, action: action ?? null, onDone: onDone ?? null } });
    return false;
  }, []);

  const closeSheet = useCallback(() => {
    setPendingAction(null);
    set({ sheet: { open: false, reason: "", action: null, onDone: null } });
  }, []);

  /** 개발용 로그인처럼 페이지를 떠나지 않고 로그인이 끝났을 때 */
  const completeInPlace = useCallback(async () => {
    const { onDone } = store.sheet;
    set({ sheet: { ...store.sheet, open: false } });
    await afterLogin();
    if (store.me?.loggedIn && store.me.user.agreed) onDone?.();
  }, []);

  const me = snapshot.me;
  return {
    me,
    user: me?.loggedIn ? me.user : null,
    loading: me === null,
    sheet: snapshot.sheet,
    requireLogin,
    closeSheet,
    completeInPlace,
    refresh: refreshAccount,
  };
}
