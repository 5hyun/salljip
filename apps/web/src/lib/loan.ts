// 대출 가이드·계산기 공용 타입과 도우미. 숫자는 모두 서버(규정 테이블 + 결정적 계산)에서 온다.

export type HomeStatus = "NONE" | "ONE" | "MULTI";
export type Repayment = "EQUAL_PAYMENT" | "EQUAL_PRINCIPAL" | "GRADUATED";
export type ScenarioStatus = "ELIGIBLE" | "NOT_ELIGIBLE" | "NEEDS_CHECK";
export type CheckResult = "PASS" | "FAIL" | "UNKNOWN";

export type EstimateRequest = {
  house: { priceKrw: number; regionCode: string; exclusiveAreaM2?: number | null; name?: string | null; buildingId?: string | null };
  cashKrw: number;
  income: { applicantKrw: number; spouseKrw?: number | null; applicantAge?: number | null };
  household: {
    home: HomeStatus; firstTime: boolean; newlywed: boolean; children: number; newborn2y: boolean;
    householdHead?: boolean | null; netAssetsKrw?: number | null;
  };
  existingLoans: Array<{ kind: "MORTGAGE" | "OTHER"; monthlyPaymentKrw: number; balanceKrw: number; annualRatePercent?: number | null }>;
  maturityYears: number;
  repayment: Repayment;
  bankRateAssumptionPercent?: number | null;
  save?: boolean;
};

export type RuleRef = { id: string; product: string; item: string; sourceUrl: string; sourcePublishedAt: string | null };
export type Check = { code: string; result: CheckResult; message: string };
export type LimitComponent = { item: string; label: string; amountKrw: number | null; detail: string };
export type Scenario = {
  key: string; title: string; status: ScenarioStatus; checks: Check[];
  limit: { amountKrw: number | null; binding: string[]; components: LimitComponent[] };
  rate: { minPercent: number | null; maxPercent: number | null; appliedPercent: number | null; basis: string } | null;
  payment: { repayment: Repayment; months: number; firstMonthKrw: number; lastMonthKrw: number; totalInterestKrw: number;
    years: Array<{ year: number; principalKrw: number; interestKrw: number; balanceKrw: number }> } | null;
  loanKrw: number | null; requiredCashKrw: number | null; cashGapKrw: number | null;
  parts: Array<{ product: string; amountKrw: number; ratePercent: number }> | null;
  notes: string[]; rules: RuleRef[];
};
export type Costs = {
  acquisitionTaxKrw: number; educationTaxKrw: number; ruralTaxKrw: number; reliefKrw: number; brokerFeeKrw: number;
  totalKrw: number; notes: string[]; rules: RuleRef[];
};
export type EstimateResponse = {
  rulesetVersionId: string; rulesetHash: string; asOfDate: string; engineVersion: string; regionClass: string;
  costs: Costs; needKrw: number; scenarios: Scenario[]; disclaimers: string[]; pendingRuleDrafts: number; runId: string | null;
};
export type GuideRule = {
  id: string; product: string; item: string; valueNum: number | null; valueText: string | null; unit: string | null;
  conditions: Record<string, string>; effectiveFrom: string; effectiveTo: string | null; sourceUrl: string; sourcePublishedAt: string | null; note: string | null;
};
export type GuideRules = { rulesetVersionId: string; asOfDate: string; current: GuideRule[]; upcoming: GuideRule[]; pendingRuleDrafts: number };

// ---------------------------------------------------------------- 관리자

export type RuleStatus = "draft" | "approved" | "rejected" | "retired";
export type AdminRule = {
  id: string; product: string; item: string; valueNum: number | null; valueText: string | null; unit: string | null;
  conditions: Record<string, string>; effectiveFrom: string; effectiveTo: string | null; sourceUrl: string;
  sourcePublishedAt: string | null; version: number; status: RuleStatus; note: string | null;
};
export type AdminRuleRow = {
  rule: AdminRule; origin: "SEED" | "LLM" | "API" | "MANUAL"; evidenceQuote: string | null; reviewNote: string | null;
  reviewedBy: string | null; reviewedAt: string | null; supersedesId: string | null; snapshotId: number | null; createdAt: string;
};
export type AdminRuleDetail = { row: AdminRuleRow; currentApproved: AdminRule[]; snapshotExcerpt: string | null; snapshotDiff: string | null };
export type LoanSource = {
  id: string; name: string; tier: number; kind: "API" | "PAGE" | "NEWS"; url: string; intervalHours: number; parser: string;
  expectMarker: string | null; enabled: boolean; termsNote: string | null; robotsAllowed: boolean | null; robotsCheckedAt: string | null;
  lastAttemptAt: string | null; lastSuccessAt: string | null; lastChangedAt: string | null; lastError: string | null; consecutiveFailures: number;
};
export type LoanAlert = { id: number; kind: string; sourceId: string | null; message: string; createdAt: string; notifiedAt: string | null; resolvedAt: string | null };
export type LoanAdminOverview = {
  rulesetVersionId: string; drafts: number; approved: number; openAlerts: number; scheduledCollect: boolean; llmEnabled: boolean;
  llmModel: string; webhookEnabled: boolean; sources: LoanSource[]; alerts: LoanAlert[];
};
export type PreviewCell = { scenario: string; status: ScenarioStatus; limitKrw: number | null; ratePercent: number | null };
export type PreviewPersona = { key: string; label: string; before: PreviewCell[]; after: PreviewCell[]; changed: string[] };
export type LoanPreview = { baseVersionId: string; draftCount: number; personas: PreviewPersona[] };
export type CollectOutcome = { sourceId: string; status: string; changed: boolean; newDrafts: number; rejected: number; message: string };

