package com.housinglab.api.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 규정 테이블(loan_rules)의 한 행. 값은 숫자(valueNum) 또는 정해진 형식의 문자열(valueText) 하나다.
 * 계산 엔진은 approved 상태이고 시행 기간 안에 있는 규정만 쓴다.
 */
public record LoanRule(
    UUID id,
    Product product,
    Item item,
    BigDecimal valueNum,
    String valueText,
    String unit,
    Map<String, String> conditions,
    LocalDate effectiveFrom,
    LocalDate effectiveTo,
    String sourceUrl,
    LocalDate sourcePublishedAt,
    int version,
    String status,
    String note) {

  public enum Product { COMMON, BANK, DIDIMDOL, BOGEUMJARI, NEWBORN_DIDIMDOL }

  /** 같은 항목에 규정이 여러 개 걸렸을 때 고르는 방법. */
  public enum Aggregation {
    /** 가장 유리한 값(예: 생애최초·서민실수요 중 높은 LTV). */
    MAX,
    /** 조건이 가장 구체적인 규정. 같은 구체성에서 값이 다르면 충돌로 본다. */
    MOST_SPECIFIC
  }

  /** 허용하는 항목 목록. 값 범위는 승인·LLM 추출 검증에 쓴다. */
  public enum Item {
    REGULATED_AREA(Aggregation.MOST_SPECIFIC, "0", "1"),
    LTV_MAX(Aggregation.MAX, "0", "100"),
    DTI_MAX(Aggregation.MOST_SPECIFIC, "0", "100"),
    DSR_MAX(Aggregation.MOST_SPECIFIC, "0", "100"),
    STRESS_RATE_ADD(Aggregation.MOST_SPECIFIC, "0", "10"),
    PRICE_CAP(Aggregation.MOST_SPECIFIC, "0", "10000000000"),
    PRODUCT_MAX(Aggregation.MAX, "0", "10000000000"),
    INCOME_MAX(Aggregation.MAX, "0", "1000000000"),
    NEWLYWED_SINGLE_INCOME_MAX(Aggregation.MAX, "0", "1000000000"),
    EACH_INCOME_MAX(Aggregation.MOST_SPECIFIC, "0", "1000000000"),
    HOUSE_PRICE_MAX(Aggregation.MAX, "0", "10000000000"),
    AREA_MAX(Aggregation.MAX, "0", "1000"),
    NET_ASSET_MAX(Aggregation.MAX, "0", "10000000000"),
    HOME_STATUS_ALLOWED(Aggregation.MOST_SPECIFIC, null, null),
    HOUSEHOLD_HEAD_REQUIRED(Aggregation.MOST_SPECIFIC, "0", "1"),
    NEWBORN_REQUIRED(Aggregation.MOST_SPECIFIC, "0", "1"),
    RATE_BASE(Aggregation.MOST_SPECIFIC, "0", "30"),
    RATE_ADD(Aggregation.MOST_SPECIFIC, "-5", "5"),
    RATE_PREFERENCE_MAX(Aggregation.MOST_SPECIFIC, "0", "5"),
    RATE_FLOOR(Aggregation.MOST_SPECIFIC, "0", "30"),
    BANK_RATE(Aggregation.MOST_SPECIFIC, "0", "30"),
    MATURITY_ALLOWED(Aggregation.MOST_SPECIFIC, null, null),
    MATURITY_AGE_MAX(Aggregation.MAX, "0", "120"),
    MATURITY_MAX(Aggregation.MOST_SPECIFIC, "1", "50"),
    REPAYMENT_ALLOWED(Aggregation.MOST_SPECIFIC, null, null),
    GRADUATED_AGE_MAX(Aggregation.MOST_SPECIFIC, "0", "120"),
    PAYMENT_BASIS(Aggregation.MOST_SPECIFIC, null, null),
    DSR_INCOME_BASIS(Aggregation.MOST_SPECIFIC, null, null),
    SENIOR_LIEN_RATIO(Aggregation.MOST_SPECIFIC, "1", "2"),
    SMALL_DEPOSIT_DEDUCTION(Aggregation.MOST_SPECIFIC, "0", "1000000000"),
    ROUNDING_UNIT(Aggregation.MOST_SPECIFIC, "1", "100000000"),
    ACQ_TAX_RATE(Aggregation.MOST_SPECIFIC, "0", "20"),
    EDU_TAX_RATIO(Aggregation.MOST_SPECIFIC, "0", "1"),
    RURAL_TAX_RATE(Aggregation.MOST_SPECIFIC, "0", "5"),
    ACQ_TAX_RELIEF_MAX(Aggregation.MAX, "0", "100000000"),
    BROKER_FEE_RATE(Aggregation.MOST_SPECIFIC, "0", "5"),
    BROKER_FEE_CAP(Aggregation.MOST_SPECIFIC, "0", "100000000");

    private final Aggregation aggregation;
    private final BigDecimal min;
    private final BigDecimal max;

    Item(Aggregation aggregation, String min, String max) {
      this.aggregation = aggregation;
      this.min = min == null ? null : new BigDecimal(min);
      this.max = max == null ? null : new BigDecimal(max);
    }

    public Aggregation aggregation() { return aggregation; }

    /** 숫자 값이 허용 범위 안인지. 문자열 항목은 항상 true. */
    public boolean accepts(BigDecimal value) {
      if (min == null || value == null) return true;
      return value.compareTo(min) >= 0 && value.compareTo(max) <= 0;
    }
  }

  /** 조건 키. 코드가 아는 키만 받는다(문자열 수식은 실행하지 않는다). */
  public static final Set<String> CONDITION_KEYS = Set.of(
      "region_code", "region_class", "home", "first_time", "newlywed", "newborn_2y", "dual_income",
      "children_min", "income_min_excl", "income_max", "price_min_excl", "price_max",
      "area_min_excl", "area_max", "maturity", "bank", "rate_type", "channel");

  public int specificity() { return conditions.size(); }

  public boolean effectiveOn(LocalDate date) {
    return !effectiveFrom.isAfter(date) && (effectiveTo == null || !effectiveTo.isBefore(date));
  }
}
