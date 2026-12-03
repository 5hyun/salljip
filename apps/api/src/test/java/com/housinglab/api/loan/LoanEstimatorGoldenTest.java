package com.housinglab.api.loan;

import static com.housinglab.api.loan.LoanModels.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.housinglab.api.loan.RepaymentSchedule.Repayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 골든 테스트. 규정은 실제 시드 CSV(db/seed/loan_rules_seed.csv)를 "승인됨"으로 읽어 쓴다.
 * 기대값의 한도 숫자는 엔진과 별도로 파이썬(Decimal 40자리)으로 계산한 값이다.
 */
class LoanEstimatorGoldenTest {
  static final LocalDate AS_OF = LocalDate.parse("2026-11-24");
  static final RuleSet SEED = new RuleSet("seed", "test", LoanRuleCsv.readSeed("approved"));
  static final String NOWON = "11350";      // 서울 노원구(규제지역)
  static final String INCHEON = "28237";    // 인천 부평구(수도권 비규제)
  static final String BUSAN = "26350";      // 부산 해운대구(지방)

  // ---------------------------------------------------------------- 입력 빌더

  static final class Req {
    long price = 400_000_000L;
    String region = NOWON;
    Double area = 59.9;
    long cash = 150_000_000L;
    long applicant = 50_000_000L;
    Long spouse = null;
    Integer age = 35;
    HomeStatus home = HomeStatus.NONE;
    boolean firstTime, newlywed, newborn;
    int children;
    Boolean head = true;
    Long assets = 200_000_000L;
    List<ExistingLoan> loans = List.of();
    int maturity = 30;
    Repayment repayment = Repayment.EQUAL_PAYMENT;
    BigDecimal bankRate;
    LocalDate asOf = AS_OF;

    EstimateRequest build() {
      return new EstimateRequest(new House(price, region, area, "시험 단지", null), cash, new Income(applicant, spouse, age),
          new Household(home, firstTime, newlywed, children, newborn, head, assets), loans, maturity, repayment, bankRate, asOf, null, false);
    }

    EstimateResponse run() {
      return new LoanEstimator(SEED, asOf).estimate(build(), 0, null);
    }
  }

  static Scenario s(EstimateResponse r, String key) {
    return r.scenarios().stream().filter(x -> x.key().equals(key)).findFirst().orElseThrow();
  }

  static Component c(Scenario s, String item) {
    return s.limit().components().stream().filter(x -> x.item().equals(item)).findFirst().orElseThrow();
  }

  // ---------------------------------------------------------------- 기본 사례

  @Test
  void g01_singleNowon4eok_policyLoans() {
    var r = new Req().run();
    assertThat(r.regionClass()).isEqualTo("REGULATED");
    assertThat(r.costs().totalKrw()).isEqualTo(6_000_000L); // 취득세 1% 400만 + 교육세 40만 + 중개 0.4% 160만
    assertThat(r.needKrw()).isEqualTo(256_000_000L);

    var d = s(r, "DIDIMDOL");
    assertThat(d.status()).isEqualTo("ELIGIBLE");
    assertThat(c(d, "LTV").amountKrw()).isEqualTo(225_000_000L); // 4억×70% − 서울 소액임차보증금 5,500만
    assertThat(c(d, "DTI").amountKrw()).isEqualTo(536_529_790L); // 3,000만/년, 3.80%, 30년(파이썬 값)
    assertThat(d.limit().amountKrw()).isEqualTo(200_000_000L);
    assertThat(d.limit().binding()).containsExactly("PRODUCT_MAX");
    assertThat(d.rate().appliedPercent()).isEqualByComparingTo("3.80");
    assertThat(d.requiredCashKrw()).isEqualTo(206_000_000L);
    assertThat(d.cashGapKrw()).isEqualTo(-56_000_000L);

    var b = s(r, "BOGEUMJARI");
    assertThat(b.status()).isEqualTo("ELIGIBLE");
    assertThat(c(b, "LTV").amountKrw()).isEqualTo(280_000_000L); // 규제지역이지만 실수요자라 70%
    assertThat(c(b, "DTI").amountKrw()).isEqualTo(440_304_407L); // 5.3% + 규제 0.2%
    assertThat(b.limit().binding()).containsExactly("LTV");
    assertThat(b.loanKrw()).isEqualTo(256_000_000L); // 필요한 만큼만

    assertThat(s(r, "NEWBORN_DIDIMDOL").status()).isEqualTo("NOT_ELIGIBLE");
    assertThat(s(r, "BANK").status()).isEqualTo("NEEDS_CHECK"); // 공시 금리·가정 금리 없음
    assertThat(s(r, "BANK").limit().amountKrw()).isNull();
    var combined = s(r, "DIDIMDOL_BOGEUMJARI");
    assertThat(combined.status()).isEqualTo("NEEDS_CHECK"); // 선순위 반영 비율 미승인
    assertThat(combined.limit().amountKrw()).isNull();
  }