// ---------------------------------------------------------------- 표시 도우미

export const STATUS_LABEL: Record<ScenarioStatus, string> = {
  ELIGIBLE: "조건 충족",
  NOT_ELIGIBLE: "조건 안 맞음",
  NEEDS_CHECK: "확인 필요",
};

export const PRODUCT_LABEL: Record<string, string> = {
  COMMON: "공통",
  BANK: "은행 주담대",
  DIDIMDOL: "디딤돌",
  BOGEUMJARI: "보금자리론",
  NEWBORN_DIDIMDOL: "신생아 특례",
  DIDIMDOL_BOGEUMJARI: "디딤돌+보금자리",
};

export const ITEM_LABEL: Record<string, string> = {
  REGULATED_AREA: "규제지역 지정", LTV_MAX: "LTV 상한", DTI_MAX: "DTI 상한", DSR_MAX: "DSR 상한", STRESS_RATE_ADD: "스트레스 가산금리",
  PRICE_CAP: "집값 구간별 한도", PRODUCT_MAX: "상품 최대 한도", INCOME_MAX: "소득 상한", NEWLYWED_SINGLE_INCOME_MAX: "신혼 1인 소득 상한",
  EACH_INCOME_MAX: "1인당 소득 상한", HOUSE_PRICE_MAX: "집값 상한", AREA_MAX: "전용면적 상한", NET_ASSET_MAX: "순자산 상한",
  HOME_STATUS_ALLOWED: "주택 보유 조건", HOUSEHOLD_HEAD_REQUIRED: "세대주 요건", NEWBORN_REQUIRED: "출산 요건", RATE_BASE: "기본 금리",
  RATE_ADD: "가산 금리", RATE_PREFERENCE_MAX: "우대 금리 최대", RATE_FLOOR: "최저 금리", BANK_RATE: "은행 공시 금리",
  MATURITY_ALLOWED: "허용 만기", MATURITY_AGE_MAX: "만기별 나이 상한", MATURITY_MAX: "최장 만기", REPAYMENT_ALLOWED: "허용 상환 방식",
  GRADUATED_AGE_MAX: "체증식 나이 상한", PAYMENT_BASIS: "상환액 산정 기준", DSR_INCOME_BASIS: "DSR 소득 기준",
  SENIOR_LIEN_RATIO: "선순위 반영 비율", SMALL_DEPOSIT_DEDUCTION: "소액임차보증금 공제", ROUNDING_UNIT: "한도 절사 단위",
  ACQ_TAX_RATE: "취득세율", EDU_TAX_RATIO: "지방교육세 비율", RURAL_TAX_RATE: "농어촌특별세율", ACQ_TAX_RELIEF_MAX: "취득세 감면 한도",
  BROKER_FEE_RATE: "중개보수 요율", BROKER_FEE_CAP: "중개보수 한도",
};

export const REGION_CLASS_LABEL: Record<string, string> = {
  REGULATED: "규제지역",
  CAPITAL: "수도권(규제지역 아님)",
  NON_CAPITAL: "지방",
};

export const REPAYMENT_LABEL: Record<Repayment, string> = {
  EQUAL_PAYMENT: "원리금균등",
  EQUAL_PRINCIPAL: "원금균등",
  GRADUATED: "체증식",
};

/** 원 → "3억 2,500만원". 만원 아래는 버린다(표시용). */
export function won(krw: number | null | undefined): string {
  if (krw === null || krw === undefined) return "-";
  const sign = krw < 0 ? "-" : "";
  const abs = Math.abs(krw);
  const eok = Math.floor(abs / 100_000_000);
  const man = Math.floor((abs % 100_000_000) / 10_000);
  if (eok === 0 && man === 0) return abs === 0 ? "0원" : `${sign}${abs.toLocaleString("ko-KR")}원`;
  return `${sign}${eok ? `${eok}억` : ""}${eok && man ? " " : ""}${man ? `${man.toLocaleString("ko-KR")}만` : ""}원`;
}

