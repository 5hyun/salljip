"use client";

import { useEffect, type RefObject } from "react";

/**
 * 공중에 떠 있는 스크롤 막대. 기본 스크롤 막대는 숨겨서 내용 너비를 차지하지 않게 하고,
 * 얇은 막대를 내용 위에 그린다. 스크롤·마우스를 올릴 때만 보이고 잠시 뒤 사라진다. 끌어서 옮길 수도 있다.
 * 휠·키보드·터치 스크롤은 원래대로 브라우저가 처리한다.
 */
export function useOverlayScrollbar(ref: RefObject<HTMLElement | null>, enabled = true) {
  useEffect(() => {
    const el = ref.current;
    if (!el || !enabled) return;
    el.classList.add("ovs");
    const thumb = document.createElement("div");
    thumb.className = "ovs-thumb";
    thumb.setAttribute("aria-hidden", "true");
    el.appendChild(thumb);

    let hideTimer = 0;
    let dragging: { startY: number; startTop: number } | null = null;
    const MIN = 28;
    const INSET = 4;

    const update = () => {
      const { scrollTop, scrollHeight, clientHeight } = el;
      const scrollable = scrollHeight - clientHeight;
      if (scrollable <= 1) { thumb.style.display = "none"; return; }
      thumb.style.display = "block";
      const track = clientHeight - INSET * 2;
      const height = Math.max(MIN, (clientHeight / scrollHeight) * track);
      const top = INSET + (scrollTop / scrollable) * (track - height);
      thumb.style.height = `${height}px`;
      // 막대가 내용과 함께 스크롤되므로 scrollTop 만큼 더해 화면에 고정한다.
      thumb.style.transform = `translateY(${scrollTop + top}px)`;
    };
    const show = () => {
      update();
      thumb.classList.add("on");
      window.clearTimeout(hideTimer);
      hideTimer = window.setTimeout(() => { if (!dragging) thumb.classList.remove("on"); }, 900);
    };
    const onDown = (e: PointerEvent) => {
      e.preventDefault();
      dragging = { startY: e.clientY, startTop: el.scrollTop };
      thumb.setPointerCapture(e.pointerId);
      thumb.classList.add("drag");
    };
    const onMove = (e: PointerEvent) => {
      if (!dragging) return;
      const track = el.clientHeight - INSET * 2 - thumb.offsetHeight;
      const ratio = (el.scrollHeight - el.clientHeight) / Math.max(1, track);
      el.scrollTop = dragging.startTop + (e.clientY - dragging.startY) * ratio;
    };
    const onUp = () => { dragging = null; thumb.classList.remove("drag"); show(); };

    const resize = new ResizeObserver(update);
    resize.observe(el);
    const mutations = new MutationObserver(() => requestAnimationFrame(update));
    mutations.observe(el, { childList: true, subtree: true });
    // React가 className을 다시 쓰면 ovs가 지워진다. 지워지면 바로 되돌린다.
    const classWatch = new MutationObserver(() => { if (!el.classList.contains("ovs")) el.classList.add("ovs"); });
    classWatch.observe(el, { attributes: true, attributeFilter: ["class"] });
    el.addEventListener("scroll", show, { passive: true });
    el.addEventListener("pointerenter", show);
    thumb.addEventListener("pointerdown", onDown);
    thumb.addEventListener("pointermove", onMove);
    thumb.addEventListener("pointerup", onUp);
    thumb.addEventListener("pointercancel", onUp);
    update();

    return () => {
      window.clearTimeout(hideTimer);
      resize.disconnect();
      mutations.disconnect();
      classWatch.disconnect();
      el.removeEventListener("scroll", show);
      el.removeEventListener("pointerenter", show);
      thumb.remove();
      el.classList.remove("ovs");
    };
  }, [ref, enabled]);
}
