package com.housinglab.api.loan;

import static com.housinglab.api.loan.LoanModels.*;

import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import com.housinglab.api.loan.RepaymentSchedule.PaymentBasis;
import com.housinglab.api.loan.RepaymentSchedule.Repayment;
import com.housinglab.api.loan.RepaymentSchedule.Schedule;
import com.housinglab.api.loan.RuleSet.Context;
import com.housinglab.api.loan.RuleSet.Resolved;
import com.housinglab.api.loan.RuleSet.RuleConflictException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 공개된 규정 기준 예상 한도·상환액 계산기. 숫자는 모두 이 코드가 규정 테이블 값으로 계산한다(LLM 없음).
 * 같은 입력 + 같은 규정 버전 + 같은 기준일이면 항상 같은 결과를 낸다.
 */
public final class LoanEstimator {
  public static final String ENGINE_VERSION = "loan-engine-1";
  static final MathContext MC = MathContext.DECIMAL128;
  static final Set<String> CAPITAL_PREFIXES = Set.of("11", "28", "41");
  static final List<String> DISCLAIMERS = List.of(
      "공개된 규정 기준 예상 한도예요. 대출 승인 판정이 아니에요.",
      "실제 대출 가능 여부와 금리는 은행 심사(신용점수, 기존 부채 등)에 따라 달라요.",
      "은행 금리는 공시 기준 평균 범위이고, 개인에게 적용되는 금리가 아니에요.",
      "집값은 입력한 금액을 은행 평가액으로 가정했어요. 실제 평가액(KB시세·감정가 등)이 다르면 한도도 달라요.");

  public static final String PASS = "PASS", FAIL = "FAIL", UNKNOWN = "UNKNOWN";
  public static final String ELIGIBLE = "ELIGIBLE", NOT_ELIGIBLE = "NOT_ELIGIBLE", NEEDS_CHECK = "NEEDS_CHECK";

  private final RuleSet rules;
  private final LocalDate asOf;

  public LoanEstimator(RuleSet rules, LocalDate asOf) {
    this.rules = rules;
    this.asOf = asOf;
  }

  // ---------------------------------------------------------------- 진입점

  public EstimateResponse estimate(EstimateRequest req, int pendingDrafts, String runId) {
    var base = context(req);
    var costs = costs(req, base);
    long need = Math.max(0, req.house().priceKrw() + costs.totalKrw() - req.cashKrw());

    var didimdol = policy(req, base, Product.DIDIMDOL, "디딤돌대출", need);
    var bogeumjari = policy(req, base, Product.BOGEUMJARI, "보금자리론", need);
    var combined = combined(req, base, didimdol, need);
    var newborn = policy(req, base, Product.NEWBORN_DIDIMDOL, "신생아 특례 디딤돌대출", need);
    var bank = bank(req, base, need);
    var scenarios = new ArrayList<Scenario>();
    for (var s : List.of(didimdol, bogeumjari, combined, newborn, bank)) scenarios.add(finish(s, req, costs));
    return new EstimateResponse(rules.versionId(), rules.hash(), asOf, ENGINE_VERSION, base.regionClass(),
        costs, need, List.copyOf(scenarios), DISCLAIMERS, pendingDrafts, runId);
  }

  // ---------------------------------------------------------------- 공통

  Context context(EstimateRequest req) {
    var h = req.household();
    long applicant = req.income().applicantKrw();
    long spouse = req.income().spouseKrw() == null ? 0 : req.income().spouseKrw();
    boolean dual = req.income().spouseKrw() != null && applicant > 0 && spouse > 0;
    String regionCode = req.house().regionCode();
    var probe = new Context(regionCode, null, h.home().name(), h.firstTime(), h.newlywed(), h.newborn2y(), dual,
        h.children(), applicant + spouse, req.house().priceKrw(), req.house().exclusiveAreaM2(), null, null, null, null);
    String regionClass;
    var regulated = safe(Product.COMMON, Item.REGULATED_AREA, probe);
    if (regulated.isPresent() && regulated.get().value() != null && regulated.get().value().signum() > 0) regionClass = "REGULATED";
    else if (CAPITAL_PREFIXES.contains(regionCode.substring(0, 2))) regionClass = "CAPITAL";
    else regionClass = "NON_CAPITAL";
    return new Context(regionCode, regionClass, h.home().name(), h.firstTime(), h.newlywed(), h.newborn2y(), dual,
        h.children(), applicant + spouse, req.house().priceKrw(), req.house().exclusiveAreaM2(), null, null, null, null);
  }

  /** 규정 충돌은 "없음"으로 숨기지 않고 별도로 표시하기 위해 예외를 그대로 올린다. */
  Optional<Resolved> safe(Product p, Item item, Context ctx) {
    return rules.resolve(p, item, ctx, asOf);
  }