/** 월 상환액처럼 만원 아래도 의미 있는 금액. "143만 2,246원" */
export function wonExact(krw: number | null | undefined): string {
  if (krw === null || krw === undefined) return "-";
  const man = Math.floor(krw / 10_000);
  const rest = krw % 10_000;
  if (man === 0) return `${rest.toLocaleString("ko-KR")}원`;
  return `${man.toLocaleString("ko-KR")}만${rest ? ` ${rest.toLocaleString("ko-KR")}` : ""}원`;
}

export function percent(value: number | null | undefined, digits = 2): string {
  if (value === null || value === undefined) return "-";
  return `${Number(value).toFixed(digits).replace(/\.?0+$/, "")}%`;
}

/** 억·만 입력 → 원. 비었으면 null */
export function fromEokMan(eok: string, man: string): number | null {
  const e = eok.trim() === "" ? 0 : Number(eok);
  const m = man.trim() === "" ? 0 : Number(man);
  if (!Number.isFinite(e) || !Number.isFinite(m) || e < 0 || m < 0) return null;
  if (eok.trim() === "" && man.trim() === "") return null;
  return Math.round(e * 100_000_000 + m * 10_000);
}

export function toEokMan(krw: number): { eok: string; man: string } {
  const eok = Math.floor(krw / 100_000_000);
  const man = Math.round((krw % 100_000_000) / 10_000);
  return { eok: eok ? String(eok) : "", man: man ? String(man) : "" };
}

export function conditionText(conditions: Record<string, string>): string {
  const entries = Object.entries(conditions);
  if (!entries.length) return "모든 경우";
  return entries.map(([key, value]) => `${CONDITION_LABEL[key] ?? key}=${value}`).join(" · ");
}

export const CONDITION_LABEL: Record<string, string> = {
  region_class: "지역", region_code: "시군구", home: "주택 보유", first_time: "생애최초", newlywed: "신혼", newborn_2y: "2년 내 출산",
  dual_income: "맞벌이", children_min: "자녀 수 이상", income_min_excl: "소득 초과", income_max: "소득 이하", price_min_excl: "집값 초과",
  price_max: "집값 이하", area_min_excl: "면적 초과", area_max: "면적 이하", maturity: "만기", bank: "은행", rate_type: "금리 방식", channel: "신청 경로",
};

const VALUE_PLAIN: Record<string, string> = {
  NONE: "무주택", ONE: "1주택", MULTI: "2주택 이상", REGULATED: "규제지역", CAPITAL: "수도권", NON_CAPITAL: "지방",
  KB: "국민은행", SHINHAN: "신한은행", HANA: "하나은행", WOORI: "우리은행", NH: "농협은행", VARIABLE: "변동금리", FIXED: "고정금리",
};
const FLAG_PLAIN: Record<string, [string, string]> = {
  first_time: ["생애최초", "생애최초 아님"], newlywed: ["신혼", "신혼 아님"], newborn_2y: ["2년 내 출산", "2년 내 출산 아님"], dual_income: ["맞벌이", "외벌이"],
};

/** 가이드용 쉬운 말 조건. "무주택 · 규제지역 · 소득 9,000만원 이하" */
export function conditionPlain(conditions: Record<string, string>): string {
  const parts: string[] = [];
  for (const [key, raw] of Object.entries(conditions)) {
    const values = raw.split(",");
    if (FLAG_PLAIN[key]) { parts.push(raw === "true" ? FLAG_PLAIN[key][0] : FLAG_PLAIN[key][1]); continue; }
    const money = (v: string) => won(Number(v));
    switch (key) {
      case "income_max": parts.push(`소득 ${money(raw)} 이하`); break;
      case "income_min_excl": parts.push(`소득 ${money(raw)} 초과`); break;
      case "price_max": parts.push(`집값 ${money(raw)} 이하`); break;
      case "price_min_excl": parts.push(`집값 ${money(raw)} 초과`); break;
      case "area_max": parts.push(`전용 ${raw}㎡ 이하`); break;
      case "area_min_excl": parts.push(`전용 ${raw}㎡ 초과`); break;
      case "children_min": parts.push(`자녀 ${raw}명 이상`); break;
      case "maturity": parts.push(`만기 ${raw}년`); break;
      case "region_code": parts.push(values.length > 3 ? `지정 시군구 ${values.length}곳` : values.map(regionName).join("·")); break;
      default: parts.push(values.map((v) => VALUE_PLAIN[v] ?? v).join("·"));
    }
  }
  return parts.length ? parts.join(" · ") : "모든 경우";
}

// ---------------------------------------------------------------- 지역

export type RegionGroup = { label: string; options: Array<{ code: string; name: string }> };

