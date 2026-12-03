package com.housinglab.api.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LoanBatchTest {

  // ---------------------------------------------------------------- robots.txt

  @Test
  void robotsLongestMatchAndAgentGroups() {
    var txt = """
        User-agent: Yeti
        Disallow: /

        User-agent: *
        Disallow: /portal/file/
        Allow: /portal/file/public$
        Disallow: /*.pdf$
        """;
    var star = RobotsPolicy.parse(txt, "salljip-loan-monitor/1.0");
    assertThat(star.allowed("/ko/sub01/sub01_01_04.do")).isTrue();
    assertThat(star.allowed("/portal/file/a.hwp")).isFalse();
    assertThat(star.allowed("/portal/file/public")).isTrue();
    assertThat(star.allowed("/docs/x.pdf")).isFalse();
    assertThat(RobotsPolicy.parse(txt, "Yeti/1.0").allowed("/anything")).isFalse();
    assertThat(RobotsPolicy.parse("User-agent: *\nDisallow: /", "x").allowed("/compare/loan_search.php")).isFalse(); // 은행연합회
    assertThat(RobotsPolicy.parse("User-agent: *\nDisallow:", "x").allowed("/")).isTrue();
  }

  // ---------------------------------------------------------------- 페이지 텍스트·diff

  @Test
  void pageTextDropsScriptsAndNoiseAndDiffsLines() {
    var before = PageText.fromHtml("<html><head><title>t</title></head><body><script>var x=1</script>"
        + "<table><tr><th>구분</th><td>LTV 70%</td></tr></table><p>조회수 123</p><p>대출한도 4억원</p></body></html>");
    assertThat(before).contains("구분 | LTV 70%").contains("대출한도 4억원").doesNotContain("var x").doesNotContain("조회수");
    var after = before.replace("4억원", "3.6억원");
    var diff = PageText.diff(before, after, 10);
    assertThat(diff).contains("- 대출한도 4억원").contains("+ 대출한도 3.6억원");
    assertThat(PageText.diff(null, after, 10)).isNull();
    assertThat(PageText.sha256(before)).isNotEqualTo(PageText.sha256(after));
  }

  // ---------------------------------------------------------------- 공식 API 파서

  @Test
  void hfUloanPicksLatestApplyDate() {
    var json = """
        {"response":{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."},
         "body":{"items":{"item":[
           {"applyDy":"20261101","interest_10y":"5.00","interest_15y":"5.10","interest_20y":"5.15","interest_30y":"5.20"},
           {"applyDy":"20261109","interest_10y":"5.10","interest_15y":"5.20","interest_20y":"5.25","interest_30y":"5.30"}]},
         "numOfRows":10,"pageNo":1,"totalCount":2}}}""";
    var rules = SourceParsers.hfUloanRates(LoanRuleRepository.JSON.readTree(json));
    assertThat(rules).hasSize(4).allSatisfy(r -> {
      assertThat(r.product()).isEqualTo(Product.BOGEUMJARI);
      assertThat(r.item()).isEqualTo(Item.RATE_BASE);
      assertThat(r.status()).isEqualTo("draft");
      assertThat(r.effectiveFrom()).isEqualTo(LocalDate.parse("2026-11-09"));
    });
    assertThat(rules.get(3).conditions()).isEqualTo(Map.of("maturity", "30"));
    assertThat(rules.get(3).valueNum()).isEqualByComparingTo("5.30");
    // 시드의 30년 행(2026-11-09, 5.3)과 같은 내용 → 같은 id 라 중복 draft 가 생기지 않는다
    var seed30 = LoanRuleCsv.readSeed("draft").stream()
        .filter(r -> r.product() == Product.BOGEUMJARI && r.item() == Item.RATE_BASE && "30".equals(r.conditions().get("maturity")))
        .findFirst().orElseThrow();
    assertThat(rules.get(3).id()).isEqualTo(seed30.id());
  }

  @Test
  void hfUloanRejectsUnexpectedShape() {
    assertThatThrownBy(() -> SourceParsers.hfUloanRates(LoanRuleRepository.JSON.readTree("{\"response\":{\"header\":{\"resultCode\":\"30\"}}}")))
        .isInstanceOf(IllegalArgumentException.class);
    var bad = "{\"items\":[{\"applyDy\":\"20261109\",\"interest_10y\":\"55.0\"}]}";
    assertThatThrownBy(() -> SourceParsers.hfUloanRates(LoanRuleRepository.JSON.readTree(bad))).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void fssAveragesFiveBanksApartmentInstallmentOnly() {
    var json = """
        {"result":{"err_cd":"000","err_msg":"정상","baseList":[
          {"fin_co_no":"0010927","kor_co_nm":"주식회사 국민은행","dcls_month":"202611"},
          {"fin_co_no":"0011625","kor_co_nm":"신한은행","dcls_month":"202611"},
          {"fin_co_no":"9999999","kor_co_nm":"카카오뱅크","dcls_month":"202611"}],
         "optionList":[
          {"fin_co_no":"0010927","dcls_month":"202611","mrtg_type":"A","rpay_type":"D","lend_rate_type":"C","lend_rate_min":"3.80","lend_rate_max":"5.20","lend_rate_avg":"4.11"},
          {"fin_co_no":"0010927","dcls_month":"202611","mrtg_type":"A","rpay_type":"D","lend_rate_type":"C","lend_rate_min":"3.90","lend_rate_max":"5.40","lend_rate_avg":"4.20"},
          {"fin_co_no":"0010927","dcls_month":"202611","mrtg_type":"E","rpay_type":"D","lend_rate_type":"C","lend_rate_min":"1","lend_rate_max":"9","lend_rate_avg":"9.00"},
          {"fin_co_no":"0010927","dcls_month":"202611","mrtg_type":"A","rpay_type":"S","lend_rate_type":"C","lend_rate_min":"1","lend_rate_max":"9","lend_rate_avg":"9.00"},
          {"fin_co_no":"0011625","dcls_month":"202611","mrtg_type":"A","rpay_type":"D","lend_rate_type":"F","lend_rate_min":"3.70","lend_rate_max":"4.90","lend_rate_avg":"4.05"},
          {"fin_co_no":"9999999","dcls_month":"202611","mrtg_type":"A","rpay_type":"D","lend_rate_type":"C","lend_rate_min":"3.1","lend_rate_max":"4.0","lend_rate_avg":"3.50"}]}}""";
    var rules = SourceParsers.fssMortgageRates(LoanRuleRepository.JSON.readTree(json));
    assertThat(rules).hasSize(2);
    var kb = rules.stream().filter(r -> r.conditions().get("bank").equals("KB")).findFirst().orElseThrow();
    assertThat(kb.conditions()).containsEntry("rate_type", "VARIABLE");
    assertThat(kb.valueNum()).isEqualByComparingTo("4.16"); // (4.11+4.20)/2 = 4.155 → 4.16
    assertThat(kb.valueText()).isEqualTo("min=3.8;max=5.4;month=202611;products=2");
    assertThat(kb.effectiveFrom()).isEqualTo(LocalDate.parse("2026-11-01"));
    assertThat(rules).noneSatisfy(r -> assertThat(r.conditions().get("bank")).isNull());
  }

  @Test
  void approvedFssRatesFeedBankScenario() {
    var json = """
        {"result":{"err_cd":"000","baseList":[{"fin_co_no":"1","kor_co_nm":"국민은행"},{"fin_co_no":"2","kor_co_nm":"하나은행"}],
         "optionList":[
          {"fin_co_no":"1","dcls_month":"202611","mrtg_type":"A","rpay_type":"D","lend_rate_type":"C","lend_rate_min":"3.8","lend_rate_max":"5.2","lend_rate_avg":"4.0"},
          {"fin_co_no":"2","dcls_month":"202611","mrtg_type":"A","rpay_type":"D","lend_rate_type":"C","lend_rate_min":"3.6","lend_rate_max":"5.6","lend_rate_avg":"4.2"}]}}""";
    var bankRates = SourceParsers.fssMortgageRates(LoanRuleRepository.JSON.readTree(json)).stream()
        .map(r -> new LoanRule(r.id(), r.product(), r.item(), r.valueNum(), r.valueText(), r.unit(), r.conditions(), r.effectiveFrom(),
            r.effectiveTo(), r.sourceUrl(), r.sourcePublishedAt(), 1, "approved", r.note()))
        .toList();
    var all = new java.util.ArrayList<>(LoanRuleCsv.readSeed("approved"));
    all.addAll(bankRates);
    var q = new LoanEstimatorGoldenTest.Req(); // 예상 금리 입력 없음
    var bank = new LoanEstimator(new RuleSet("x", "x", all), LocalDate.parse("2026-11-24")).estimate(q.build(), 0, null).scenarios().stream()
        .filter(s -> s.key().equals("BANK")).findFirst().orElseThrow();
    assertThat(bank.rate().appliedPercent()).isEqualByComparingTo("4.10");
    assertThat(bank.rate().minPercent()).isEqualByComparingTo("3.6");
    assertThat(bank.rate().maxPercent()).isEqualByComparingTo("5.6");
    assertThat(bank.rate().basis()).contains("개인 금리가 아니에요");
    assertThat(bank.status()).isEqualTo("ELIGIBLE");
  }

  // ---------------------------------------------------------------- LLM 후보 검증

  static final String PAGE = """
      주택담보대출 규제 강화 방안
      규제지역 내 무주택자의 LTV는 40%로 한다.
      시가 15억원 초과 25억원 이하 주택의 주담대 한도는 4억원으로 제한한다.
      시행일: 2026년 10월 16일
      """;

  static RuleExtraction.Candidate cand(String item, String value, Map<String, String> cond, String quote) {
    return new RuleExtraction.Candidate("BANK", item, value == null ? null : new BigDecimal(value), null, "%", cond, "2026-10-16", quote, "시험");
  }

  @Test
  void llmCandidateAcceptedOnlyWhenQuoteAndValueMatch() {
    var ok = cand("LTV_MAX", "40", Map.of("region_class", "REGULATED", "home", "NONE"), "규제지역 내 무주택자의 LTV는 40%로 한다.");
    var cap = cand("PRICE_CAP", "400000000", Map.of("price_min_excl", "1500000000", "price_max", "2500000000"),
        "시가 15억원 초과 25억원 이하 주택의 주담대 한도는 4억원으로 제한한다.");
    var invented = cand("LTV_MAX", "50", Map.of("region_class", "REGULATED"), "규제지역 내 무주택자의 LTV는 40%로 한다.");
    var fakeQuote = cand("LTV_MAX", "40", Map.of(), "규제지역 LTV는 40%로 완화한다.");
    var outOfRange = cand("LTV_MAX", "140", Map.of(), "규제지역 내 무주택자의 LTV는 40%로 한다.");
    var unknownKey = cand("LTV_MAX", "40", Map.of("credit_score", "900"), "규제지역 내 무주택자의 LTV는 40%로 한다.");
    var unknownItem = new RuleExtraction.Candidate("BANK", "MAGIC", BigDecimal.ONE, null, null, Map.of(), "2026-10-16", "LTV는 40%로", "");
    var noDate = new RuleExtraction.Candidate("BANK", "LTV_MAX", new BigDecimal("40"), null, "%", Map.of(), "곧", "규제지역 내 무주택자의 LTV는 40%로 한다.", "");
    var result = RuleExtraction.validate(List.of(ok, cap, invented, fakeQuote, outOfRange, unknownKey, unknownItem, noDate), PAGE,
        "https://www.fsc.go.kr/x", LocalDate.parse("2026-10-15"));
    assertThat(result.accepted()).hasSize(2);
    assertThat(result.accepted().get(0).rule().status()).isEqualTo("draft");
    assertThat(result.accepted().get(0).rule().note()).startsWith("LLM 추출 후보");
    assertThat(result.rejected()).hasSize(6);
    assertThat(String.join("\n", result.rejected()))
        .contains("값 50이 인용문에 없음").contains("근거 인용문이 원문에 없음").contains("허용 범위").contains("모르는 조건 키")
        .contains("모르는 상품·항목").contains("시행일 형식 오류");
  }

  @Test
  void quoteNumberFormsInKoreanUnits() {
    assertThat(RuleExtraction.quoteMentions("한도는 6억원", new BigDecimal("600000000"))).isTrue();
    assertThat(RuleExtraction.quoteMentions("한도는 600,000,000원", new BigDecimal("600000000"))).isTrue();
    assertThat(RuleExtraction.quoteMentions("소득 7천만원 이하", new BigDecimal("70000000"))).isTrue();
    assertThat(RuleExtraction.quoteMentions("소득 7,000만원 이하", new BigDecimal("70000000"))).isTrue();
    assertThat(RuleExtraction.quoteMentions("1억 3천만원", new BigDecimal("130000000"))).isTrue();
    assertThat(RuleExtraction.quoteMentions("LTV 70%", new BigDecimal("0.7"))).isTrue();
    assertThat(RuleExtraction.quoteMentions("LTV 170%", new BigDecimal("70"))).isFalse();
    assertThat(RuleExtraction.quoteMentions("금리 3.45%", new BigDecimal("3.4"))).isFalse();
  }

  @Test
  void llmResponseParsingDropsNullConditions() {
    var content = """
        {"candidates":[{"product":"DIDIMDOL","item":"RATE_BASE","valueNum":3.5,"valueText":null,"unit":"%",
          "conditions":{"maturity":"30","bank":null},"effectiveFrom":"2026-12-01","evidenceQuote":"30년 3.50%","note":""}]}""";
    var list = LlmRuleExtractor.parseCandidates(content);
    assertThat(list).hasSize(1);
    assertThat(list.getFirst().conditions()).isEqualTo(Map.of("maturity", "30"));
    assertThat(LlmRuleExtractor.parseCandidates("{\"candidates\":[]}")).isEmpty();
    assertThat(RuleExtraction.relevant("+ 디딤돌대출 금리 0.2%p 인상")).isTrue();
    assertThat(RuleExtraction.relevant("+ 채용 공고")).isFalse();
  }

  @Test
  void llmDisabledWithoutKey() throws Exception {
    var llm = new LlmRuleExtractor("", "m", com.housinglab.api.usage.ApiUsageRecorder.disabled());
    assertThat(llm.enabled()).isFalse();
    assertThat(llm.extract("x", "diff", "text")).isEmpty();
  }

  // ---------------------------------------------------------------- 영향 미리보기

  @Test
  void previewShowsWhichPersonasChange() {
    var approved = LoanRuleCsv.readSeed("approved");
    var base = new RuleSet("5", "h", approved);
    var newRate = new LoanRule(java.util.UUID.randomUUID(), Product.DIDIMDOL, Item.RATE_BASE, new BigDecimal("3.95"), null, "%",
        new java.util.TreeMap<>(Map.of("income_min_excl", "40000000", "income_max", "70000000", "maturity", "30")),
        LocalDate.parse("2026-11-24"), null, "https://nhuf.molit.go.kr/", null, 1, "draft", "시험");
    var personas = AdminLoanController.preview(base, List.of(newRate), LocalDate.parse("2026-11-24"));
    assertThat(personas).hasSize(LoanPersonas.ALL.size());
    var single = personas.stream().filter(p -> p.key().equals("SEOUL_SINGLE")).findFirst().orElseThrow();
    assertThat(single.changed()).contains("DIDIMDOL");
    var didimdolAfter = single.after().stream().filter(c -> c.scenario().equals("DIDIMDOL")).findFirst().orElseThrow();
    assertThat(didimdolAfter.ratePercent()).isEqualByComparingTo("3.95");
    var highPrice = personas.stream().filter(p -> p.key().equals("SEOUL_HIGH_PRICE")).findFirst().orElseThrow();
    assertThat(highPrice.changed()).doesNotContain("DIDIMDOL"); // 디딤돌 대상이 아니라 그대로
  }
}
