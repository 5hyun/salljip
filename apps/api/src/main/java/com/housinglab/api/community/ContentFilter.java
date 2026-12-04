package com.housinglab.api.community;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 결정적 규칙 기반 검사. LLM을 쓰지 않는다.
 * 1) 집값 담합 유도 문구 → 즉시 숨김 + 자동 신고(운영자 검토)
 * 2) 동·호수 같은 개인 위치 정보 → 저장 전에 가린다
 */
public final class ContentFilter {
  private ContentFilter() {}

  record Rule(String code, Pattern pattern) {}

  static final String PRICE = "(\\d+(\\.\\d+)?\\s*억|\\d[\\d,]*\\s*만)";
  static final List<Rule> COLLUSION = List.of(
      new Rule("PRICE_FLOOR", Pattern.compile(PRICE + "\\s*(원)?\\s*(밑|아래|이하|미만)(으로|로)?\\s*(는|은)?\\s*(절대\\s*)?(내놓|팔|매도|거래하)지")),
      new Rule("PRICE_FLOOR", Pattern.compile(PRICE + "\\s*(원)?\\s*(이상|넘게)(으로|로)?\\s*(만\\s*)?(내놓|팔|매도|올려)(읍시다|아요|자|야)")),
      // "담합은 신고 대상이에요" 같은 경고 글은 통과시키고, 함께 하자는 말만 잡는다
      new Rule("COLLUSION_WORD", Pattern.compile("담합\\s*(을\\s*|에\\s*)?(같이|함께|동참|합시다|하자|해요|하죠)")),
      new Rule("ASKING_PRICE", Pattern.compile("호가\\s*(를\\s*)?(올립시다|올리자|올려요|올려야|지킵시다|지키자|지켜요|지켜야|유지합시다|유지해요|유지하자)")),
      new Rule("BROKER_BOYCOTT", Pattern.compile("[가-힣A-Za-z0-9]+\\s*(부동산|공인중개사|중개사무소)\\s*(은|는|에)?\\s*(가지\\s*마|이용\\s*하지\\s*마|불매|거래\\s*하지\\s*마)")),
      new Rule("BROKER_BOYCOTT", Pattern.compile("(부동산|중개사)\\s*불매")),
      new Rule("LOW_PRICE_BLAME", Pattern.compile("(싸게|낮게)\\s*(판|내놓은)\\s*(집|사람|세대)\\s*(찾|색출|신상)")));

  static final Pattern UNIT = Pattern.compile("(\\d{1,4})\\s*동\\s*(\\d{1,4})\\s*호");
  static final Pattern HO_ONLY = Pattern.compile("(?<![가-힣])(\\d{3,4})\\s*호(?![가-힣])");
  static final Pattern PHONE = Pattern.compile("01[016789][-\\s.]?\\d{3,4}[-\\s.]?\\d{4}");

  public static Optional<String> collusion(String text) {
    if (text == null) return Optional.empty();
    String t = text.replaceAll("\\s+", " ");
    for (var r : COLLUSION) if (r.pattern().matcher(t).find()) return Optional.of(r.code());
    return Optional.empty();
  }

  /** 동·호수와 전화번호를 가린다. */
  public static String maskPersonal(String text) {
    if (text == null) return null;
    String t = UNIT.matcher(text).replaceAll("○○동 ○○호");
    t = HO_ONLY.matcher(t).replaceAll("○○호");
    return PHONE.matcher(t).replaceAll("010-****-****");
  }
}
