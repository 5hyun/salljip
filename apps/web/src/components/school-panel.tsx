"use client";

import { ChevronRight, ChevronsRight, CircleAlert, MapPin, X } from "lucide-react";
import { useOverlayScrollbar } from "@/lib/use-overlay-scrollbar";
import { useRef, useState } from "react";
import { fullMoney } from "@/lib/format";
import type { Building, BuildingSchoolsResponse, PropertyType, SchoolBuildingsResponse, SchoolPin } from "@/lib/types";

// 통학구역은 공개 학구도 기준이다. "배정된다"고 단정하지 않고, 점수·순위·좋다/나쁘다 같은 평가도 두지 않는다.
export type Loadable<T> = { status: "loading" } | { status: "error" } | { status: "ready"; data: T };

const ZONE_CAUTION = "실제 배정은 학년도·주소에 따라 달라질 수 있어요. 입학 전에 관할 교육지원청에 꼭 확인해 주세요.";
const GROUP_PAGE = 20;

function distanceLabel(meters: number) {
  return meters >= 1000 ? `${(meters / 1000).toFixed(1)}km` : `${fullMoney.format(meters)}m`;
}

function zoneFootnote(dataAsOf: string | null, source: string) {
  return `기준일 ${dataAsOf ?? "-"} · ${source}`;
}

/** 건물 상세 카드 안의 "배정 초등학교" 영역. */
export function AssignedSchools({ state, onSelectSchool }: { state: Loadable<BuildingSchoolsResponse>; onSelectSchool: (school: SchoolPin) => void }) {
  return <section className="detail-section">
    <div className="section-head"><h3>배정 초등학교</h3><span>통학구역 기준</span></div>
    {state.status === "loading" ? <div className="school-empty" aria-busy="true">통학구역을 찾는 중…</div> : null}
    {state.status === "error" ? <div className="school-empty">통학구역 정보를 불러오지 못했어요.</div> : null}
    {state.status === "ready" && !state.data.zoneFound ? <div className="school-empty">이 건물 위치로는 통학구역을 찾지 못했어요.</div> : null}
    {state.status === "ready" && state.data.zoneFound ? <>
      <div className="school-list">
        {state.data.schools.map((item) => <button type="button" className="school-row" key={item.school.id} onClick={() => onSelectSchool(item.school)}>
          <i className="school-badge" aria-hidden="true">초</i>
          <span className="school-row-main">
            <strong>{item.school.name}{item.school.innovation ? <em className="innov-tag">혁신</em> : null}</strong>
            <small>{[item.school.foundingType, `직선 ${distanceLabel(item.distanceMeters)}`].filter(Boolean).join(" · ")}</small>
          </span>
          <ChevronRight size={18} aria-hidden="true" />
        </button>)}
      </div>
      {state.data.schools.some((item) => item.sharedZone) ? <p className="school-note">공동통학구역이라 배정될 수 있는 학교가 여러 곳이에요.</p> : null}
      {state.data.nearBoundary ? <p className="school-note caution">통학구역 경계와 가까운 위치라 실제 배정 학교가 다를 수 있어요.</p> : null}
      <p className="school-note">{ZONE_CAUTION}</p>
      <p className="data-footnote">{zoneFootnote(state.data.dataAsOf, state.data.source)}</p>
    </> : null}
  </section>;
}

const GROUPS: Array<{ label: string; types: PropertyType[] }> = [
  { label: "아파트", types: ["APT"] },
  { label: "연립·다세대·빌라", types: ["ROW", "MULTI", "RH"] },
  { label: "오피스텔", types: ["OFFI"] },
];

