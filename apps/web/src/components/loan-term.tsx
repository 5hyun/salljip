"use client";

import { useEffect, useId, useRef, useState } from "react";
import { CircleHelp } from "lucide-react";
import { TERMS } from "@/lib/loan";

/** 용어 옆 물음표. 눌러야 열리고(터치 기기), 바깥을 누르거나 Esc 로 닫힌다. */
export default function Term({ id, children }: { id: keyof typeof TERMS | string; children?: React.ReactNode }) {
  const term = TERMS[id];
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLSpanElement>(null);
  const popId = useId();

  useEffect(() => {
    if (!open) return;
    const close = (event: Event) => {
      if (event instanceof KeyboardEvent ? event.key === "Escape" : !ref.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", close);
    document.addEventListener("keydown", close);
    return () => {
      document.removeEventListener("pointerdown", close);
      document.removeEventListener("keydown", close);
    };
  }, [open]);

  if (!term) return <>{children}</>;
  return <span className="loan-term" ref={ref}>
    {children}
    <button type="button" className="loan-term-button" aria-expanded={open} aria-controls={popId} aria-label={`${term.title} 뜻 보기`} onClick={() => setOpen((value) => !value)}>
      <CircleHelp size={15} aria-hidden="true" />
    </button>
    {open ? <span role="note" id={popId} className="loan-term-pop"><strong>{term.title}</strong>{term.body}</span> : null}
  </span>;
}
