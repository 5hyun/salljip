# 측정 결과 · 2026-12-04 (미니PC k3d, Mac → 미니PC 유선/Wi-Fi 동일 공유기 LAN)

부하: `ops/k6/map.js` — 홈, 지도 bbox(노원구 4×6 격자), 검색, 단지 상세(정보·거래 10건·3년 시계열), 지역 시세, 그때라면 검색.
기본 시나리오 2분 10초: 10 VU 30초 → 30 VU 60초 → 30 VU 30초 → 0. 미니PC 앞단 Traefik(18800) 기준.

## 1. 캐시 전 vs 후
| | 캐시 전 (fee474a, Redis 캐시 없음) | 캐시 후 1차 (8b71137, 막 배포) | 캐시 후 2차 (데운 뒤) |
|---|---|---|---|
| 에러율 (http_req_failed) | 0.00% (0/2,276) | 0.00% (0/6,281) | 0.00% (0/6,777) |
| API p95 (전체) | **3.74 s** | 273 ms | **190 ms** |
| 지도 bbox p95 | 6.62 s | 109 ms | 73 ms |
| 단지 상세 p95 | — (엔드포인트 없음) | 109 ms | 40 ms |
| 검색 p95 | — | 87 ms | 47 ms |
| 홈(페이지) p95 | 90 ms | 72 ms | 42 ms |
| 처리량 (iteration/s) | 3.4 | 5.9 | 6.4 |
| Redis 적중률 (cache_gets_total) | — | **84.6%** (3,442 hit / 628 miss) | **99.7%** (4,612 / 15) |

- 캐시 전 병목: PostGIS CPU 약 1,079m(4코어 중 1개 이상) — 지도 bbox 쿼리 반복. HPA 가 api 2→3 으로 늘렸지만 DB 가 막아 p95 가 줄지 않았다.
- 캐시별(2차): mapListings 923/0, complex 933/5, complexTrades 919/5, complexSeries 916/5, search 921/0. regionPrices 는 이 시나리오에서 호출 0(캐시 앞 단에서 응답하는 경로).

## 2. 무중단 배포 (롤링, ArgoCD)
| 시험 | 조건 | 결과 |
|---|---|---|
| 배포 1 (a9853e2) | 10 VU 6분 중 push → 빌드 → ArgoCD 롤링(api·web 모두 교체) | API 에러 0건. 홈 1/938 건 30초 타임아웃 → **전체 0.02%** |
| web 드레인 12초로 수정 후 배포 2 (aae6efd) | 10 VU 4분 | API 에러 0건. 홈 2/654 건 타임아웃 → **전체 0.06%** |
- push → 새 파드 배포 시작까지 약 1분 47초(이미지 캐시 적중 시 빌드 1초, ArgoCD 감지 최대 60초).
- 남은 문제: 롤링 중 홈(Next.js) 요청 일부가 30초 무응답. API 는 0건. 원인 미확정(보류 목록).

## 3. 파드 강제 종료 → 복구
| 대상 | 측정 | 결과 |
|---|---|---|
| api 파드 1개 `--grace-period=0 --force` | 대체 파드 Ready 까지 | **31.7 s** (JVM 기동 + Flyway 확인) |
| web 파드 1개 | 대체 파드 Ready 까지 | **3.4 s** |
| 10 VU 100초 중 api·web 각 1개 강제 종료 | 에러율 | 0.17% (2/1,156, 끊긴 진행 중 요청) |

## 4. HPA
- 캐시 전·후 모두 30 VU 에서 api 2→3(최대) 확장. 부하 직후 CPU 283%/70%(요청 150m 기준). 2분 안정화 뒤 축소.

## 5. 메모리 (부하 직후)
| 범위 | 사용 |
|---|---|
| mompyeon (api×3 412~548Mi, worker 285Mi, postgis 430Mi, web×2 45Mi, redis 9Mi) | 2,277 Mi |
| observability (prometheus 310, loki 150, alloy 91, tempo 89, grafana 55, ksm 15, node-exp 10) | 720 Mi |
| argocd | 209 Mi |
| kube-system (traefik, coredns, metrics-server, local-path) | 132 Mi |
| **k8s 파드 합계** | **3,344 Mi** |
| k3d 노드 컨테이너(k3s 본체 포함) | 5.17 GiB |
| 미니PC 전체 `free -m` used | 4,974 Mi / 15,768 Mi (기존 job-radar·salljip compose 약 0.7GiB 포함) |
- 예산(새 스택 ≤ 9GB) 안. 디스크: / 36G/98G, ~/k3d-data 95M.
