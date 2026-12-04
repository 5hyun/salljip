"use client";

import { LineChart, ScatterChart } from "echarts/charts";
import { GridComponent, TooltipComponent } from "echarts/components";
import * as echarts from "echarts/core";
import { CanvasRenderer } from "echarts/renderers";
import { useEffect, useMemo, useRef } from "react";
import { eok, koreanMoney } from "@/lib/format";
import type { SeriesPoint } from "@/lib/complex";

echarts.use([LineChart, ScatterChart, GridComponent, TooltipComponent, CanvasRenderer]);

/** 거래 점 + 달마다 가운데값 선. 점을 누르면 그 거래를 돌려준다(그때라면? 버튼). */
export default function ComplexChart({ points, kind, onPick, label }: {
  points: SeriesPoint[];
  kind: "SALE" | "JEONSE";
  onPick: (point: SeriesPoint) => void;
  label: string;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const pickRef = useRef(onPick);
  useEffect(() => { pickRef.current = onPick; }, [onPick]);

  const monthly = useMemo(() => {
    const byMonth = new Map<string, number[]>();
    for (const p of points) {
      const m = p.date.slice(0, 7);
      byMonth.set(m, [...(byMonth.get(m) ?? []), p.priceKrw]);
    }
    return [...byMonth.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([m, v]) => {
      const s = [...v].sort((a, b) => a - b);
      const mid = s.length % 2 ? s[(s.length - 1) / 2] : Math.round((s[s.length / 2 - 1] + s[s.length / 2]) / 2);
      return [`${m}-15`, mid] as [string, number];
    });
  }, [points]);

  useEffect(() => {
    if (!ref.current || points.length === 0) return;
    const chart = echarts.init(ref.current);
    const css = getComputedStyle(document.documentElement);
    const t = (n: string) => css.getPropertyValue(n).trim();
    const color = kind === "SALE" ? t("--brand") : t("--down");
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    chart.setOption({
      animation: !reduced,
      grid: { left: 4, right: 12, top: 14, bottom: 4, containLabel: true },
      tooltip: {
        trigger: "item", borderWidth: 0, backgroundColor: t("--fg-strong"),
        textStyle: { color: "#fff", fontSize: 13, fontWeight: 600 },
        formatter: (p: { seriesIndex: number; value: [string, number, number?, number?] }) => p.seriesIndex === 0
          ? `${p.value[0]}<br/>${koreanMoney(p.value[1])}${p.value[2] ? ` · ${p.value[2]}㎡` : ""}${p.value[3] != null ? ` · ${p.value[3]}층` : ""}`
          : `${p.value[0].slice(0, 7)} 가운데값<br/>${koreanMoney(p.value[1])}`,
      },
      xAxis: { type: "time", axisLine: { lineStyle: { color: t("--border-normal") } }, axisTick: { show: false },
        axisLabel: { color: t("--fg-assistive"), fontSize: 12, hideOverlap: true, formatter: "{yyyy}.{MM}" }, splitLine: { show: false } },
      yAxis: { type: "value", scale: true, axisLabel: { color: t("--fg-assistive"), fontSize: 12, formatter: (v: number) => eok(v) },
        splitLine: { lineStyle: { color: t("--border-subtle") } } },
      series: [
        { type: "scatter", symbolSize: 7, itemStyle: { color, opacity: 0.45 }, emphasis: { scale: 1.8, itemStyle: { opacity: 1 } },
          data: points.map((p) => [p.date, p.priceKrw, p.areaM2, p.floor]) },
        { type: "line", showSymbol: false, smooth: 0.2, lineStyle: { color, width: 2.5 }, data: monthly, silent: true },
      ],
    });
    chart.on("click", (e) => {
      if (e.seriesIndex !== 0) return;
      const point = points[e.dataIndex];
      if (point) pickRef.current(point);
    });
    const ro = new ResizeObserver(() => chart.resize());
    ro.observe(ref.current);
    return () => { ro.disconnect(); chart.dispose(); };
  }, [kind, monthly, points]);

  if (points.length === 0) return <div className="chart-empty">이 조건으로는 거래 기록이 없어요.</div>;
  return <div className="complex-chart" ref={ref} role="img" aria-label={label} />;
}
