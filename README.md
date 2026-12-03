# 우리 살 집 — 우리 가족, 어디서 살까?

“그때 내 돈으로 어떤 집을 살 수 있었고, 집을 샀다면 vs 전세로 살며 투자했다면 지금 자산은 얼마나 달라졌을까?”를 재현 가능한 계산으로 비교하는 프로젝트입니다.

## 현재 구현

- 현재 실거래 지도: 지도 이동 범위 조회, 줌별 지역 집계/단지 마커, 매매·전세·월세와 가격·면적 필터
- 단지 상세: 최신 거래, 최근 신고 내역, 가격 추이, 데이터 기준일·출처
- 타임머신 지도: 연·월/자기자본/가정 대출 설정, 예산 내 관측 단지, 최근 유사면적 가격과 변화율 비교
- 현재↔과거 전환 시 지도 중심·확대 수준·선택 단지·면적 조건 유지
- 데스크톱 3단 지도 레이아웃과 모바일 필터 Drawer·상세 Bottom Sheet
- 과거 기간·지역·예산·면적 기반 거래 관측 후보 검색
- 후보별 과거/최근 유사면적 가격 분포, 표본 수, 신뢰도, 전체 후보 변화 분포
- 네이버 지도 Web Dynamic Map 벡터 지도와 반응형 후보 목록
- 원금균등 대출, 취득·보유비, 전세보증금, 월세, 대체 투자 수익률 월별 현금흐름
- KOSPI·NASDAQ·S&P 500·예금·적금 금융자산 비교 UI/API(권리 확인 전 `INTERNAL_TEST` 합성값만 제공)
- 계산 결과에만 근거한 재현 가능한 해설과 근거·주의사항 UI/API
- 시장지표 API, 데이터 권리 상태 API, PostgreSQL/PostGIS 스키마
- 거래 정정 이력, 수집 실행, 라이선스 레지스트리, readiness, 입력 검증
- 계산 엔진 20개 골든 케이스 및 경계값 테스트
- Docker Compose 웹/API/PostGIS 실행

## 실행

### 로컬 개발 (맥): DB만 Docker, API·웹은 직접 실행

Docker Desktop을 켠 뒤 터미널 3개에서 각각 실행합니다.

```bash
npm run dev:db    # PostGIS 컨테이너만 (localhost:15432)
npm run dev:api   # Spring Boot bootRun (localhost:18080, 루트 .env의 API 키 사용)
npm run dev:web   # Next.js dev 서버 (localhost:3000, apps/web/.env.local 사용)
```

`dev:db`는 `docker-compose.dev.yml`을 함께 적용해 db 포트를 `127.0.0.1:15432`로 엽니다(기본 compose의 backend 네트워크는 internal이라 포트가 노출되지 않음). `scripts/dev-api.sh`가 루트 `.env`를 읽은 뒤 DB 주소만 `localhost:15432`로 바꿔 API를 띄웁니다. 웹 코드는 저장 즉시 반영되고, API는 재시작하면 반영됩니다. DB 종료는 `docker compose stop db`입니다.

### 초등학교 레이어와 통학구역

학교 위치는 공공데이터포털 「전국초중등학교위치표준데이터」, 통학구역은 학구도안내서비스(한국교육시설안전원) 공개 자료만 씁니다(네이버 지도 응답은 저장하지 않음). 점수·순위는 보여주지 않습니다. 통학구역은 공개 학구도 기준이라 실제 배정과 다를 수 있다고 화면에 함께 안내합니다.

```bash
# 1) 서울 학교 위치 수집 (루트 .env 에 DATA_GO_KR_API_KEY 필요, 키는 로그에 남지 않음)
cd apps/api && ./gradlew bootRun --args='--spring.main.web-application-type=none --housing-lab.schools.ingest=seoul'
#    키 발급 전/API 장애 시: 포털 "파일 다운로드" CSV로 같은 과정 실행
#    ./gradlew bootRun --args='--spring.main.web-application-type=none --housing-lab.schools.ingest-file=/경로/전국초중등학교위치표준데이터.csv'

# 2) 초등학교 통학구역 넣기 (학교 위치를 먼저 넣은 뒤, 3월·9월 기준 자료가 나오면 다시 실행)
./gradlew bootRun --args='--spring.main.web-application-type=none --housing-lab.schools.zones=/경로/초등학교통학구역.zip --housing-lab.schools.zone-links=/경로/학교학구도연계정보.csv'
```

API: `GET /api/v1/schools?bbox=minLng,minLat,maxLng,maxLat`(초등학교), `GET /api/v1/buildings/{id}/schools`(그 건물의 통학구역 학교), `GET /api/v1/schools/{id}/buildings`(통학구역 안 건물).