  /** 시나리오 계산 중 쓴 규정과 메시지를 모으는 작업 공간. */
  final class Work {
    final String key, title;
    final List<Check> checks = new ArrayList<>();
    final List<Component> components = new ArrayList<>();
    final List<String> notes = new ArrayList<>();
    final Map<String, LoanRule> used = new LinkedHashMap<>();
    final List<Part> parts = new ArrayList<>();
    Rate rate;
    Schedule schedule;
    Long limit;
    Long loan;
    Repayment repaymentUsed = Repayment.EQUAL_PAYMENT;
    boolean missingRule;
    boolean blocked; // 계산 자체를 하지 않음(공식 기준 확인 전 등)

    Work(String key, String title) {
      this.key = key;
      this.title = title;
    }

    Optional<Resolved> get(Product p, Item item, Context ctx) {
      var r = safe(p, item, ctx);
      r.ifPresent(v -> v.used().forEach(rule -> used.put(rule.id().toString(), rule)));
      return r;
    }

    Optional<Resolved> require(Product p, Item item, Context ctx, String label) {
      var r = get(p, item, ctx);
      if (r.isEmpty()) {
        missingRule = true;
        checks.add(new Check("RULE_MISSING_" + item, UNKNOWN, label + " 규정이 아직 승인되지 않아 계산에서 뺐어요."));
      }
      return r;
    }

    void check(String code, boolean pass, String failMessage) {
      checks.add(new Check(code, pass ? PASS : FAIL, pass ? "충족" : failMessage));
    }

    void unknown(String code, String message) { checks.add(new Check(code, UNKNOWN, message)); }

    boolean failed() { return checks.stream().anyMatch(c -> FAIL.equals(c.result())); }
  }

  // ---------------------------------------------------------------- 정책대출

  Work policy(EstimateRequest req, Context base, Product p, String title, long need) {
    var w = new Work(p.name(), title);
    try {
      eligibility(w, req, base, p);
      int maturity = maturity(w, req, base, p);
      var ctx = base.withMaturity(maturity);
      var repayment = repayment(w, req, p, ctx);
      var rate = policyRate(w, p, ctx);
      var basis = basis(w, p, ctx);
      long existing = existingForDti(w, req);

      w.components.add(ltv(w, p, ctx, base.price(), 0));
      w.components.add(productMax(w, p, ctx));
      w.components.add(dti(w, p, ctx, rate, maturity, repayment, basis, existing, 0));
      w.components.add(new Component("PRICE", "집값 이내", base.price(), "대출 합계는 매매가를 넘을 수 없어요"));
      settle(w, p, ctx, need, rate, maturity, repayment);
    } catch (RuleConflictException e) {
      w.blocked = true;
      w.unknown("RULE_CONFLICT", "규정이 서로 겹쳐서 계산하지 않았어요. 관리자 확인이 필요해요.");
    }
    return w;
  }

  void eligibility(Work w, EstimateRequest req, Context ctx, Product p) {
    var h = req.household();
    w.get(p, Item.NEWBORN_REQUIRED, ctx).filter(r -> r.value().signum() > 0)
        .ifPresent(r -> w.check("NEWBORN", h.newborn2y(), "최근 2년 안에 출산(입양)한 가구만 이용할 수 있어요."));
    w.require(p, Item.HOME_STATUS_ALLOWED, ctx, "주택 보유 기준").ifPresent(r -> {
      boolean ok = Arrays.stream(r.text().split(",")).map(String::trim).anyMatch(s -> s.equals(h.home().name()));
      w.check("HOME", ok, h.home() == HomeStatus.MULTI ? "이미 집이 있으면 이 상품으로 한 채 더 살 수 없어요." : "주택 보유 조건이 맞지 않아요.");
    });
    w.get(p, Item.HOUSEHOLD_HEAD_REQUIRED, ctx).filter(r -> r.value().signum() > 0).ifPresent(r -> {
      if (h.householdHead() == null) w.unknown("HOUSEHOLD_HEAD", "세대주만 신청할 수 있어요. 세대주인지 알려주시면 확인해 드려요.");
      else w.check("HOUSEHOLD_HEAD", h.householdHead(), "세대주만 신청할 수 있어요.");
    });
    long applicant = req.income().applicantKrw();
    long spouse = req.income().spouseKrw() == null ? 0 : req.income().spouseKrw();
    w.require(p, Item.INCOME_MAX, ctx, "소득 기준").ifPresent(max -> {
      boolean ok = ctx.coupleIncome() <= max.asLong();
      if (ok && ctx.dualIncome()) {
        var each = w.get(p, Item.EACH_INCOME_MAX, ctx);
        if (each.isPresent()) ok = applicant <= each.get().asLong() && spouse <= each.get().asLong();
      }
      if (!ok && h.newlywed()) {
        var single = w.get(p, Item.NEWLYWED_SINGLE_INCOME_MAX, ctx);
        if (single.isPresent() && applicant <= single.get().asLong()) {
          ok = true;
          w.notes.add("신혼가구라 신청인 한 사람 소득 기준(" + won(single.get().asLong()) + " 이하)으로 봤어요.");
        }
      }
      w.check("INCOME", ok, "부부 합산 연소득이 " + won(max.asLong()) + " 기준을 넘어요.");
    });
    w.require(p, Item.HOUSE_PRICE_MAX, ctx, "집값 기준").ifPresent(max ->
        w.check("HOUSE_PRICE", ctx.price() <= max.asLong(), "집값이 " + won(max.asLong()) + " 기준을 넘어요."));
    w.get(p, Item.AREA_MAX, ctx).ifPresent(max -> {
      if (ctx.area() == null) w.unknown("AREA", "전용면적 " + max.value().stripTrailingZeros().toPlainString() + "㎡ 이하만 돼요. 면적을 알려주시면 확인해 드려요.");
      else w.check("AREA", ctx.area() <= max.value().doubleValue(), "전용면적이 " + max.value().stripTrailingZeros().toPlainString() + "㎡를 넘어요.");
    });
    w.get(p, Item.NET_ASSET_MAX, ctx).ifPresent(max -> {
      if (h.netAssetsKrw() == null) w.unknown("NET_ASSETS", "부부 순자산 " + won(max.asLong()) + " 이하 기준이 있어요. 순자산을 알려주시면 확인해 드려요.");
      else w.check("NET_ASSETS", h.netAssetsKrw() <= max.asLong(), "부부 순자산이 " + won(max.asLong()) + " 기준을 넘어요.");
    });
  }