  @Test
  void g02_bankWithAssumedRate_ltvBinds() {
    var q = new Req();
    q.bankRate = new BigDecimal("4.0");
    var bank = s(q.run(), "BANK");
    assertThat(bank.status()).isEqualTo("ELIGIBLE");
    assertThat(c(bank, "LTV").amountKrw()).isEqualTo(240_000_000L); // 서민·실수요 60%
    assertThat(c(bank, "DSR").amountKrw()).isEqualTo(250_512_613L); // 4% + 스트레스 3% = 7%
    assertThat(c(bank, "PRICE_CAP").amountKrw()).isEqualTo(600_000_000L);
    assertThat(bank.limit().amountKrw()).isEqualTo(240_000_000L);
    assertThat(bank.limit().binding()).containsExactly("LTV");
    assertThat(bank.rate().appliedPercent()).isEqualByComparingTo("4.0");
  }

  @Test
  void g03_coupleFirstTime_bankDsrUsesBorrowerIncome() {
    var q = new Req();
    q.price = 500_000_000L;
    q.applicant = 40_000_000L;
    q.spouse = 40_000_000L;
    q.firstTime = true;
    q.bankRate = new BigDecimal("4.0");
    var r = q.run();
    var bank = s(r, "BANK");
    assertThat(c(bank, "LTV").amountKrw()).isEqualTo(350_000_000L); // 생애최초 70%
    assertThat(c(bank, "DSR").amountKrw()).isEqualTo(200_410_090L); // 본인 4천만 기준
    assertThat(bank.limit().amountKrw()).isEqualTo(200_000_000L);
    assertThat(bank.limit().binding()).containsExactly("DSR");
    assertThat(s(r, "DIDIMDOL").status()).isEqualTo("NOT_ELIGIBLE"); // 부부 8천 > 생애최초 7천
    assertThat(s(r, "BOGEUMJARI").status()).isEqualTo("NOT_ELIGIBLE"); // 8천 > 7천
  }

  // ---------------------------------------------------------------- 집값 경계

  @Test
  void g04_bogeumjariHousePrice6eokBoundary() {
    var q = new Req();
    q.price = 600_000_000L;
    assertThat(s(q.run(), "BOGEUMJARI").status()).isEqualTo("ELIGIBLE");
    q.price = 600_000_001L;
    var b = s(q.run(), "BOGEUMJARI");
    assertThat(b.status()).isEqualTo("NOT_ELIGIBLE");
    assertThat(b.checks()).anySatisfy(ch -> assertThat(ch.code()).isEqualTo("HOUSE_PRICE"));
  }

  @Test
  void g05_newbornHousePrice9eokBoundary() {
    var q = new Req();
    q.newborn = true;
    q.price = 900_000_000L;
    assertThat(s(q.run(), "NEWBORN_DIDIMDOL").status()).isEqualTo("ELIGIBLE");
    q.price = 900_000_001L;
    assertThat(s(q.run(), "NEWBORN_DIDIMDOL").status()).isEqualTo("NOT_ELIGIBLE");
  }