### 대출 가이드·계산기 (/loan, /loan/guide, 관리자 /admin/loan)

- 결과는 "공개된 규정 기준 예상 한도"이고 승인 판정이 아니다. 숫자는 모두 규정 테이블(`loan_rules`) + 결정적 계산 코드에서 나오고, LLM 은 숫자를 만들지 않는다.
- 계산은 **관리자가 승인한 규정만** 쓴다. 처음엔 시드 201건이 모두 draft 라 화면은 '확인 필요'만 보여 준다.
  `/admin/loan` 에서 출처 원문과 맞춰 본 뒤 영향 미리보기 → 승인한다. 승인할 때마다 규정 버전이 생기고 계산 결과에 버전이 남는다.
- 시드: `apps/api/src/main/resources/db/seed/loan_rules_seed.csv` (V7 이 draft 로 적재, 같은 내용은 같은 id 라 중복되지 않음)
- 수집: `LOAN_COLLECT_ENABLED=true` 면 매시 15분에 주기가 된 출처를 가져온다(robots.txt 확인, 해시 비교, 변경 알림).
  - HF u-보금자리론 금리: `DATA_GO_KR_API_KEY`, 5대 은행 공시 금리: `FINLIFE_API_KEY` → 값 그대로 draft
  - 정책 페이지 변경 + `OPENAI_API_KEY` 가 있으면 후보 추출. 근거 문장이 원문에 그대로 있고 값이 그 문장에 있어야 draft 가 된다.
  - 은행연합회 소비자포털은 robots.txt 가 전체 차단이라 쓰지 않는다.
- 개인 입력(소득·자산)은 저장하지 않는다. `save=true` 요청만 90일 보관(`LOAN_RUN_KEEP_DAYS`).

```bash
# 실제 DB 로 저장소·재현성 테스트 (변경은 롤백)
cd apps/api && POSTGIS_TEST_URL=jdbc:postgresql://localhost:15432/housing_lab ./gradlew test --tests '*LoanRepositoryPostgisTest'
```

### 전체 Docker (홈서버 배포와 동일)

```bash
cp .env.example .env
docker compose up --build
```

웹은 http://localhost:3000, API 상태는 http://localhost:18080/actuator/health/readiness 에서 확인합니다. 기본 API 포트는 기존 Jenkins의 8080 포트와 충돌하지 않도록 18080을 사용합니다.

## 홈서버 배포 (homeserver.lan)

```bash
deploy/deploy-all.sh   # db → api → web 전체
deploy/deploy-web.sh   # 웹만 (NEXT_PUBLIC_* 변경 시에도 이것으로 재빌드)
deploy/deploy-api.sh   # API만
deploy/deploy-db.sh    # DB만 (데이터는 볼륨에 유지)
deploy/status.sh       # 상태, `deploy/status.sh logs api` 로그
```

현재 작업 트리를 rsync로 서버 `~/apps/salljip`에 올린 뒤 서버에서 `docker compose up -d --build`를 실행합니다. 서버 설정은 서버의 `.env`(템플릿: `deploy/server.env.example`)에만 있고 동기화되지 않습니다. 웹 http://homeserver.lan:13000, API http://homeserver.lan:18080.

## 검증

```bash
npm run verify
```

지도·단지 상세·과거 검색의 거래 가격은 PostGIS에 적재한 국토교통부 매매 실거래만 사용하며 데모 모드는 없습니다. 전월세는 아직 수집하지 않아 가격 없이 표시됩니다. 시장지표·금융자산 비교값은 아직 실제 소스가 연결되지 않은 합성값입니다. 실제 데이터가 아니며 투자·대출·법률 판단에 사용할 수 없습니다. 외부 데이터는 `docs/licenses/README.md`의 권리 게이트 통과 전 공개 응답에서 차단합니다.

기본 지도는 네이버 지도 Web Dynamic Map의 GL 벡터 지도를 사용하며 일반·지형·위성 스타일을 전환할 수 있습니다. 브라우저에는 Client ID만 제공하며 Client Secret은 서버와 프런트엔드 코드에 저장하지 않습니다. 실제 과금과 무료 이용량은 네이버 클라우드 Maps 요금 정책을 따릅니다.

단지 목록과 위치는 수집한 실거래의 건물을 브이월드 지오코더로 좌표화한 것입니다(`IngestionRunner`, `MOLIT_API_KEY`·`VWORLD_API_KEY` 필요). DB가 비어 있으면 지도도 비어 있습니다. 거래 관측이 없는 단지는 가격을 추정하지 않고 지도에서 중립 점과 `최근 거래 없음` 상태로 표시합니다.