  int maturity(Work w, EstimateRequest req, Context ctx, Product p) {
    int requested = req.maturityYears();
    var allowed = w.require(p, Item.MATURITY_ALLOWED, ctx, "대출 기간").map(r -> parseInts(r.text())).orElse(List.of(requested));
    var options = allowed.stream().sorted((a, b) -> b - a).toList();
    for (int candidate : options) {
      if (candidate > requested) continue;
      var age = w.get(p, Item.MATURITY_AGE_MAX, ctx.withMaturity(candidate));
      if (age.isPresent()) {
        Integer applicantAge = req.income().applicantAge();
        if (applicantAge == null) {
          w.unknown("AGE_" + candidate, candidate + "년 만기는 만 " + age.get().asLong() + "세 이하만 고를 수 있어요. 나이를 알려주시면 확인해 드려요.");
        } else if (applicantAge > age.get().asLong()) {
          w.notes.add(candidate + "년 만기는 만 " + age.get().asLong() + "세 이하만 돼서 다음 기간으로 계산했어요.");
          continue;
        }
      }
      if (candidate != requested) w.notes.add("이 상품은 " + candidate + "년 만기로 계산했어요(선택 가능한 기간: " + joinInts(allowed) + "년).");
      return candidate;
    }
    int shortest = options.getLast();
    w.notes.add("이 상품은 " + shortest + "년 만기로 계산했어요(선택 가능한 기간: " + joinInts(allowed) + "년).");
    return shortest;
  }

  Repayment repayment(Work w, EstimateRequest req, Product p, Context ctx) {
    var requested = req.repayment();
    var allowed = w.get(p, Item.REPAYMENT_ALLOWED, ctx).map(r -> Arrays.stream(r.text().split(",")).map(String::trim).toList());
    if (allowed.isPresent() && !allowed.get().contains(requested.name())) {
      w.notes.add("이 상품은 선택한 상환 방식을 쓸 수 없어 원리금균등으로 계산했어요.");
      return Repayment.EQUAL_PAYMENT;
    }
    if (requested == Repayment.GRADUATED) {
      w.get(p, Item.GRADUATED_AGE_MAX, ctx).ifPresent(age -> {
        Integer a = req.income().applicantAge();
        if (a == null) w.unknown("GRADUATED_AGE", "체증식은 만 " + age.asLong() + "세 이하만 고를 수 있어요.");
        else if (a > age.asLong()) w.notes.add("체증식은 만 " + age.asLong() + "세 이하만 고를 수 있어요.");
      });
      w.notes.add("체증식은 기관이 매달 늘어나는 금액의 산식을 공개하지 않아, 원리금균등으로 대신 계산했어요. 실제 금액은 한국주택금융공사 월별상환원리금 계산기로 확인해 주세요.");
      return Repayment.EQUAL_PAYMENT;
    }
    return requested;
  }

  /** @return 적용 금리(기본금리 + 가산). 없으면 null. */
  BigDecimal policyRate(Work w, Product p, Context ctx) {
    var base = w.require(p, Item.RATE_BASE, ctx, "기본금리");
    if (base.isEmpty()) return null;
    var add = w.get(p, Item.RATE_ADD, ctx).map(Resolved::value).orElse(BigDecimal.ZERO);
    var pref = w.get(p, Item.RATE_PREFERENCE_MAX, ctx).map(Resolved::value).orElse(BigDecimal.ZERO);
    var floor = w.get(p, Item.RATE_FLOOR, ctx).map(Resolved::value).orElse(BigDecimal.ZERO);
    var applied = base.get().value().add(add);
    var min = applied.subtract(pref).max(floor);
    var basis = "기본금리 " + pct(base.get().value()) + (add.signum() != 0 ? " + 가산 " + pct(add) : "")
        + (pref.signum() > 0 ? " · 우대금리 최대 " + pct(pref) + " 반영 시 최저 " + pct(min) : "");
    w.rate = new Rate(min, applied, applied, basis);
    return applied;
  }

