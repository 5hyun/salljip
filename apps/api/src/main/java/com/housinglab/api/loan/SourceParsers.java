package com.housinglab.api.loan;

import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/**
 * 공식 오픈API 응답 → 규정 draft. 숫자는 응답에서 그대로 옮기며 LLM 을 거치지 않는다.
 * 여기서 만든 규정도 draft 일 뿐이고 관리자 승인 전에는 계산에 쓰이지 않는다.
 */
public final class SourceParsers {
  private SourceParsers() {}

  public static final String HF_RATE_PAGE = "http://www.hf.go.kr/ko/sub01/sub01_01_04.do";
  public static final String FSS_PAGE = "https://finlife.fss.or.kr/finlife/ldng/houseMrtg/list.do?menuNo=700007";

  // ---------------------------------------------------------------- 한국주택금융공사 u-보금자리론 금리

  /**
   * apis.data.go.kr/B551408/u-loan-rate/uloan-info 응답(applyDy, interest_10y … interest_30y).
   * 시계열이 섞여 오므로 금리적용일이 가장 늦은 행만 쓴다.
   */
  public static List<LoanRule> hfUloanRates(JsonNode root) {
    var items = new ArrayList<JsonNode>();
    collect(root, "applyDy", items);
    if (items.isEmpty()) throw new IllegalArgumentException("u-보금자리론 응답에 금리 항목(applyDy)이 없습니다.");
    JsonNode latest = items.stream().max((a, b) -> text(a, "applyDy").compareTo(text(b, "applyDy"))).orElseThrow();
    var applied = LocalDate.parse(text(latest, "applyDy").replace("-", ""), DateTimeFormatter.BASIC_ISO_DATE);
    var rules = new ArrayList<LoanRule>();
    for (int maturity : new int[] {10, 15, 20, 30}) {
      String raw = text(latest, "interest_" + maturity + "y");
      if (raw.isBlank()) continue;
      var value = new BigDecimal(raw.trim()).stripTrailingZeros();
      LoanRuleCsv.validate(Item.RATE_BASE, value, null);
      Map<String, String> cond = new TreeMap<>(Map.of("maturity", String.valueOf(maturity)));
      rules.add(draft(Product.BOGEUMJARI, Item.RATE_BASE, value, null, cond, applied, HF_RATE_PAGE, applied,
          "HF 오픈API(u-보금자리론대출정보) 금리적용일 " + applied + " · " + maturity + "년"));
    }
    return rules;
  }

  // ---------------------------------------------------------------- 금융감독원 금융상품한눈에 주택담보대출

  static final Map<String, String> BANKS = new LinkedHashMap<>();
  static {
    BANKS.put("국민은행", "KB");
    BANKS.put("신한은행", "SHINHAN");
    BANKS.put("하나은행", "HANA");
    BANKS.put("우리은행", "WOORI");
    BANKS.put("농협은행", "NH");
  }

  /**
   * finlife mortgageLoanProductsSearch 응답. 5대 은행 · 아파트(A) · 분할상환(D) 옵션의 전월 취급 평균금리를
   * 은행·금리방식(C 변동 / F 고정)별로 평균 낸다. 최저·최고는 범위로 함께 남긴다.
   */
  public static List<LoanRule> fssMortgageRates(JsonNode root) {
    JsonNode result = root.path("result");
    String err = text(result, "err_cd");
    if (!err.isEmpty() && !err.equals("000")) throw new IllegalArgumentException("금감원 API 오류: " + err + " " + text(result, "err_msg"));
    var bankByCo = new java.util.HashMap<String, String>();
    for (JsonNode base : result.path("baseList")) {
      String name = text(base, "kor_co_nm");
      for (var e : BANKS.entrySet()) if (name.contains(e.getKey())) bankByCo.put(text(base, "fin_co_no"), e.getValue());
    }
    record Acc(List<BigDecimal> avg, List<BigDecimal> min, List<BigDecimal> max, String[] month) {}
    var acc = new TreeMap<String, Acc>();
    for (JsonNode opt : result.path("optionList")) {
      String bank = bankByCo.get(text(opt, "fin_co_no"));
      if (bank == null || !text(opt, "mrtg_type").equals("A") || !text(opt, "rpay_type").equals("D")) continue;
      String type = switch (text(opt, "lend_rate_type")) {
        case "C" -> "VARIABLE";
        case "F" -> "FIXED";
        default -> null;
      };
      if (type == null) continue;
      var a = acc.computeIfAbsent(bank + "|" + type, k -> new Acc(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new String[] {""}));
      number(opt, "lend_rate_avg").ifPresent(a.avg()::add);
      number(opt, "lend_rate_min").ifPresent(a.min()::add);
      number(opt, "lend_rate_max").ifPresent(a.max()::add);
      String month = text(opt, "dcls_month");
      if (month.compareTo(a.month()[0]) > 0) a.month()[0] = month;
    }
    var rules = new ArrayList<LoanRule>();
    for (var e : acc.entrySet()) {
      var a = e.getValue();
      if (a.avg().isEmpty() || a.month()[0].length() != 6) continue;
      var avg = a.avg().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
          .divide(BigDecimal.valueOf(a.avg().size()), 2, RoundingMode.HALF_UP).stripTrailingZeros();
      LoanRuleCsv.validate(Item.BANK_RATE, avg, null);
      var min = a.min().stream().min(BigDecimal::compareTo).orElse(avg).stripTrailingZeros();
      var max = a.max().stream().max(BigDecimal::compareTo).orElse(avg).stripTrailingZeros();
      String[] key = e.getKey().split("\\|");
      String month = a.month()[0];
      var from = LocalDate.of(Integer.parseInt(month.substring(0, 4)), Integer.parseInt(month.substring(4)), 1);
      String text = "min=" + min.toPlainString() + ";max=" + max.toPlainString() + ";month=" + month + ";products=" + a.avg().size();
      Map<String, String> cond = new TreeMap<>(Map.of("bank", key[0], "rate_type", key[1]));
      rules.add(draft(Product.BANK, Item.BANK_RATE, avg, text, cond, from, FSS_PAGE, from,
          "금감원 금융상품한눈에 " + month + " 공시 · 아파트·분할상환 · 전월 취급 평균금리의 상품 평균"));
    }
    return rules;
  }

  // ---------------------------------------------------------------- 공통

  static LoanRule draft(Product p, Item item, BigDecimal num, String text, Map<String, String> cond, LocalDate from, String url,
      LocalDate published, String note) {
    return new LoanRule(LoanRuleCsv.stableId(p, item, cond, from, num, text), p, item, num, text, "%", cond, from, null, url,
        published, 1, "draft", note);
  }

  static void collect(JsonNode node, String field, List<JsonNode> out) {
    if (node == null) return;
    if (node.isObject()) {
      if (node.has(field)) out.add(node);
      for (var child : node.values()) collect(child, field, out);
    } else if (node.isArray()) {
      for (var child : node) collect(child, field, out);
    }
  }

  static String text(JsonNode node, String field) {
    JsonNode v = node.path(field);
    return v.isMissingNode() || v.isNull() ? "" : v.asString().trim();
  }

  static java.util.Optional<BigDecimal> number(JsonNode node, String field) {
    String v = text(node, field);
    try {
      return v.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(new BigDecimal(v));
    } catch (NumberFormatException e) {
      return java.util.Optional.empty();
    }
  }
}
