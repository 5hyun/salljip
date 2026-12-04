export type SearchForm = { regionCode:string; date:string; equityKrw:number; loanKrw:number; areaMin:number; areaMax:number; acquisitionCostKrw:number };
export type PropertyType = "APT"|"ROW"|"MULTI"|"RH"|"OFFI";
export const PROPERTY_TYPE_LABEL:Record<PropertyType,string> = { APT:"아파트", ROW:"연립", MULTI:"다세대", RH:"빌라", OFFI:"오피스텔" };
export type Candidate = { building:{ id:string; regionCode:string; name:string; address:string; longitude:number; latitude:number; households:number; builtYear:number; propertyType?:PropertyType }; observedTradeCount:number; historicalPriceRange:{min:number;median:number;max:number}; currentComparablePriceRange:{min:number;median:number;max:number}|null; matchedAreaMin:number; matchedAreaMax:number; lastTradeDate:string; confidence:"HIGH"|"LOW"; exclusions:string[]; changeRatePercent:number|null };
export type HistoricalResponse = { results:Candidate[]; assumptions:Record<string,unknown>; dataAsOf:string; sources:Array<Record<string,string>>; warnings:string[]; nextCursor:string|null; calculationVersion:string; distribution:{total:number;increased:number;decreased:number;medianChangePercent:number;buckets?:Array<{fromPercent:number|null;toPercent:number|null;count:number}>;noComparison?:number;comparedCount?:number} };
export type SimulationResponse = { id:string; homeNetWorthKrw:number; rentAndInvestNetWorthKrw:number; differenceKrw:number; remainingLoanKrw:number; totalInterestKrw:number; totalHousingCostKrw:number; monthlyCashFlows:Array<{month:number;homePayment:number;loanInterest:number;loanPrincipal:number;rentPayment:number;investmentBalance:number}>; assumptions:Record<string,unknown>; engineVersion:string; calculatedAt:string; warnings:string[] };
export type AssetResult = { assetKey:string; displayName:string; initialKrw:number; finalKrw:number; returnPercent:number; basis:string; sourceStatus:string };
export type AssetComparison = { assets:AssetResult[]; dataAsOf:string; warnings:string[] };
export type MarketIndicator = { code:string; name:string; value:number; unit:string; period:string; releasedAt:string; source:string; official:boolean };
export type Explanation = { headline:string; summary:string; evidence:Array<{label:string;value:string;interpretation:string}>; caveats:string[]; explanationVersion:string };

export type TransactionType = "SALE" | "JEONSE" | "MONTHLY";
export type MapMode = "CURRENT" | "PAST";
export type MapStyleId = "NORMAL" | "TERRAIN" | "HYBRID";
export type Building = Candidate["building"];
export type Trade = {
  id:string;
  buildingId:string;
  contractDate:string;
  areaM2:number;
  priceKrw:number;
  monthlyRentKrw:number;
  floor:number;
  transactionType:TransactionType;
  canceled:boolean;
  sourceId:string;
};
export type MapListing = {
  building:Building;
  latestTrade:Trade|null;
  previousTrade:Trade|null;
  observedTradeCount:number;
  dataAsOf:string;
  sourceStatus:string;
};
export type MapFilters = {
  regionCode:string;
  transactionType:TransactionType;
  priceMin:number;
  priceMax:number;
  areaMin:number;
  areaMax:number;
};
export type MapMarkerItem = {
  id:string;
  name:string;
  longitude:number;
  latitude:number;
  primaryPrice:number|null;
  monthlyRentKrw:number;
  /** 핀에 "59㎡ 7.75억"처럼 가격 앞에 붙는 면적 글자(단위 설정 반영) */
  areaLabel?:string|null;
  changeRatePercent:number|null;
  eligible:boolean;
  confidence:"HIGH"|"LOW";
};
export type MapViewport = {
  bbox:string;
  zoom:number;
  center:[number,number];
};

export type UsageProvider = {
  id:string;
  label:string;
  consoleUrl:string;
  dailyLimit:number;
};

export type DailyUsage = {
  source:string;
  provider:string;
  date:string;
  calls:number;
  errors:number;
};

export type SyncAttempt = {
  attemptedAt:string;
  manual:boolean;
  success:boolean;
  message:string|null;
};

export type UsageReport = {
  source:string;
  providers:UsageProvider[];
  sync:{
    sender:boolean;
    target:string|null;
    schedule:string|null;
    lastAttempt:SyncAttempt|null;
    received:{source:string;receivedAt:string;rowCount:number}[];
  };
  days:DailyUsage[];
};
// 초등학교와 통학구역. 점수·순위 같은 평가 값은 없다. 통학구역은 공개 학구도 기준이라 실제 배정과 다를 수 있다.
export type SchoolPin = { id:string; name:string; level:"ELEMENTARY"|"MIDDLE"|"HIGH"; foundingType:string|null; address:string|null; lat:number; lng:number; innovation?:boolean };
export type SchoolsResponse = { schools:SchoolPin[]; zoomInRequired:boolean; limited:boolean; dataAsOf:string|null; source:string };
export type AssignedSchool = { school:SchoolPin; zoneName:string; sharedZone:boolean; distanceMeters:number };
export type BuildingSchoolsResponse = { buildingId:string; zoneFound:boolean; nearBoundary:boolean; schools:AssignedSchool[]; dataAsOf:string|null; source:string };
export type ZoneBuilding = { building:Building; sharedZone:boolean };
export type SchoolBuildingsResponse = { school:SchoolPin; zoneFound:boolean; buildings:ZoneBuilding[]; dataAsOf:string|null; source:string };
export type RegionPrice = { region:string; label:string; month:string; medianKrw:number|null; meanKrw:number|null; previousMonth:string|null; previousMedianKrw:number|null; previousMeanKrw:number|null; source:string; sourceUrl:string; note:string };
export type RegionPriceResponse = { available:boolean; price:RegionPrice|null; message:string|null };