  PaymentBasis basis(Work w, Product p, Context ctx) {
    return w.require(p, Item.PAYMENT_BASIS, ctx, "상환액 산정 방식").map(r -> PaymentBasis.valueOf(r.text().trim())).orElse(null);
  }

  /** DTI: 주택담보대출 원리금 + 기타 대출 이자. 이자율을 모르면 월 상환액 전체를 넣는다(보수적). */
  long existingForDti(Work w, EstimateRequest req) {
    long total = 0;
    boolean estimated = false;
    for (var loan : loans(req)) {
      if (loan.kind() == LoanKind.MORTGAGE) total += loan.monthlyPaymentKrw() * 12;
      else if (loan.annualRatePercent() != null) {
        total += BigDecimal.valueOf(loan.balanceKrw()).multiply(loan.annualRatePercent()).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
      } else {
        total += loan.monthlyPaymentKrw() * 12;
        estimated = true;
      }
    }
    if (estimated) w.notes.add("다른 대출의 금리를 몰라 월 상환액 전체를 이자로 보고 계산했어요(한도가 실제보다 적게 나올 수 있어요).");
    return total;
  }

  long existingForDsr(EstimateRequest req) {
    return loans(req).stream().mapToLong(l -> l.monthlyPaymentKrw() * 12).sum();
  }

  static List<ExistingLoan> loans(EstimateRequest req) {
    return req.existingLoans() == null ? List.of() : req.existingLoans();
  }

  Component ltv(Work w, Product p, Context ctx, long price, long senior) {
    var ltv = w.require(p, Item.LTV_MAX, ctx, "집값 대비 비율(LTV)");
    if (ltv.isEmpty()) return new Component("LTV", "집값 대비 비율(LTV)", null, "규정 확인 전");
    long deduction = w.get(p, Item.SMALL_DEPOSIT_DEDUCTION, ctx).map(Resolved::asLong).orElse(0L);
    long amount = BigDecimal.valueOf(price).multiply(ltv.get().value()).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValue();
    amount = Math.max(0, amount - senior - deduction);
    var detail = "집값 " + won(price) + " × " + pct(ltv.get().value())
        + (senior > 0 ? " − 먼저 받은 대출 반영액 " + won(senior) : "")
        + (deduction > 0 ? " − 소액임차보증금 공제 " + won(deduction) : "");
    return new Component("LTV", "집값 대비 비율(LTV)", amount, detail);
  }

  Component productMax(Work w, Product p, Context ctx) {
    var max = w.require(p, Item.PRODUCT_MAX, ctx, "상품 최대 한도");
    return new Component("PRODUCT_MAX", "상품 최대 한도", max.map(Resolved::asLong).orElse(null),
        max.map(m -> "가구 조건에 맞는 최대 " + won(m.asLong())).orElse("규정 확인 전"));
  }

  Component dti(Work w, Product p, Context ctx, BigDecimal rate, int maturity, Repayment repayment, PaymentBasis basis,
      long existing, long concurrentAnnual) {
    var dti = w.require(p, Item.DTI_MAX, ctx, "소득 대비 상환 비율(DTI)");
    if (dti.isEmpty() || rate == null || basis == null) return new Component("DTI", "소득 기준(DTI)", null, "규정 확인 전");
    long allowed = BigDecimal.valueOf(ctx.coupleIncome()).multiply(dti.get().value()).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValue()
        - existing - concurrentAnnual;
    long amount = RepaymentSchedule.maxPrincipal(allowed, rate, maturity * 12, repayment, basis);
    var detail = "부부 연소득 " + won(ctx.coupleIncome()) + " × " + pct(dti.get().value()) + " 안에서, 금리 " + pct(rate) + " · " + maturity + "년 기준"
        + (existing > 0 ? " (다른 대출 " + won(existing) + "/년 반영)" : "")
        + (concurrentAnnual > 0 ? " (같이 받는 디딤돌 " + won(concurrentAnnual) + "/년 반영)" : "");
    return new Component("DTI", "소득 기준(DTI)", amount, detail);
  }

  /** 한도 = 계산된 항목 중 가장 작은 값. 하나라도 계산 못 하면 한도도 비운다. */
  void settle(Work w, Product p, Context ctx, long need, BigDecimal rate, int maturity, Repayment repayment) {
    if (w.components.stream().anyMatch(c -> c.amountKrw() == null)) {
      w.limit = null;
      return;
    }
    long min = w.components.stream().mapToLong(Component::amountKrw).min().orElse(0);
    long unit = w.get(p, Item.ROUNDING_UNIT, ctx).map(Resolved::asLong).orElse(1L);
    w.limit = Math.max(0, min / unit * unit);
    w.loan = Math.min(w.limit, need);
    w.repaymentUsed = repayment;
    if (rate != null && w.loan > 0) {
      w.schedule = RepaymentSchedule.build(w.loan, rate, maturity * 12, repayment);
      w.parts.add(new Part(p.name(), w.loan, rate));
    }
  }

  static List<String> binding(List<Component> components) {
    if (components.isEmpty() || components.stream().anyMatch(c -> c.amountKrw() == null)) return List.of();
    long min = components.stream().mapToLong(Component::amountKrw).min().orElse(0);
    return components.stream().filter(c -> c.amountKrw() == min).map(Component::item).toList();
  }