  @Test
  void g06_bankPriceCap15eokBoundary() {
    var q = new Req();
    q.applicant = 300_000_000L;
    q.bankRate = new BigDecimal("4.0");
    q.cash = 2_000_000_000L;
    q.price = 1_500_000_000L;
    var at = s(q.run(), "BANK");
    assertThat(at.limit().amountKrw()).isEqualTo(600_000_000L);
    assertThat(at.limit().binding()).containsExactlyInAnyOrder("LTV", "PRICE_CAP");
    q.price = 1_500_000_001L;
    var over = s(q.run(), "BANK");
    assertThat(over.limit().amountKrw()).isEqualTo(400_000_000L);
    assertThat(over.limit().binding()).containsExactly("PRICE_CAP");
  }

  @Test
  void g07_bankPriceCap25eokBoundary() {
    var q = new Req();
    q.applicant = 500_000_000L;
    q.bankRate = new BigDecimal("4.0");
    q.cash = 3_000_000_000L;
    q.price = 2_500_000_000L;
    assertThat(s(q.run(), "BANK").limit().amountKrw()).isEqualTo(400_000_000L);
    q.price = 2_500_000_001L;
    assertThat(s(q.run(), "BANK").limit().amountKrw()).isEqualTo(200_000_000L);
  }

  // ---------------------------------------------------------------- 소득 경계

  @Test
  void g08_didimdolIncome6000Boundary() {
    var q = new Req();
    q.applicant = 60_000_000L;
    assertThat(s(q.run(), "DIDIMDOL").status()).isEqualTo("ELIGIBLE");
    q.applicant = 60_000_001L;
    assertThat(s(q.run(), "DIDIMDOL").status()).isEqualTo("NOT_ELIGIBLE");
  }

  @Test
  void g09_newbornDualIncomeEachLimit() {
    var q = new Req();
    q.newborn = true;
    q.applicant = 120_000_000L;
    q.spouse = 70_000_000L; // 합 1.9억 ≤ 2억, 각 1.3억 이하
    assertThat(s(q.run(), "NEWBORN_DIDIMDOL").status()).isEqualTo("ELIGIBLE");
    q.applicant = 131_000_000L;
    q.spouse = 50_000_000L; // 합 1.81억이지만 한 사람이 1.3억 초과
    assertThat(s(q.run(), "NEWBORN_DIDIMDOL").status()).isEqualTo("NOT_ELIGIBLE");
  }

  @Test
  void g10_bogeumjariNewlywedSingleIncomeException() {
    var q = new Req();
    q.applicant = 50_000_000L;
    q.spouse = 40_000_000L; // 부부 9천 > 7천
    assertThat(s(q.run(), "BOGEUMJARI").status()).isEqualTo("NOT_ELIGIBLE");
    q.newlywed = true;      // 신혼은 신청인 1인 7천 이하면 가능
    var b = s(q.run(), "BOGEUMJARI");
    assertThat(b.status()).isEqualTo("ELIGIBLE");
    assertThat(b.notes()).anySatisfy(n -> assertThat(n).contains("한 사람 소득"));
  }

  @Test
  void g22_didimdolRateBandBoundary() {
    var q = new Req();
    q.applicant = 40_000_000L;
    assertThat(s(q.run(), "DIDIMDOL").rate().appliedPercent()).isEqualByComparingTo("3.45");
    q.applicant = 40_000_001L;
    assertThat(s(q.run(), "DIDIMDOL").rate().appliedPercent()).isEqualByComparingTo("3.80");
  }

  // ---------------------------------------------------------------- 지역

  @Test
  void g11_incheonCapitalNonRegulated() {
    var q = new Req();
    q.region = INCHEON;
    q.price = 500_000_000L;
    q.bankRate = new BigDecimal("4.0");
    var r = q.run();
    assertThat(r.regionClass()).isEqualTo("CAPITAL");
    var bank = s(r, "BANK");
    assertThat(c(bank, "LTV").amountKrw()).isEqualTo(350_000_000L);
    assertThat(bank.limit().amountKrw()).isEqualTo(250_000_000L); // 스트레스 3%는 수도권 전체
    assertThat(bank.limit().binding()).containsExactly("DSR");
    assertThat(c(s(r, "DIDIMDOL"), "LTV").amountKrw()).isEqualTo(350_000_000L); // 인천은 서울 소액임차 공제 없음
  }