const list = (pairs: string) => pairs.trim().split(/\s+/).map((pair) => { const [code, name] = pair.split(":"); return { code, name: name.replace(/_/g, " ") }; });

export const REGION_GROUPS: RegionGroup[] = [
  { label: "서울특별시", options: list(`11110:종로구 11140:중구 11170:용산구 11200:성동구 11215:광진구 11230:동대문구 11260:중랑구 11290:성북구 11305:강북구
    11320:도봉구 11350:노원구 11380:은평구 11410:서대문구 11440:마포구 11470:양천구 11500:강서구 11530:구로구 11545:금천구 11560:영등포구
    11590:동작구 11620:관악구 11650:서초구 11680:강남구 11710:송파구 11740:강동구`) },
  { label: "경기도", options: list(`41111:수원시_장안구 41113:수원시_권선구 41115:수원시_팔달구 41117:수원시_영통구 41131:성남시_수정구 41133:성남시_중원구
    41135:성남시_분당구 41150:의정부시 41171:안양시_만안구 41173:안양시_동안구 41192:부천시_원미구 41194:부천시_소사구 41196:부천시_오정구
    41210:광명시 41220:평택시 41250:동두천시 41271:안산시_상록구 41273:안산시_단원구 41281:고양시_덕양구 41285:고양시_일산동구
    41287:고양시_일산서구 41290:과천시 41310:구리시 41360:남양주시 41370:오산시 41390:시흥시 41410:군포시 41430:의왕시 41450:하남시
    41461:용인시_처인구 41463:용인시_기흥구 41465:용인시_수지구 41480:파주시 41500:이천시 41550:안성시 41570:김포시 41590:화성시
    41610:광주시 41630:양주시 41650:포천시 41670:여주시 41800:연천군 41820:가평군 41830:양평군`) },
  { label: "인천광역시", options: list(`28110:중구 28140:동구 28177:미추홀구 28185:연수구 28200:남동구 28237:부평구 28245:계양구 28260:서구 28710:강화군 28720:옹진군`) },
  { label: "그 밖의 지역", options: list(`26000:부산광역시 27000:대구광역시 29000:광주광역시 30000:대전광역시 31000:울산광역시 36110:세종특별자치시
    51000:강원특별자치도 43000:충청북도 44000:충청남도 52000:전북특별자치도 46000:전라남도 47000:경상북도 48000:경상남도 50000:제주특별자치도`) },
];

export function regionName(code: string): string {
  for (const group of REGION_GROUPS) {
    const found = group.options.find((option) => option.code === code);
    if (found) return group.label === "그 밖의 지역" ? found.name : `${group.label} ${found.name}`;
  }
  return code;
}

// ---------------------------------------------------------------- 용어 풀이

export const TERMS: Record<string, { title: string; body: string }> = {
  LTV: { title: "LTV (담보인정비율)", body: "집값 가운데 대출로 빌릴 수 있는 비율이에요. 4억 집에 LTV 70%면 담보 기준 최대 2억 8천만원이에요." },
  DTI: { title: "DTI (총부채상환비율)", body: "1년 소득 가운데 이번 주택대출 원리금과 다른 대출 이자로 나가는 돈의 비율이에요. 정책대출(디딤돌·보금자리론)은 DTI로 봐요." },
  DSR: { title: "DSR (총부채원리금상환비율)", body: "1년 소득 가운데 모든 대출의 원금과 이자로 나가는 돈의 비율이에요. 은행 주택담보대출은 DSR 40%를 넘을 수 없어요." },
  STRESS: { title: "스트레스 금리", body: "나중에 금리가 오를 수 있다고 보고, DSR을 계산할 때만 실제 금리에 더하는 가상의 금리예요. 실제로 내는 이자가 늘지는 않아요." },
  PRICE_CAP: { title: "집값 구간별 한도", body: "수도권·규제지역에서 집값 구간마다 정해 둔 주택담보대출 최대 금액이에요(예: 15억 이하 6억)." },
  EQUAL_PAYMENT: { title: "원리금균등", body: "매달 갚는 돈(원금+이자)이 처음부터 끝까지 같아요." },
  EQUAL_PRINCIPAL: { title: "원금균등", body: "매달 같은 원금을 갚고 이자는 남은 돈에 붙어요. 처음에 많이 내고 점점 줄어요." },
  GRADUATED: { title: "체증식", body: "처음엔 적게 내고 점점 늘려 가는 방식이에요. 공사가 계산식을 공개하지 않아 여기서는 원리금균등으로 바꿔 계산해요." },
  FIRST_TIME: { title: "생애최초", body: "본인과 배우자 모두 지금까지 집을 가져 본 적이 없는 경우예요." },
  NET_ASSETS: { title: "순자산", body: "가진 재산(예금, 부동산, 자동차 등)에서 빚을 뺀 금액이에요. 디딤돌 대출은 상한이 있어요." },
};
