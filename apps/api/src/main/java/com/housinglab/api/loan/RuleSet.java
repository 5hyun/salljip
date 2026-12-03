package com.housinglab.api.loan;

import com.housinglab.api.loan.LoanRule.Aggregation;
import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 한 규정 버전(승인된 규정 묶음)과 조회 규칙. 같은 버전 id면 언제 계산해도 같은 규정을 돌려준다.
 */
public final class RuleSet {
  private final String versionId;
  private final String hash;
  private final List<LoanRule> rules;

  public RuleSet(String versionId, String hash, List<LoanRule> rules) {
    this.versionId = versionId;
    this.hash = hash;
    this.rules = List.copyOf(rules);
  }

  public String versionId() { return versionId; }

  public String hash() { return hash; }

  public List<LoanRule> rules() { return rules; }

  /** 계산에 쓰는 고객·주택 상황. null 인 값은 "모름"이라 그 값을 보는 조건은 맞지 않는 것으로 본다. */
  public record Context(
      String regionCode, String regionClass, String home, boolean firstTime, boolean newlywed,
      boolean newborn2y, boolean dualIncome, int children, long coupleIncome, long price,
      Double area, Integer maturity, String bank, String rateType, String channel) {

    public Context withMaturity(Integer value) {
      return new Context(regionCode, regionClass, home, firstTime, newlywed, newborn2y, dualIncome, children,
          coupleIncome, price, area, value, bank, rateType, channel);
    }

    public Context withBank(String value, String type) {
      return new Context(regionCode, regionClass, home, firstTime, newlywed, newborn2y, dualIncome, children,
          coupleIncome, price, area, maturity, value, type, channel);
    }
  }

  public record Resolved(BigDecimal value, String text, List<LoanRule> used) {
    public long asLong() { return value.longValue(); }
  }

  /** 같은 구체성의 규정이 서로 다른 값을 가리킬 때. 승인 단계에서 막아야 하지만 계산에서도 숨기지 않는다. */
  public static final class RuleConflictException extends RuntimeException {
    public RuleConflictException(String message) { super(message); }
  }

  /**
   * 조건이 맞는 규정. 상품·항목·조건이 같은 규정이 여러 개면 기준일에 시행 중인 것 중 시행일이 가장 늦은 것만 남긴다
   * (새 규정이 옛 규정을 대신하되, 옛 기준일 계산은 옛 규정으로 재현된다).
   */
  public List<LoanRule> matching(Product product, Item item, Context ctx, LocalDate asOf) {
    var latestByKey = new java.util.LinkedHashMap<String, LoanRule>();
    for (var rule : rules) {
      if (rule.product() != product || rule.item() != item || !rule.effectiveOn(asOf) || !matches(rule, ctx)) continue;
      var key = LoanRuleCsv.conditionsToJson(rule.conditions());
      var current = latestByKey.get(key);
      if (current == null || rule.effectiveFrom().isAfter(current.effectiveFrom())) latestByKey.put(key, rule);
    }
    return new ArrayList<>(latestByKey.values());
  }

  public Optional<Resolved> resolve(Product product, Item item, Context ctx, LocalDate asOf) {
    var candidates = matching(product, item, ctx, asOf);
    if (candidates.isEmpty()) return Optional.empty();
    if (item.aggregation() == Aggregation.MAX) {
      var best = candidates.stream()
          .max(Comparator.comparing(LoanRule::valueNum, Comparator.nullsFirst(Comparator.naturalOrder()))
              .thenComparing(r -> r.id().toString()))
          .orElseThrow();
      return Optional.of(new Resolved(best.valueNum(), best.valueText(), List.of(best)));
    }
    int top = candidates.stream().mapToInt(LoanRule::specificity).max().orElse(0);
    var tops = candidates.stream().filter(r -> r.specificity() == top).toList();
    var first = tops.getFirst();
    for (var other : tops) {
      boolean sameNum = first.valueNum() == null ? other.valueNum() == null
          : other.valueNum() != null && first.valueNum().compareTo(other.valueNum()) == 0;
      boolean sameText = first.valueText() == null ? other.valueText() == null : first.valueText().equals(other.valueText());
      if (!sameNum || !sameText) {
        throw new RuleConflictException(product + "." + item + " 규정이 서로 다른 값으로 겹칩니다(" + first.id() + ", " + other.id() + ")");
      }
    }
    return Optional.of(new Resolved(first.valueNum(), first.valueText(), tops));
  }

  static boolean matches(LoanRule rule, Context ctx) {
    for (var entry : rule.conditions().entrySet()) {
      if (!matchesCondition(entry.getKey(), entry.getValue(), ctx)) return false;
    }
    return true;
  }

  private static boolean matchesCondition(String key, String expected, Context c) {
    return switch (key) {
      case "region_code" -> anyOf(expected, c.regionCode());
      case "region_class" -> anyOf(expected, c.regionClass());
      case "home" -> anyOf(expected, c.home());
      case "bank" -> anyOf(expected, c.bank());
      case "rate_type" -> anyOf(expected, c.rateType());
      case "channel" -> anyOf(expected, c.channel());
      case "first_time" -> Boolean.parseBoolean(expected) == c.firstTime();
      case "newlywed" -> Boolean.parseBoolean(expected) == c.newlywed();
      case "newborn_2y" -> Boolean.parseBoolean(expected) == c.newborn2y();
      case "dual_income" -> Boolean.parseBoolean(expected) == c.dualIncome();
      case "children_min" -> c.children() >= Integer.parseInt(expected);
      case "income_min_excl" -> c.coupleIncome() > Long.parseLong(expected);
      case "income_max" -> c.coupleIncome() <= Long.parseLong(expected);
      case "price_min_excl" -> c.price() > Long.parseLong(expected);
      case "price_max" -> c.price() <= Long.parseLong(expected);
      case "area_min_excl" -> c.area() != null && c.area() > Double.parseDouble(expected);
      case "area_max" -> c.area() != null && c.area() <= Double.parseDouble(expected);
      case "maturity" -> c.maturity() != null && c.maturity() == Integer.parseInt(expected);
      default -> false; // 모르는 키는 맞지 않는 것으로 본다(승인 단계에서 걸러진다).
    };
  }

  private static boolean anyOf(String expected, String actual) {
    if (actual == null) return false;
    for (var option : expected.split(",")) if (option.trim().equals(actual)) return true;
    return false;
  }
}
