package com.housinglab.api.loan;

import com.housinglab.api.loan.RepaymentSchedule.Repayment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class LoanModels {
  private LoanModels() {}

  /** NONE: 무주택, ONE: 1주택(처분 조건), MULTI: 집이 있는데 한 채 더 사는 경우. */
  public enum HomeStatus { NONE, ONE, MULTI }

  public enum LoanKind { MORTGAGE, OTHER }

  public record House(
      @Positive long priceKrw,
      @NotBlank @Size(min = 5, max = 5) String regionCode,
      @DecimalMin("1.0") @DecimalMax("1000.0") Double exclusiveAreaM2,
      @Size(max = 100) String name,
      @Size(max = 40) String buildingId) {}

  /** 연봉(세전). 배우자 연봉이 null 이면 혼자 신청. */
  public record Income(
      @PositiveOrZero long applicantKrw,
      @PositiveOrZero Long spouseKrw,
      @Min(19) @Max(100) Integer applicantAge) {}

  public record Household(
      @NotNull HomeStatus home,
      Boolean firstTime,
      Boolean newlywed,
      @Min(0) @Max(20) Integer children,
      Boolean newborn2y,
      Boolean householdHead,
      @PositiveOrZero Long netAssetsKrw) {
    /** 빠진 예/아니오 항목은 "아니오"로 본다(householdHead·netAssetsKrw는 빠지면 '확인 필요'). */
    public Household {
      firstTime = Boolean.TRUE.equals(firstTime);
      newlywed = Boolean.TRUE.equals(newlywed);
      children = children == null ? 0 : children;
      newborn2y = Boolean.TRUE.equals(newborn2y);
    }
  }

  public record ExistingLoan(
      @NotNull LoanKind kind,
      @PositiveOrZero long monthlyPaymentKrw,
      @PositiveOrZero long balanceKrw,
      @DecimalMin("0.0") @DecimalMax("30.0") BigDecimal annualRatePercent) {}

  public record EstimateRequest(
      @Valid @NotNull House house,
      @PositiveOrZero long cashKrw,
      @Valid @NotNull Income income,
      @Valid @NotNull Household household,
      @Size(max = 10) List<@Valid ExistingLoan> existingLoans,
      @Min(5) @Max(50) int maturityYears,
      @NotNull Repayment repayment,
      @DecimalMin("0.0") @DecimalMax("30.0") BigDecimal bankRateAssumptionPercent,
      LocalDate asOfDate,
      @Size(max = 40) String rulesetVersionId,
      Boolean save) {
    public EstimateRequest {
      save = Boolean.TRUE.equals(save);
      existingLoans = existingLoans == null ? List.of() : existingLoans;
    }
  }

  public record RuleRef(String id, String product, String item, String sourceUrl, LocalDate sourcePublishedAt) {}

  public record Check(String code, String result, String message) {}

  public record Component(String item, String label, Long amountKrw, String detail) {}

  public record Limit(Long amountKrw, List<String> binding, List<Component> components) {}

  public record Rate(BigDecimal minPercent, BigDecimal maxPercent, BigDecimal appliedPercent, String basis) {}

  public record YearRow(int year, long principalKrw, long interestKrw, long balanceKrw) {}

  public record Payment(String repayment, int months, long firstMonthKrw, long lastMonthKrw, long totalInterestKrw, List<YearRow> years) {}

  public record Part(String product, long amountKrw, BigDecimal ratePercent) {}

  public record Scenario(
      String key, String title, String status, List<Check> checks, Limit limit, Rate rate, Payment payment,
      Long loanKrw, Long requiredCashKrw, Long cashGapKrw, List<Part> parts, List<String> notes, List<RuleRef> rules) {}

  public record Costs(
      long acquisitionTaxKrw, long educationTaxKrw, long ruralTaxKrw, long reliefKrw, long brokerFeeKrw,
      long totalKrw, List<String> notes, List<RuleRef> rules) {}

  public record EstimateResponse(
      String rulesetVersionId, String rulesetHash, LocalDate asOfDate, String engineVersion,
      String regionClass, Costs costs, long needKrw, List<Scenario> scenarios,
      List<String> disclaimers, int pendingRuleDrafts, String runId) {}
}