/** 초등학교를 눌렀을 때의 상세 카드. 통학구역 안 건물 목록을 보여주고, 누르면 그 건물로 간다. 학교가 바뀌면 key 로 새로 그린다. */
export default function SchoolPanel({
  school,
  state,
  mobileOpen,
  onClose,
  onSelectBuilding,
  onCollapse,
}: {
  school: SchoolPin;
  state: Loadable<SchoolBuildingsResponse>;
  mobileOpen: boolean;
  onClose: () => void;
  onSelectBuilding: (building: Building) => void;
  onCollapse?: () => void;
}) {
  const panelRef = useRef<HTMLElement>(null);
  useOverlayScrollbar(panelRef);
  const [shown, setShown] = useState<Record<string, number>>({});
  const buildings = state.status === "ready" ? state.data.buildings : [];
  const noZoneReason = school.foundingType === "사립" || school.foundingType === "국립"
    ? `${school.foundingType} 초등학교는 통학구역이 없어요.`
    : "이 학교의 통학구역 정보를 찾지 못했어요.";

  return <aside ref={panelRef} className={`detail-panel ${mobileOpen ? "mobile-open" : ""}`} aria-label="선택한 초등학교 정보">
    <div className="detail-grabber" aria-hidden="true" />
    <button type="button" className="detail-close" onClick={onClose} aria-label="닫기"><X size={19} aria-hidden="true" /></button>
    {onCollapse ? <button type="button" className="panel-collapse right" onClick={onCollapse} aria-label="상세 패널 접기" title="패널 접기">
      <ChevronsRight size={18} aria-hidden="true" />
    </button> : null}

    <header className="detail-head">
      <h2>{school.name}</h2>
      {school.address ? <p><MapPin size={14} aria-hidden="true" />{school.address}</p> : null}
      <ul className="detail-facts">
        <li>초등학교</li>
        {school.foundingType ? <li>{school.foundingType}</li> : null}
        {school.innovation ? <li className="innov">서울형 혁신미래학교</li> : null}
      </ul>
    </header>

    <section className="detail-section">
      <div className="section-head">
        <h3>이 학교 통학구역 안의 집</h3>
        {state.status === "ready" && state.data.zoneFound ? <span>{fullMoney.format(buildings.length)}곳</span> : null}
      </div>
      {state.status === "loading" ? <div className="school-empty" aria-busy="true">통학구역 안의 집을 찾는 중…</div> : null}
      {state.status === "error" ? <div className="school-empty">통학구역 정보를 불러오지 못했어요.</div> : null}
      {state.status === "ready" && !state.data.zoneFound ? <div className="school-empty">{noZoneReason}</div> : null}
      {state.status === "ready" && state.data.zoneFound && buildings.length === 0
        ? <div className="school-empty">통학구역 안에서 실거래가 신고된 집이 아직 없어요.</div> : null}

      {GROUPS.map((group) => {
        const items = buildings.filter((item) => group.types.includes(item.building.propertyType ?? "APT"));
        if (items.length === 0) return null;
        const limit = shown[group.label] ?? GROUP_PAGE;
        return <div className="zone-group" key={group.label}>
          <h4>{group.label} <span>{fullMoney.format(items.length)}</span></h4>
          <div className="school-list">
            {items.slice(0, limit).map((item) => <button type="button" className="school-row" key={item.building.id} onClick={() => onSelectBuilding(item.building)}>
              <span className="school-row-main">
                <strong>{item.building.name}</strong>
                <small>{item.building.address}</small>
              </span>
              {item.sharedZone ? <em className="change-chip">공동통학구역</em> : null}
              <ChevronRight size={18} aria-hidden="true" />
            </button>)}
          </div>
          {items.length > limit ? <button type="button" className="zone-more" onClick={() => setShown((current) => ({ ...current, [group.label]: limit + GROUP_PAGE }))}>
            {fullMoney.format(Math.min(GROUP_PAGE, items.length - limit))}곳 더 보기
          </button> : null}
        </div>;
      })}
    </section>

    <div className="data-caution"><CircleAlert size={16} aria-hidden="true" /><p><strong>알아두세요</strong>통학구역 안에 있다는 뜻이에요. {ZONE_CAUTION}</p></div>
    <p className="data-footnote">
      {state.status === "ready" ? zoneFootnote(state.data.dataAsOf, state.data.source) : null}
      <br />국토교통부 실거래가가 신고된 집만 보여드려요. 위치는 단지·지번 대표 지점 기준이에요.
    </p>
  </aside>;
}
