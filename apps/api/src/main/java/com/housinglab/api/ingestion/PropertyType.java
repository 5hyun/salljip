package com.housinglab.api.ingestion;

/** 국토교통부 실거래가 API 중 이 프로젝트가 수집하는 종류(매매 3종 + 아파트 전월세). */
public enum PropertyType {
  APT("MOLIT_APT_TRADE", "RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev", "aptNm", false),
  RH("MOLIT_RH_TRADE", "RTMSDataSvcRHTrade2/getRTMSDataSvcRHTrade2", "mhouseNm", false),
  OFFI("MOLIT_OFFI_TRADE", "RTMSDataSvcOffiTrade/getRTMSDataSvcOffiTrade", "offiNm", false),
  /** 아파트 전월세. 공공데이터포털에서 따로 활용신청해야 키가 통한다. */
  APT_RENT("MOLIT_APT_RENT", "RTMSDataSvcAptRent/getRTMSDataSvcAptRent", "aptNm", true);

  private final String datasetId;
  private final String path;
  private final String nameField;
  private final boolean rent;

  PropertyType(String datasetId, String path, String nameField, boolean rent) {
    this.datasetId = datasetId;
    this.path = path;
    this.nameField = nameField;
    this.rent = rent;
  }

  public boolean rent() { return rent; }

  /** 같은 건물로 묶을 때 쓰는 유형(전월세는 아파트와 같은 단지로 묶는다). */
  public PropertyType buildingType() { return this == APT_RENT ? APT : this; }

  public String datasetId() { return datasetId; }
  public String path() { return path; }
  public String nameField() { return nameField; }
}
