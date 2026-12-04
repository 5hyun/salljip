"use client";

import Link from "next/link";
import { ArrowLeft, CircleAlert, ExternalLink, Footprints } from "lucide-react";
import { useEffect, useState } from "react";
import AppHeader from "@/components/shell/app-header";
import { getSchoolBuildings } from "@/lib/api";
import { getSchool, type SchoolDetail } from "@/lib/complex";
import type { SchoolBuildingsResponse } from "@/lib/types";

const LEVEL: Record<string, string> = { ELEMENTARY: "초등학교", MIDDLE: "중학교", HIGH: "고등학교" };

/** 학교 상세. 순위·등급·학업성취도·진학 실적은 보여 주지 않는다. */
export default function SchoolDetailView({ id }: { id: string }) {
  const [school, setSchool] = useState<SchoolDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [zone, setZone] = useState<SchoolBuildingsResponse | null>(null);

  useEffect(() => {
    const c = new AbortController();
    getSchool(id).then(setSchool).catch((e) => setError(e instanceof Error ? e.message : "학교를 불러오지 못했어요."));
    getSchoolBuildings(id, c.signal).then(setZone).catch(() => undefined);
    return () => c.abort();
  }, [id]);

  return <div className="screen">
    <AppHeader />
    <main className="screen-main narrow" id="main">
      <nav className="crumbs"><Link href={school ? `/map?lat=${school.latitude}&lng=${school.longitude}` : "/map"}><ArrowLeft size={16} aria-hidden="true" />지도</Link></nav>
      {error ? <div className="notice-box" role="alert"><CircleAlert size={18} aria-hidden="true" />{error}</div> : null}
      {!school && !error ? <div className="skeleton-block" aria-busy="true" /> : null}
      {school ? <>
        <header className="cx-head">
          <h1>{school.name}</h1>
          <p>{LEVEL[school.level] ?? school.level}{school.address ? ` · ${school.address}` : ""}</p>
          <div className="school-tags big">
            {school.foundingType ? <i className="badge">{school.foundingType}</i> : null}
            {school.programs.map((p) => <a key={`${p.type}${p.designationYear}`} className="badge innov" href={p.sourceUrl} target="_blank" rel="noreferrer">{p.label} · {p.designationYear}년 지정</a>)}
          </div>
          <p className="source-line">{school.programsNote}</p>
        </header>

        <section className="cx-section">
          <h2>학교 기본</h2>
          {school.stats ? <dl className="facts">
            <div><dt>학생 수</dt><dd>{school.stats.students ?? "-"}명</dd></div>
            <div><dt>학급 수</dt><dd>{school.stats.classes ?? "-"}개</dd></div>
            <div><dt>학급당 학생 수</dt><dd>{school.stats.studentsPerClass ?? "-"}명</dd></div>
          </dl> : <p className="hint">{school.statsNote}</p>}
          <p className="hint">특색 교육: 공식 운영계획·공시에 근거한 태그만 보여 드려요. {school.programs.length ? "" : "지금은 정보 미확인이에요."}</p>
          <a className="link-card" href={school.schoolInfoUrl} target="_blank" rel="noreferrer"><ExternalLink size={18} aria-hidden="true" /><span><strong>학교알리미에서 공시 보기</strong><small>교육부 공식 공시 사이트</small></span></a>
        </section>

        <section className="cx-section">
          <h2>통학구역 안 아파트</h2>
          {zone === null ? <div className="skeleton-block short" /> : !zone.zoneFound ? <p className="hint">이 학교의 통학구역 자료가 없어요(서울 초등학교만 제공).</p> : <ul className="plain-list">
            {zone.buildings.slice(0, 30).map((b) => <li key={b.building.id}><Link href={`/complex/${b.building.id}`}>{b.building.name}</Link>{b.sharedZone ? <small> · 공동통학구역</small> : null}</li>)}
            {zone.buildings.length > 30 ? <li className="hint">외 {zone.buildings.length - 30}곳</li> : null}
          </ul>}
          <p className="hint"><Footprints size={14} aria-hidden="true" /> 단지 화면의 &lsquo;걸어서 몇 분&rsquo;은 직선거리×1.3을 분당 75m로 나눈 추정이고, 지도상 직선거리를 함께 적어요.</p>
        </section>

        <ul className="notices">{school.notices.map((n) => <li key={n}>{n}</li>)}</ul>
        <p className="source-line">출처: {school.source}{school.dataAsOf ? ` · ${school.dataAsOf} 기준` : ""}</p>
      </> : null}
    </main>
  </div>;
}