  // ---------------------------------------------------------------- 디딤돌 + 보금자리

  Work combined(EstimateRequest req, Context base, Work didimdol, long need) {
    var w = new Work("DIDIMDOL_BOGEUMJARI", "디딤돌 + 보금자리론");
    try {
      var bogeumjariAlone = policy(req, base, Product.BOGEUMJARI, "보금자리론", need);
      if (didimdol.failed() || bogeumjariAlone.failed()) {
        w.checks.add(new Check("BOTH_ELIGIBLE", FAIL, "두 상품 자격을 모두 충족해야 함께 쓸 수 있어요."));
        w.checks.addAll(didimdol.checks.stream().filter(c -> FAIL.equals(c.result())).map(c -> new Check("DIDIMDOL_" + c.code(), FAIL, "디딤돌: " + c.message())).toList());
        w.checks.addAll(bogeumjariAlone.checks.stream().filter(c -> FAIL.equals(c.result())).map(c -> new Check("BOGEUMJARI_" + c.code(), FAIL, "보금자리론: " + c.message())).toList());
        return w;
      }
      var ratio = w.get(Product.BOGEUMJARI, Item.SENIOR_LIEN_RATIO, base);
      if (ratio.isEmpty()) {
        w.blocked = true;
        w.unknown("SENIOR_LIEN", "디딤돌을 먼저 받은 뒤 보금자리론 한도에서 얼마를 빼는지 공식 기준을 확인하는 중이라 계산하지 않았어요.");
        return w;
      }
      if (didimdol.limit == null || didimdol.schedule == null && didimdol.loan != null && didimdol.loan > 0) {
        w.blocked = true;
        w.unknown("DIDIMDOL_FIRST", "디딤돌 한도를 먼저 계산할 수 없어 함께 쓰는 경우도 계산하지 않았어요.");
        return w;
      }
      w.checks.addAll(didimdol.checks.stream().map(c -> new Check("DIDIMDOL_" + c.code(), c.result(), "디딤돌: " + c.message())).toList());
      w.checks.addAll(bogeumjariAlone.checks.stream().map(c -> new Check("BOGEUMJARI_" + c.code(), c.result(), "보금자리론: " + c.message())).toList());
      w.used.putAll(didimdol.used);
      w.used.putAll(bogeumjariAlone.used);

      long d = didimdol.loan == null ? 0 : didimdol.loan;
      long dAnnual = 0;
      if (d > 0) {
        var dBasis = basis(w, Product.BOGEUMJARI, base.withMaturity(30));
        dAnnual = didimdol.schedule.annualPayment(dBasis == null ? PaymentBasis.LIFETIME_AVG : dBasis);
      }
      int maturity = maturity(w, req, base, Product.BOGEUMJARI);
      var ctx = base.withMaturity(maturity);
      var repayment = repayment(w, req, Product.BOGEUMJARI, ctx);
      var rate = policyRate(w, Product.BOGEUMJARI, ctx);
      var basis = basis(w, Product.BOGEUMJARI, ctx);
      long senior = BigDecimal.valueOf(d).multiply(ratio.get().value()).setScale(0, RoundingMode.UP).longValue();
      w.components.add(ltv(w, Product.BOGEUMJARI, ctx, base.price(), senior));
      w.components.add(productMax(w, Product.BOGEUMJARI, ctx));
      w.components.add(dti(w, Product.BOGEUMJARI, ctx, rate, maturity, repayment, basis, existingForDti(w, req), dAnnual));
      w.components.add(new Component("PRICE", "집값 이내", Math.max(0, base.price() - d), "디딤돌을 뺀 나머지 매매가"));
      if (w.components.stream().anyMatch(c -> c.amountKrw() == null) || rate == null) return w;
      long b = w.components.stream().mapToLong(Component::amountKrw).min().orElse(0);
      long unit = w.get(Product.BOGEUMJARI, Item.ROUNDING_UNIT, ctx).map(Resolved::asLong).orElse(1L);
      b = Math.max(0, Math.min(b / unit * unit, Math.max(0, need - d)));
      w.limit = (didimdol.limit == null ? 0 : didimdol.limit) + b;
      w.loan = d + b;
      if (d > 0) w.parts.add(new Part(Product.DIDIMDOL.name(), d, didimdol.rate.appliedPercent()));
      if (b > 0) {
        w.parts.add(new Part(Product.BOGEUMJARI.name(), b, rate));
        var bSchedule = RepaymentSchedule.build(b, rate, maturity * 12, repayment);
        w.repaymentUsed = repayment;
        w.schedule = d > 0 ? merge(didimdol.schedule, bSchedule) : bSchedule;
      } else {
        w.schedule = didimdol.schedule;
      }
      var dRate = didimdol.rate;
      w.rate = new Rate(dRate.minPercent().min(w.rate.minPercent()), dRate.maxPercent().max(w.rate.maxPercent()), null,
          "디딤돌 " + pct(dRate.appliedPercent()) + " · 보금자리론 " + pct(rate) + " (각각 따로 계산)");
      w.notes.add("디딤돌을 먼저 한도까지 받고, 모자란 금액만 보금자리론으로 계산했어요. 보금자리론 한도에서는 디딤돌 대출액 × "
          + ratio.get().value().stripTrailingZeros().toPlainString() + "를 먼저 받은 대출로 빼요.");
      w.notes.add("보금자리론 한도 항목은 디딤돌을 받은 뒤 남는 금액 기준이에요.");
    } catch (RuleConflictException e) {
      w.blocked = true;
      w.unknown("RULE_CONFLICT", "규정이 서로 겹쳐서 계산하지 않았어요. 관리자 확인이 필요해요.");
    }
    return w;
  }

