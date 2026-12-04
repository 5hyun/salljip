import type { Share } from "@/lib/complex";
import { eok, koreanMoney, monthLabel } from "@/lib/format";

type Row = { key: string; label: string; available: boolean; gainPercent: number; finalNetWorthKrw?: number; gainKrw?: number };
const pct = (v: number) => (Math.abs(v) < 0.05 ? "0%" : `${v > 0 ? "+" : "−"}${Math.abs(v).toFixed(1)}%`);

/** 공유 카드 한 장에 들어갈 글. 금액(가진 돈 등)은 만든 사람이 보이기를 골랐을 때만 서버가 남긴다. */
export function shareSummary(share: Share): { title: string; lines: string[]; note: string; href: string } {
  const p = share.payload as Record<string, unknown>;
  if (share.kind === "THEN") {
    const total = Number(p.total ?? 0);
    const median = p.medianChangePercent != null ? Number(p.medianChangePercent) : null;
    const amount = typeof p.equityKrw === "number" ? ` ${eok(Number(p.equityKrw) + Number(p.loanKrw ?? 0))}으로` : "";
    return {
      title: `${monthLabel(String(p.month))},${amount} ${String(p.region ?? "")}`,
      lines: [`거래가 확인된 후보 ${total}곳`, median != null && p.compared ? `지금 가운데값 ${pct(median)}` : "요즘 거래가 적어 변화율은 계산하지 않았어요", `오른 곳 ${p.increased ?? 0} · 내린 곳 ${p.decreased ?? 0}`],
      note: `국토교통부 실거래가 · 기준일 ${String(p.dataAsOf ?? "").slice(0, 10)} · 과거 결과일 뿐이에요`,
      href: `/then`,
    };
  }
  if (share.kind === "COMPARE") {
    const rows = (p.rows as Row[] | undefined) ?? [];
    return {
      title: `${p.name ? `${String(p.name)} · ` : ""}${monthLabel(String(p.startMonth))} → 지금`,
      lines: rows.map((r) => r.available ? `${r.label} ${pct(r.gainPercent)}${typeof r.finalNetWorthKrw === "number" ? ` (${eok(r.finalNetWorthKrw)})` : ""}` : `${r.label} · 자료 연결 전`),
      note: "수수료·세금 일부 제외 · 과거 결과일 뿐이에요",
      href: `/compare`,
    };
  }
  const latest = p.latest as { priceKrw: number; date: string; areaM2: number; tradeType: string } | null;
  return {
    title: String(p.name ?? "단지"),
    lines: latest ? [`최근 ${latest.tradeType === "JEONSE" ? "전세" : "매매"} ${koreanMoney(latest.priceKrw)}`, `${latest.date} · 전용 ${latest.areaM2}㎡`] : ["최근 거래 기록 없음"],
    note: `국토교통부 실거래가 · 기준일 ${String(p.dataAsOf ?? "")}`,
    href: p.complexId ? `/complex/${String(p.complexId)}` : "/map",
  };
}
