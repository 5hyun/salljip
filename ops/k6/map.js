// 맘편한 우리집 핵심 조회 부하 테스트 (Mac → 미니PC).
// 실행: k6 run -e BASE=http://homeserver.lan:18800 ops/k6/map.js
// 짧게: k6 run -e BASE=... -e DURATION=short ops/k6/map.js
import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const BASE = __ENV.BASE || 'http://homeserver.lan:18800';
const errors = new Rate('app_errors');
const mapLatency = new Trend('map_bbox_ms', true);

const SEARCH = ['상계', '중계', '하계', '공릉', '월계', '노원', '주공', '롯데'];
const short = (__ENV.DURATION || 'normal') === 'short';
export const options = {
  scenarios: {
    browse: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: short
        ? [{ duration: '20s', target: 10 }, { duration: '40s', target: 10 }, { duration: '10s', target: 0 }]
        : [{ duration: '30s', target: 10 }, { duration: '60s', target: 30 }, { duration: '30s', target: 30 }, { duration: '10s', target: 0 }],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{kind:api}': ['p(95)<800'],
    'http_req_duration{kind:page}': ['p(95)<1500'],
    app_errors: ['rate<0.01'],
    'http_req_duration{name:map_bbox}': ['p(95)<1500'],
    'http_req_duration{name:complex}': ['p(95)<1000'],
    'http_req_duration{name:search}': ['p(95)<500'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// 노원구 안을 지도에서 움직이는 사용자처럼 bbox 를 바꿔 가며 부른다(캐시 키가 여러 개 생기게, 그러나 무한하지는 않게 격자로).
const LNG0 = 127.040, LAT0 = 37.614, STEP = 0.012;
function randomBbox() {
  const i = Math.floor(Math.random() * 4), j = Math.floor(Math.random() * 6);
  const minLng = (LNG0 + i * STEP).toFixed(3), minLat = (LAT0 + j * STEP).toFixed(3);
  return `${minLng},${minLat},${(LNG0 + (i + 1) * STEP).toFixed(3)},${(LAT0 + (j + 1) * STEP).toFixed(3)}`;
}

export function setup() {
  const r = http.get(`${BASE}/api/v1/map/apartments?regionCode=11350&transactionType=SALE&priceMin=0&priceMax=1500000000&areaMin=40&areaMax=85`);
  const ids = (r.json() || []).filter((x) => x.latestTrade).slice(0, 200).map((x) => x.building.id);
  if (ids.length === 0) throw new Error('단지 목록을 못 받았어요');
  return { ids };
}

export default function (data) {
  const id = data.ids[Math.floor(Math.random() * data.ids.length)];
  group('home', () => {
    const r = http.get(`${BASE}/`, { tags: { kind: 'page', name: 'home' } });
    errors.add(!check(r, { 'home 200': (x) => x.status === 200 }));
  });
  sleep(0.5);
  group('map', () => {
    const q = `regionCode=11350&transactionType=SALE&priceMin=0&priceMax=1500000000&areaMin=40&areaMax=85&bbox=${randomBbox()}`;
    const r = http.get(`${BASE}/api/v1/map/apartments?${q}`, { tags: { kind: 'api', name: 'map_bbox' } });
    mapLatency.add(r.timings.duration);
    errors.add(!check(r, { 'map 200': (x) => x.status === 200 }));
  });
  sleep(0.5);
  group('search', () => {
    const q = SEARCH[Math.floor(Math.random() * SEARCH.length)];
    const r = http.get(`${BASE}/api/v1/search?q=${encodeURIComponent(q)}`, { tags: { kind: 'api', name: 'search' } });
    errors.add(!check(r, { 'search 200': (x) => x.status === 200 }));
  });
  group('detail', () => {
    const c = http.get(`${BASE}/api/v1/complexes/${id}`, { tags: { kind: 'api', name: 'complex' } });
    errors.add(!check(c, { 'complex 200': (x) => x.status === 200 }));
    const t = http.get(`${BASE}/api/v1/complexes/${id}/trades?page=0&size=10`, { tags: { kind: 'api', name: 'complex_trades' } });
    errors.add(!check(t, { 'complex trades 200': (x) => x.status === 200 }));
    const g = http.get(`${BASE}/api/v1/complexes/${id}/series?period=3y`, { tags: { kind: 'api', name: 'complex_series' } });
    errors.add(!check(g, { 'series 200': (x) => x.status === 200 }));
    const s = http.get(`${BASE}/api/v1/region-prices?regionCode=11350`, { tags: { kind: 'api', name: 'region_price' } });
    errors.add(!check(s, { 'region 200': (x) => x.status === 200 }));
  });
  sleep(0.5);
  group('past', () => {
    const body = JSON.stringify({
      period: { from: '2021-08-01', to: '2022-01-31' }, regionCodes: ['11350'], equityKrw: 300000000, assumedLoanKrw: 200000000,
      acquisitionCostKrw: 12000000, areaM2: { min: 40, max: 85 }, sort: 'observedPriceAsc', limit: 30, cursor: null,
    });
    const r = http.post(`${BASE}/api/v1/historical-options/search`, body, { headers: { 'Content-Type': 'application/json' }, tags: { kind: 'api', name: 'past_search' } });
    errors.add(!check(r, { 'past 200': (x) => x.status === 200 }));
  });
  sleep(1);
}