  static Schedule merge(Schedule a, Schedule b) {
    int n = Math.max(a.months().size(), b.months().size());
    var list = new ArrayList<RepaymentSchedule.Month>(n);
    for (int i = 0; i < n; i++) {
      var x = i < a.months().size() ? a.months().get(i) : null;
      var y = i < b.months().size() ? b.months().get(i) : null;
      long pay = (x == null ? 0 : x.payment()) + (y == null ? 0 : y.payment());
      long pr = (x == null ? 0 : x.principal()) + (y == null ? 0 : y.principal());
      long in = (x == null ? 0 : x.interest()) + (y == null ? 0 : y.interest());
      long bal = (x == null ? 0 : x.balance()) + (y == null ? 0 : y.balance());
      list.add(new RepaymentSchedule.Month(i + 1, pay, pr, in, bal));
    }
    return new Schedule(List.copyOf(list), a.totalInterest() + b.totalInterest(), list.getFirst().payment(), list.getLast().payment());
  }

  // ---------------------------------------------------------------- 5대 은행 일반 주담대

  static final List<String> BANKS = List.of("KB", "SHINHAN", "HANA", "WOORI", "NH");

  Work bank(EstimateRequest req, Context base, long need) {
    var w = new Work(Product.BANK.name(), "5대 은행 일반 주택담보대출");
    try {
      var p = Product.BANK;
      int requested = req.maturityYears();
      var maxMaturity = w.get(p, Item.MATURITY_MAX, base);
      int maturity = maxMaturity.map(m -> (int) Math.min(requested, m.asLong())).orElse(requested);
      if (maturity != requested) w.notes.add("이 지역 주택담보대출은 만기가 " + maturity + "년까지라 " + maturity + "년으로 계산했어요.");
      var ctx = base.withMaturity(maturity).withBank(null, "VARIABLE");
      var repayment = req.repayment();
      if (repayment == Repayment.GRADUATED) {
        w.notes.add("은행 일반 주담대의 체증식 산식은 공개되지 않아 원리금균등으로 계산했어요.");
        repayment = Repayment.EQUAL_PAYMENT;
      }

      // 금리: 승인된 공시(5대 은행, 분할상환·변동) → 없으면 사용자가 넣은 가정 금리
      BigDecimal rate = null;
      var disclosed = new ArrayList<LoanRule>();
      for (var bankCode : BANKS) disclosed.addAll(rules.matching(p, Item.BANK_RATE, ctx.withBank(bankCode, "VARIABLE"), asOf));
      if (!disclosed.isEmpty()) {
        disclosed.forEach(r -> w.used.put(r.id().toString(), r));
        var mins = disclosed.stream().map(r -> textNumber(r.valueText(), "min")).filter(v -> v != null).toList();
        var maxs = disclosed.stream().map(r -> textNumber(r.valueText(), "max")).filter(v -> v != null).toList();
        var avg = disclosed.stream().map(LoanRule::valueNum).reduce(BigDecimal.ZERO, BigDecimal::add)
            .divide(BigDecimal.valueOf(disclosed.size()), 2, RoundingMode.HALF_UP);
        var month = disclosed.stream().map(r -> textValue(r.valueText(), "month")).filter(v -> v != null).max(String::compareTo).orElse("");
        rate = avg;
        w.rate = new Rate(mins.stream().min(BigDecimal::compareTo).orElse(avg), maxs.stream().max(BigDecimal::compareTo).orElse(avg), avg,
            "5대 은행 주담대(분할상환·변동) 공시 " + month + " 전월 평균금리의 평균. 개인 금리가 아니에요.");
      } else if (req.bankRateAssumptionPercent() != null) {
        rate = req.bankRateAssumptionPercent();
        w.rate = new Rate(null, null, rate, "직접 넣은 가정 금리 " + pct(rate) + " (공시 금리를 아직 받지 못했어요)");
      } else {
        w.unknown("BANK_RATE", "은행 금리 공시를 아직 받지 못했어요. 예상 금리를 직접 넣으면 소득 기준 한도까지 계산해 드려요.");
      }

      var ltvRule = w.get(p, Item.LTV_MAX, ctx);
      if (ltvRule.isPresent() && ltvRule.get().value().signum() == 0) {
        w.check("HOME", false, "이미 집이 있는 상태에서 이 지역 집을 한 채 더 사면 주택담보대출을 받을 수 없어요.");
      }
      w.components.add(ltv(w, p, ctx, base.price(), 0));
      var cap = w.get(p, Item.PRICE_CAP, ctx);
      cap.ifPresent(c -> w.components.add(new Component("PRICE_CAP", "집값 구간별 최대 금액", c.asLong(),
          "이 지역에서 집값 " + won(base.price()) + "이면 최대 " + won(c.asLong()))));

      var dsr = w.require(p, Item.DSR_MAX, ctx, "총부채원리금상환비율(DSR)");
      var stress = w.require(p, Item.STRESS_RATE_ADD, ctx, "스트레스 금리");
      var incomeBasis = w.require(p, Item.DSR_INCOME_BASIS, ctx, "DSR 소득 기준");
      var basis = basis(w, p, ctx);
      if (dsr.isPresent() && stress.isPresent() && incomeBasis.isPresent() && basis != null && rate != null) {
        boolean couple = "COUPLE".equals(incomeBasis.get().text().trim());
        long income = couple ? base.coupleIncome() : req.income().applicantKrw();
        long existing = existingForDsr(req);
        long allowed = BigDecimal.valueOf(income).multiply(dsr.get().value()).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValue() - existing;
        var stressed = rate.add(stress.get().value());
        long amount = RepaymentSchedule.maxPrincipal(allowed, stressed, maturity * 12, repayment, basis);
        w.components.add(new Component("DSR", "소득 기준(스트레스 DSR)", amount,
            (couple ? "부부" : "본인") + " 연소득 " + won(income) + " × " + pct(dsr.get().value()) + " 안에서, 심사 금리 " + pct(rate) + " + 스트레스 " + pct(stress.get().value())
                + " = " + pct(stressed) + " · " + maturity + "년 기준" + (existing > 0 ? " (다른 대출 " + won(existing) + "/년 반영)" : "")));
        if (!couple && req.income().spouseKrw() != null) w.notes.add("은행 DSR은 대출받는 사람 본인 소득 기준으로 계산했어요(규정 DSR_INCOME_BASIS).");
        w.notes.add("스트레스 금리는 한도 계산에만 쓰고, 실제로 내는 이자에는 붙지 않아요.");
      } else {
        w.components.add(new Component("DSR", "소득 기준(스트레스 DSR)", null, rate == null ? "금리 정보 필요" : "규정 확인 전"));
      }
      w.components.add(new Component("PRICE", "집값 이내", base.price(), "대출은 매매가를 넘을 수 없어요"));
      settle(w, p, ctx, need, rate, maturity, repayment);
    } catch (RuleConflictException e) {
      w.blocked = true;
      w.unknown("RULE_CONFLICT", "규정이 서로 겹쳐서 계산하지 않았어요. 관리자 확인이 필요해요.");
    }
    return w;
  }

