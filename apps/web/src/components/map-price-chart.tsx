"use client";

import { LineChart } from "echarts/charts";
import { GridComponent, MarkLineComponent, TooltipComponent } from "echarts/components";
import * as echarts from "echarts/core";
import { CanvasRenderer } from "echarts/renderers";
import { useEffect, useRef } from "react";
import type { MapMode, Trade } from "@/lib/types";

echarts.use([LineChart, GridComponent, MarkLineComponent, TooltipComponent, CanvasRenderer]);

const currency = new Intl.NumberFormat("ko-KR");

export default function MapPriceChart({
  trades,
  mode,
  selectedMonth,
}: {
  trades: Trade[];
  mode: MapMode;
  selectedMonth: string;
}) {
  const elementRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!elementRef.current) return;
    const chart = echarts.init(elementRef.current);
    const ordered = [...trades].sort((a, b) => a.contractDate.localeCompare(b.contractDate));
    const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    // 색은 globals.css 디자인 토큰에서 읽어 지도·목록과 같은 팔레트를 쓴다.
    const tokens = getComputedStyle(document.documentElement);
    const token = (name: string) => tokens.getPropertyValue(name).trim();
    const lineColor = token(mode === "PAST" ? "--past" : "--brand");
    chart.setOption({
      animation: !reducedMotion,
      animationDuration: 420,
      grid: { left: 6, right: mode === "PAST" ? 30 : 10, top: 16, bottom: 22, containLabel: true },
      tooltip: {
        trigger: "axis",
        borderWidth: 0,
        backgroundColor: token("--fg-strong"),
        textStyle: { color: token("--fg-on-accent"), fontSize: 12, fontWeight: 600 },
        valueFormatter: (value: unknown) => `${currency.format(Number(value))}원`,
      },
      xAxis: {
        type: "category",
        boundaryGap: false,
        data: ordered.map((trade) => trade.contractDate.slice(0, 7).replace("-", ".")),
        axisLine: { lineStyle: { color: token("--border-subtle") } },
        axisTick: { show: false },
        axisLabel: { color: token("--fg-assistive"), fontSize: 11, fontWeight: 550, hideOverlap: true },
      },
      yAxis: {
        type: "value",
        scale: true,
        axisLabel: {
          color: token("--fg-assistive"),
          fontSize: 11,
          fontWeight: 550,
          formatter: (value: number) => `${(value / 100_000_000).toFixed(1)}억`,
        },
        splitLine: { lineStyle: { color: token("--border-subtle") } },
      },
      series: [{
        type: "line",
        data: ordered.map((trade) => trade.priceKrw),
        smooth: 0.28,
        showSymbol: ordered.length < 8,
        symbolSize: 6,
        lineStyle: { color: lineColor, width: ordered.length > 60 ? 1.5 : 3 },
        itemStyle: { color: lineColor },
        areaStyle: { color: lineColor, opacity: 0.12 },
        markLine: mode === "PAST" ? {
          silent: true,
          symbol: "none",
          lineStyle: { color: token("--past-deep"), type: "dashed" },
          label: { formatter: selectedMonth.replace("-", "."), color: token("--past-deep"), fontSize: 11, fontWeight: 650 },
          data: [{ xAxis: selectedMonth.replace("-", ".") }],
        } : undefined,
      }],
    });
    const observer = new ResizeObserver(() => chart.resize());
    observer.observe(elementRef.current);
    return () => {
      observer.disconnect();
      chart.dispose();
    };
  }, [mode, selectedMonth, trades]);

  if (trades.length === 0) {
    return <div className="chart-empty">비교할 거래 관측치가 없습니다.</div>;
  }
  return <div className="map-price-chart" ref={elementRef} aria-label="실거래가 추이 차트" />;
}