  @Test
  void g12_busanNonCapitalFirstTime() {
    var q = new Req();
    q.region = BUSAN;
    q.price = 500_000_000L;
    q.firstTime = true;
    q.bankRate = new BigDecimal("4.0");
    var bank = s(q.run(), "BANK");
    assertThat(c(bank, "LTV").amountKrw()).isEqualTo(400_000_000L); // 지방 생애최초 80%
    assertThat(bank.limit().components()).noneSatisfy(x -> assertThat(x.item()).isEqualTo("PRICE_CAP"));
    assertThat(c(bank, "DSR").amountKrw()).isEqualTo(319_500_656L); // 4% + 0.75%
    assertThat(bank.limit().amountKrw()).isEqualTo(319_000_000L);
  }

  @Test
  void g13_busanDidimdolFirstTimeLtv80AndLocalDiscount() {
    var q = new Req();
    q.region = BUSAN;
    q.price = 300_000_000L;
    q.firstTime = true;
    var d = s(q.run(), "DIDIMDOL");
    assertThat(c(d, "LTV").amountKrw()).isEqualTo(240_000_000L);
    assertThat(d.limit().amountKrw()).isEqualTo(240_000_000L);
    assertThat(d.limit().binding()).containsExactlyInAnyOrder("LTV", "PRODUCT_MAX");
    assertThat(d.rate().appliedPercent()).isEqualByComparingTo("3.60"); // 3.80 − 지방 0.2
  }

  @Test
  void g21_stressRuleExpiryMakesBankNeedCheck() {
    var q = new Req();
    q.region = BUSAN;
    q.bankRate = new BigDecimal("4.0");
    q.asOf = LocalDate.parse("2027-01-05"); // 지방 0.75%p 기준은 2026-12-31 종료
    var bank = s(q.run(), "BANK");
    assertThat(bank.status()).isEqualTo("NEEDS_CHECK");
    assertThat(bank.limit().amountKrw()).isNull();
  }

  // ---------------------------------------------------------------- 주택 보유

  @Test
  void g14_multiHomeBankSeoulBlocked() {
    var q = new Req();
    q.home = HomeStatus.MULTI;
    q.bankRate = new BigDecimal("4.0");
    assertThat(s(q.run(), "BANK").status()).isEqualTo("NOT_ELIGIBLE");
  }

  @Test
  void g15_multiHomePolicyBlocked() {
    var q = new Req();
    q.home = HomeStatus.MULTI;
    var r = q.run();
    assertThat(s(r, "DIDIMDOL").status()).isEqualTo("NOT_ELIGIBLE");
    assertThat(s(r, "BOGEUMJARI").status()).isEqualTo("NOT_ELIGIBLE");
    assertThat(s(r, "DIDIMDOL_BOGEUMJARI").status()).isEqualTo("NOT_ELIGIBLE");
  }

  // ---------------------------------------------------------------- 만기·상환 방식

  @Test
  void g16_bogeumjari40yearAgeRule() {
    var q = new Req();
    q.price = 500_000_000L;
    q.age = 45;
    q.maturity = 40;
    var b = s(q.run(), "BOGEUMJARI");
    assertThat(b.notes()).anySatisfy(n -> assertThat(n).contains("30년 만기로 계산"));
    assertThat(b.payment().months()).isEqualTo(360);
    q.newlywed = true; // 신혼은 만 49세까지 40년
    var nb = s(q.run(), "BOGEUMJARI");
    assertThat(nb.payment().months()).isEqualTo(480);
    assertThat(nb.rate().appliedPercent()).isEqualByComparingTo("5.55"); // 5.35 + 규제 0.2
  }

  @Test
  void g17_equalPrincipalDsrUsesFirstYear() {
    var q = new Req();
    q.price = 600_000_000L;
    q.cash = 300_000_000L;
    q.bankRate = new BigDecimal("4.0");
    q.repayment = Repayment.EQUAL_PRINCIPAL;
    var bank = s(q.run(), "BANK");
    assertThat(c(bank, "DSR").amountKrw()).isEqualTo(195_572_456L);
    assertThat(bank.limit().amountKrw()).isEqualTo(195_000_000L);
    assertThat(bank.payment().repayment()).isEqualTo("EQUAL_PRINCIPAL");
    assertThat(bank.payment().firstMonthKrw()).isGreaterThan(bank.payment().lastMonthKrw());
  }