  // ---------------------------------------------------------------- 결과 만들기

  Scenario finish(Work w, EstimateRequest req, Costs costs) {
    String status = w.failed() ? NOT_ELIGIBLE
        : (w.blocked || w.limit == null || w.checks.stream().anyMatch(c -> UNKNOWN.equals(c.result()))) ? NEEDS_CHECK : ELIGIBLE;
    boolean showNumbers = !w.failed() && !w.blocked && w.limit != null;
    var limit = new Limit(showNumbers ? w.limit : null, showNumbers ? binding(w.components) : List.of(), List.copyOf(w.components));
    Payment payment = null;
    Long required = null, gap = null;
    if (showNumbers) {
      long loan = w.loan == null ? 0 : w.loan;
      required = req.house().priceKrw() + costs.totalKrw() - loan;
      gap = req.cashKrw() - required;
      if (w.schedule != null) payment = payment(w.schedule, w.repaymentUsed.name());
    }
    var refs = w.used.values().stream()
        .map(r -> new RuleRef(r.id().toString(), r.product().name(), r.item().name(), r.sourceUrl(), r.sourcePublishedAt()))
        .toList();
    return new Scenario(w.key, w.title, status, List.copyOf(w.checks), limit, w.rate, payment,
        showNumbers ? w.loan : null, required, gap, showNumbers ? List.copyOf(w.parts) : List.of(), List.copyOf(w.notes), refs);
  }

  static Payment payment(Schedule s, String repayment) {
    var years = new ArrayList<YearRow>();
    long principal = 0, interest = 0;
    for (var m : s.months()) {
      principal += m.principal();
      interest += m.interest();
      if (m.n() % 12 == 0 || m.n() == s.months().size()) {
        years.add(new YearRow((m.n() + 11) / 12, principal, interest, m.balance()));
        principal = 0;
        interest = 0;
      }
    }
    return new Payment(repayment, s.months().size(), s.firstPayment(), s.lastPayment(), s.totalInterest(), List.copyOf(years));
  }

  // ---------------------------------------------------------------- 부대비용

