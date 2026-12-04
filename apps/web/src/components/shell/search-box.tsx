"use client";

import { useRouter } from "next/navigation";
import { Building2, GraduationCap, MapPin, Search, X } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import { search, type SearchResult } from "@/lib/complex";
import { eok } from "@/lib/format";

type Option = { key: string; href: string; icon: "complex" | "place" | "school"; title: string; sub: string };

function toOptions(r: SearchResult): Option[] {
  return [
    ...r.complexes.map((c) => ({ key: `c${c.id}`, href: `/complex/${c.id}`, icon: "complex" as const, title: c.name,
      sub: [c.umdName ?? c.regionName, c.builtYear ? `${c.builtYear}년` : null, c.latestSaleKrw ? `최근 매매 ${eok(c.latestSaleKrw)}` : null].filter(Boolean).join(" · ") })),
    ...r.places.map((p) => ({ key: `p${p.regionCode}${p.umdName}`, href: `/map?${new URLSearchParams({ lat: String(p.latitude), lng: String(p.longitude) })}`, icon: "place" as const,
      title: p.umdName, sub: `${p.regionName} · 단지 ${p.complexCount}곳` })),
    ...r.schools.map((s) => ({ key: `s${s.id}`, href: `/school/${s.id}`, icon: "school" as const, title: s.name, sub: s.address ?? s.level })),
  ];
}

/**
 * 단지·동네·학교 검색(자동 완성). 키보드: ↑↓로 고르고 Enter로 이동, Esc로 닫기.
 */
export default function SearchBox({ autoFocus = false, placeholder = "단지 이름, 동네, 학교로 찾기" }: { autoFocus?: boolean; placeholder?: string }) {
  const router = useRouter();
  const [q, setQ] = useState("");
  const [result, setResult] = useState<{ q: string; options: Option[] } | null>(null);
  const [active, setActive] = useState(0);
  const [open, setOpen] = useState(false);
  const [failed, setFailed] = useState(false);
  const listId = useId();
  const inputRef = useRef<HTMLInputElement>(null);
  const trimmed = q.trim();

  useEffect(() => {
    if (trimmed.length < 1) return;
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      search(trimmed, controller.signal)
        .then((r) => { setResult({ q: trimmed, options: toOptions(r) }); setActive(0); setFailed(false); })
        .catch(() => { if (!controller.signal.aborted) setFailed(true); });
    }, 180);
    return () => { controller.abort(); window.clearTimeout(timer); };
  }, [trimmed]);

  const options = trimmed && result ? result.options : [];
  const showList = open && trimmed.length > 0;

  function go(option: Option | undefined) {
    if (!option) {
      if (trimmed) router.push(`/map?${new URLSearchParams({ q: trimmed })}`);
      return;
    }
    setOpen(false);
    router.push(option.href);
  }

  return <div className="search-box" role="search">
    <div className="search-field">
      <Search size={20} aria-hidden="true" />
      <input
        ref={inputRef}
        type="search"
        role="combobox"
        aria-expanded={showList}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={showList && options[active] ? `${listId}-${active}` : undefined}
        aria-label={placeholder}
        placeholder={placeholder}
        autoComplete="off"
        autoFocus={autoFocus}
        value={q}
        onChange={(e) => { setQ(e.target.value); setOpen(true); }}
        onFocus={() => setOpen(true)}
        onBlur={() => window.setTimeout(() => setOpen(false), 150)}
        onKeyDown={(e) => {
          if (e.key === "ArrowDown") { e.preventDefault(); setActive((a) => Math.min(options.length - 1, a + 1)); }
          else if (e.key === "ArrowUp") { e.preventDefault(); setActive((a) => Math.max(0, a - 1)); }
          else if (e.key === "Enter") { e.preventDefault(); go(options[active]); }
          else if (e.key === "Escape") setOpen(false);
        }}
      />
      {q ? <button type="button" className="search-clear" onClick={() => { setQ(""); inputRef.current?.focus(); }} aria-label="검색어 지우기"><X size={18} aria-hidden="true" /></button> : null}
    </div>
    {showList ? <ul className="search-options" id={listId} role="listbox" aria-label="검색 결과">
      {options.map((o, i) => <li key={o.key} id={`${listId}-${i}`} role="option" aria-selected={i === active}
        className={i === active ? "active" : ""} onMouseDown={(e) => { e.preventDefault(); go(o); }} onMouseEnter={() => setActive(i)}>
        <span className={`search-icon ${o.icon}`} aria-hidden="true">{o.icon === "complex" ? <Building2 size={18} /> : o.icon === "place" ? <MapPin size={18} /> : <GraduationCap size={18} />}</span>
        <span className="search-copy"><strong>{o.title}</strong><small>{o.sub}</small></span>
      </li>)}
      {result?.q === trimmed && options.length === 0 ? <li className="search-empty" role="option" aria-selected="false">
        &lsquo;{trimmed}&rsquo;로 찾은 곳이 없어요. 단지 이름 일부나 동 이름(예: 상계동)으로 찾아 보세요.
      </li> : null}
      {failed ? <li className="search-empty" role="option" aria-selected="false">검색이 잠시 안 돼요. 지도에서 찾아볼 수 있어요.</li> : null}
    </ul> : null}
  </div>;
}