  @Test
  void g18_existingLoansReduceDsr() {
    var q = new Req();
    q.price = 600_000_000L;
    q.cash = 300_000_000L;
    q.bankRate = new BigDecimal("4.0");
    q.loans = List.of(new ExistingLoan(LoanKind.OTHER, 500_000L, 20_000_000L, null));
    var r = q.run();
    assertThat(c(s(r, "BANK"), "DSR").amountKrw()).isEqualTo(175_358_829L);
    assertThat(s(r, "DIDIMDOL").notes()).anySatisfy(n -> assertThat(n).contains("월 상환액 전체를 이자로"));
  }

  @Test
  void g19_missingNetAssetsNeedsCheckButShowsNumbers() {
    var q = new Req();
    q.assets = null;
    var d = s(q.run(), "DIDIMDOL");
    assertThat(d.status()).isEqualTo("NEEDS_CHECK");
    assertThat(d.limit().amountKrw()).isEqualTo(200_000_000L);
    assertThat(d.checks()).anySatisfy(ch -> {
      assertThat(ch.code()).isEqualTo("NET_ASSETS");
      assertThat(ch.result()).isEqualTo("UNKNOWN");
    });
  }

  @Test
  void g20_graduatedFallsBackToEqualPaymentWithNotice() {
    var q = new Req();
    q.repayment = Repayment.GRADUATED;
    var d = s(q.run(), "DIDIMDOL");
    assertThat(d.payment().repayment()).isEqualTo("EQUAL_PAYMENT");
    assertThat(d.notes()).anySatisfy(n -> assertThat(n).contains("체증식"));
  }

  // ---------------------------------------------------------------- 부대비용

  @Test
  void g23_acquisitionTaxFormulaBand() {
    var q = new Req();
    q.price = 750_000_000L; // (7.5억×2/3억 − 3) = 2.00%
    var costs = q.run().costs();
    assertThat(costs.acquisitionTaxKrw()).isEqualTo(15_000_000L);
    assertThat(costs.educationTaxKrw()).isEqualTo(1_500_000L);
    assertThat(costs.brokerFeeKrw()).isEqualTo(3_000_000L);
    assertThat(costs.totalKrw()).isEqualTo(19_500_000L);
  }

  @Test
  void g24_largeAreaRuralTaxAndFirstTimeRelief() {
    var q = new Req();
    q.price = 900_000_000L;
    q.area = 101.0;
    q.firstTime = true;
    var costs = q.run().costs();
    assertThat(costs.acquisitionTaxKrw()).isEqualTo(27_000_000L); // 9억: (6−3)=3%
    assertThat(costs.ruralTaxKrw()).isEqualTo(1_800_000L);         // 85㎡ 초과 0.2%
    assertThat(costs.reliefKrw()).isEqualTo(2_000_000L);           // 생애최초 200만
    assertThat(costs.brokerFeeKrw()).isEqualTo(3_600_000L);        // 9억 이하 0.4%
  }

  @Test
  void everyResultCarriesDisclaimersAndRuleSources() {
    var q = new Req();
    q.bankRate = new BigDecimal("4.0");
    var r = q.run();
    assertThat(r.disclaimers()).anySatisfy(t -> assertThat(t).contains("대출 승인 판정이 아니에요"));
    assertThat(r.disclaimers()).anySatisfy(t -> assertThat(t).contains("은행 심사"));
    assertThat(r.disclaimers()).anySatisfy(t -> assertThat(t).contains("개인에게 적용되는 금리가 아니에요"));
    assertThat(s(r, "DIDIMDOL").rules()).isNotEmpty().allSatisfy(ref -> assertThat(ref.sourceUrl()).startsWith("http"));
    assertThat(r.rulesetVersionId()).isEqualTo("seed");
  }
}