  Costs costs(EstimateRequest req, Context ctx) {
    var used = new LinkedHashMap<String, LoanRule>();
    var notes = new ArrayList<String>();
    long price = req.house().priceKrw();
    long acq = 0, edu = 0, rural = 0, relief = 0, broker = 0;
    try {
      var rate = rules.resolve(Product.COMMON, Item.ACQ_TAX_RATE, ctx, asOf);
      if (rate.isPresent()) {
        rate.get().used().forEach(r -> used.put(r.id().toString(), r));
        BigDecimal percent = "FORMULA_6_9".equals(rate.get().text())
            // 6억 초과 9억 이하: (취득가액 × 2/3억 − 3)% , 소수점 셋째 자리에서 반올림
            ? BigDecimal.valueOf(price).multiply(BigDecimal.valueOf(2)).divide(BigDecimal.valueOf(300_000_000L), MC)
                .subtract(BigDecimal.valueOf(3)).setScale(2, RoundingMode.HALF_UP)
            : rate.get().value();
        acq = BigDecimal.valueOf(price).multiply(percent).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValue();
        var eduRatio = rules.resolve(Product.COMMON, Item.EDU_TAX_RATIO, ctx, asOf);
        if (eduRatio.isPresent()) {
          eduRatio.get().used().forEach(r -> used.put(r.id().toString(), r));
          edu = BigDecimal.valueOf(acq).multiply(eduRatio.get().value()).setScale(0, RoundingMode.DOWN).longValue();
        }
        var ruralRate = rules.resolve(Product.COMMON, Item.RURAL_TAX_RATE, ctx, asOf);
        if (ruralRate.isPresent()) {
          ruralRate.get().used().forEach(r -> used.put(r.id().toString(), r));
          rural = BigDecimal.valueOf(price).multiply(ruralRate.get().value()).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValue();
        }
        var reliefMax = rules.resolve(Product.COMMON, Item.ACQ_TAX_RELIEF_MAX, ctx, asOf);
        if (reliefMax.isPresent()) {
          reliefMax.get().used().forEach(r -> used.put(r.id().toString(), r));
          relief = Math.min(acq, reliefMax.get().asLong());
          notes.add("생애최초 취득세 감면 " + won(relief) + "을 뺐어요(요건 충족 가정).");
        }
      } else {
        notes.add("취득세 규정이 아직 승인되지 않아 취득세를 빼고 계산했어요.");
      }
      if (ctx.home() != null && !"NONE".equals(ctx.home())) notes.add("집이 있는 상태에서 사면 취득세 중과가 있을 수 있는데, 여기서는 1주택 세율로 계산했어요.");
      var brokerRate = rules.resolve(Product.COMMON, Item.BROKER_FEE_RATE, ctx, asOf);
      if (brokerRate.isPresent()) {
        brokerRate.get().used().forEach(r -> used.put(r.id().toString(), r));
        broker = BigDecimal.valueOf(price).multiply(brokerRate.get().value()).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).longValue();
        var cap = rules.resolve(Product.COMMON, Item.BROKER_FEE_CAP, ctx, asOf);
        if (cap.isPresent()) {
          cap.get().used().forEach(r -> used.put(r.id().toString(), r));
          broker = Math.min(broker, cap.get().asLong());
        }
        notes.add("중개보수는 법정 상한 요율로 계산했어요(협의로 낮출 수 있어요).");
      } else {
        notes.add("중개보수 규정이 아직 승인되지 않아 빼고 계산했어요.");
      }
    } catch (RuleConflictException e) {
      notes.add("부대비용 규정이 서로 겹쳐서 일부를 계산하지 않았어요.");
    }
    notes.add("등기·법무사 비용, 국민주택채권 할인, 인지세는 넣지 않았어요.");
    long total = acq + edu + rural - relief + broker;
    var refs = used.values().stream().map(r -> new RuleRef(r.id().toString(), r.product().name(), r.item().name(), r.sourceUrl(), r.sourcePublishedAt())).toList();
    return new Costs(acq, edu, rural, relief, broker, total, List.copyOf(notes), refs);
  }

  // ---------------------------------------------------------------- 표기 도우미

  static String won(long krw) {
    if (krw >= 100_000_000L) {
      long eok = krw / 100_000_000L;
      long man = (krw % 100_000_000L) / 10_000L;
      return man == 0 ? eok + "억 원" : eok + "억 " + String.format("%,d", man) + "만 원";
    }
    if (krw >= 10_000L) return String.format("%,d", krw / 10_000L) + "만 원";
    return String.format("%,d", krw) + "원";
  }

  static String pct(BigDecimal v) { return v.stripTrailingZeros().toPlainString() + "%"; }

  static List<Integer> parseInts(String text) {
    return Arrays.stream(text.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Integer::parseInt).sorted().toList();
  }

  static String joinInts(List<Integer> values) {
    return String.join("·", values.stream().map(String::valueOf).toList());
  }

  /** "min=3.5;max=5.2;month=202611" 형식. */
  static String textValue(String text, String key) {
    if (text == null) return null;
    for (var part : text.split(";")) {
      var kv = part.split("=", 2);
      if (kv.length == 2 && kv[0].trim().equals(key)) return kv[1].trim();
    }
    return null;
  }

  static BigDecimal textNumber(String text, String key) {
    var v = textValue(text, key);
    try {
      return v == null ? null : new BigDecimal(v);
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
