"use client";

import Link from "next/link";
import { X } from "lucide-react";
import { useEffect, useState } from "react";
import { SaveCompareListButton } from "@/components/account/save-button";
import { useLocalJson } from "@/components/account/use-local";
import AppHeader from "@/components/shell/app-header";
import { CMP_KEY, toggleLocalCompare } from "@/lib/account";
import { getComplex, type ComplexDetail } from "@/lib/complex";
import { areaLabel, dayLabel, eok, fullMoney } from "@/lib/format";
import { useSettings } from "@/lib/settings";

/** 비교에 담은 단지 2~3곳을 같은 줄 기준으로 나란히. 순위·추천 표시는 하지 않는다. */
export default function CartView() {
  const ids = useLocalJson<string[]>(CMP_KEY, []);
  const { unit } = useSettings();
  const [items, setItems] = useState<Record<string, ComplexDetail | "error">>({});

  useEffect(() => {
    for (const id of ids) {
      if (items[id]) continue;
      getComplex(id).then((d) => setItems((m) => ({ ...m, [id]: d }))).catch(() => setItems((m) => ({ ...m, [id]: "error" })));
    }
  }, [ids, items]);

  const loaded = ids.map((id) => [id, items[id]] as const);
  const rows: Array<[string, (d: ComplexDetail) => React.ReactNode]> = [
    ["최근 매매", (d) => d.sale ? <><b>{eok(d.sale.latest.priceKrw)}</b><small>{dayLabel(d.sale.latest.contractDate, true)} · {areaLabel(d.sale.latest.areaM2, unit)}</small></> : "기록 없음"],
    ["같은 면적 최고가 대비", (d) => d.sale?.diffFromMaxKrw != null ? (d.sale.diffFromMaxKrw === 0 ? "최고가와 같음" : `${d.sale.diffFromMaxKrw < 0 ? "▼" : "▲"} ${eok(Math.abs(d.sale.diffFromMaxKrw))}`) : "-"],
    ["최근 3개월 가운데값", (d) => d.sale?.median3mKrw != null ? <>{eok(d.sale.median3mKrw)}<small>{d.sale.median3mCount}건</small></> : "거래 적음"],
    ["최근 전세", (d) => d.jeonse ? <>{eok(d.jeonse.latest.priceKrw)}<small>{dayLabel(d.jeonse.latest.contractDate, true)}</small></> : "기록 없음"],
    ["준공", (d) => d.info.builtYear ? `${d.info.builtYear}년` : "-"],
    ["쌓인 거래", (d) => `매매 ${fullMoney.format(d.saleCount)} · 전세 ${fullMoney.format(d.jeonseCount)}`],
  ];

  return <div className="screen">
    <AppHeader />
    <main className="screen-main wide" id="main">
      <h1 className="page-title">비교함</h1>
      {ids.length === 0 ? <div className="notice-box">아직 담은 단지가 없어요. 단지 화면에서 &lsquo;비교에 담기&rsquo;를 눌러 2~3곳을 담아 보세요. <Link href="/map">지도로 가기</Link></div> : <>
        {ids.length === 1 ? <p className="hint">한 곳 더 담으면 나란히 볼 수 있어요.</p> : null}
        <div className="cart-scroll">
          <table className="cart-tbl">
            <caption className="sr-only">담은 단지 비교</caption>
            <thead><tr><th scope="col"><span className="sr-only">항목</span></th>
              {loaded.map(([id, d]) => <th scope="col" key={id}>
                {d && d !== "error" ? <Link href={`/complex/${id}`}>{d.info.name}</Link> : d === "error" ? "불러오지 못함" : "…"}
                <button type="button" className="icon-btn" onClick={() => toggleLocalCompare(id)} aria-label="비교함에서 빼기"><X size={16} aria-hidden="true" /></button>
              </th>)}</tr></thead>
            <tbody>{rows.map(([label, fn]) => <tr key={label}><th scope="row">{label}</th>
              {loaded.map(([id, d]) => <td key={id}>{d && d !== "error" ? fn(d) : "-"}</td>)}</tr>)}</tbody>
          </table>
        </div>
        <p className="source-line">출처: 국토교통부 실거래가 공개시스템. 가격은 실제 신고된 거래이고, 순위나 추천은 하지 않아요.</p>
        {ids.length >= 2 ? <SaveCompareListButton buildingIds={ids} /> : null}
      </>}
    </main>
  </div>;
}
