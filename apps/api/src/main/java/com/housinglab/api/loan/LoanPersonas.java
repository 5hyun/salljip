package com.housinglab.api.loan;

import static com.housinglab.api.loan.LoanModels.*;

import com.housinglab.api.loan.RepaymentSchedule.Repayment;
import java.math.BigDecimal;
import java.util.List;

/** 규정 승인 전 영향 미리보기에 쓰는 가상의 표준 가구. 실제 사용자 입력이 아니다. */
public final class LoanPersonas {
  private LoanPersonas() {}

  public record Persona(String key, String label, EstimateRequest request) {}

  static EstimateRequest req(long price, String region, double area, long cash, long applicant, Long spouse, int age, HomeStatus home,
      boolean firstTime, boolean newlywed, boolean newborn, int children, int maturity) {
    return new EstimateRequest(new House(price, region, area, null, null), cash, new Income(applicant, spouse, age),
        new Household(home, firstTime, newlywed, children, newborn, true, 200_000_000L), List.of(), maturity, Repayment.EQUAL_PAYMENT,
        new BigDecimal("4.0"), null, null, false);
  }

  public static final List<Persona> ALL = List.of(
      new Persona("SEOUL_SINGLE", "서울 노원 4억 · 1인 연 5천", req(400_000_000L, "11350", 59.9, 150_000_000L, 50_000_000L, null, 35,
          HomeStatus.NONE, false, false, false, 0, 30)),
      new Persona("SEOUL_FIRST_COUPLE", "서울 노원 5억 · 생애최초 부부 연 8천", req(500_000_000L, "11350", 59.9, 150_000_000L, 40_000_000L,
          40_000_000L, 33, HomeStatus.NONE, true, true, false, 0, 30)),
      new Persona("SEOUL_NEWBORN", "서울 9억 · 신생아 가구 연 1.2억", req(900_000_000L, "11440", 84.9, 350_000_000L, 70_000_000L,
          50_000_000L, 34, HomeStatus.NONE, false, true, true, 1, 30)),
      new Persona("INCHEON_SINGLE", "인천 부평 5억 · 1인 연 5천", req(500_000_000L, "28237", 74.0, 150_000_000L, 50_000_000L, null, 38,
          HomeStatus.NONE, false, false, false, 0, 30)),
      new Persona("BUSAN_FIRST", "부산 해운대 5억 · 생애최초 연 5천", req(500_000_000L, "26350", 84.0, 150_000_000L, 50_000_000L, null, 36,
          HomeStatus.NONE, true, false, false, 0, 30)),
      new Persona("SEOUL_HIGH_PRICE", "서울 18억 · 고소득 1주택 처분조건", req(1_800_000_000L, "11680", 84.9, 1_000_000_000L, 200_000_000L,
          null, 45, HomeStatus.ONE, false, false, false, 2, 30)));
}
