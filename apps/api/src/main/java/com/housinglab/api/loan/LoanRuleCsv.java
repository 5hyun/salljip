package com.housinglab.api.loan;

import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 규정 시드 CSV(db/seed/loan_rules_seed.csv)와 조건 문자열("k=v;k=v")을 읽는다.
 * 같은 내용이면 항상 같은 id(이름 기반 UUID)를 만들어 DB 시드와 테스트가 같은 규정을 가리키게 한다.
 */
public final class LoanRuleCsv {
  public static final String SEED_RESOURCE = "/db/seed/loan_rules_seed.csv";

  private LoanRuleCsv() {}

  public static List<LoanRule> readSeed(String status) {
    try (var in = LoanRuleCsv.class.getResourceAsStream(SEED_RESOURCE)) {
      if (in == null) throw new IllegalStateException("시드 파일이 없습니다: " + SEED_RESOURCE);
      return parse(new java.io.InputStreamReader(in, StandardCharsets.UTF_8), status);
    } catch (IOException e) {
      throw new IllegalStateException("시드 파일을 읽지 못했습니다: " + e.getMessage(), e);
    }
  }

  public static List<LoanRule> parse(Reader reader, String status) throws IOException {
    var rows = new ArrayList<LoanRule>();
    var buffered = new BufferedReader(reader);
    String line;
    boolean header = false;
    int lineNo = 0;
    while ((line = buffered.readLine()) != null) {
      lineNo++;
      if (line.isBlank() || line.startsWith("#")) continue;
      var c = splitCsv(line);
      if (!header) {
        header = true;
        continue;
      }
      try {
        var product = Product.valueOf(c.get(0).trim());
        var item = Item.valueOf(c.get(1).trim());
        var num = blank(c.get(2)) ? null : new BigDecimal(c.get(2).trim());
        var text = blank(c.get(3)) ? null : c.get(3).trim();
        var conditions = parseConditions(c.get(5));
        var from = LocalDate.parse(c.get(6).trim());
        var to = blank(c.get(7)) ? null : LocalDate.parse(c.get(7).trim());
        var published = blank(c.get(9)) ? null : LocalDate.parse(c.get(9).trim());
        validate(item, num, text);
        rows.add(new LoanRule(stableId(product, item, conditions, from, num, text), product, item, num, text,
            blank(c.get(4)) ? null : c.get(4).trim(), conditions, from, to, c.get(8).trim(), published, 1, status,
            c.size() > 10 ? c.get(10).trim() : null));
      } catch (RuntimeException e) {
        throw new IllegalArgumentException(lineNo + "행: " + e.getMessage(), e);
      }
    }
    return rows;
  }

  public static void validate(Item item, BigDecimal num, String text) {
    if (num == null && text == null) throw new IllegalArgumentException(item + " 값이 비었습니다.");
    if (num != null && !item.accepts(num)) throw new IllegalArgumentException(item + " 값이 허용 범위를 벗어났습니다: " + num);
  }

  /** "region_class=REGULATED;home=NONE,ONE" → 정렬된 맵. 모르는 키는 거부한다. */
  public static Map<String, String> parseConditions(String text) {
    var map = new TreeMap<String, String>();
    if (text == null || text.isBlank()) return map;
    for (var part : text.split(";")) {
      if (part.isBlank()) continue;
      var kv = part.split("=", 2);
      if (kv.length != 2) throw new IllegalArgumentException("조건 형식이 잘못됐습니다: " + part);
      var key = kv[0].trim();
      if (!LoanRule.CONDITION_KEYS.contains(key)) throw new IllegalArgumentException("모르는 조건 키: " + key);
      map.put(key, kv[1].trim());
    }
    return map;
  }

  public static String conditionsToJson(Map<String, String> conditions) {
    var sb = new StringBuilder("{");
    var first = true;
    for (var e : new TreeMap<>(conditions).entrySet()) {
      if (!first) sb.append(',');
      first = false;
      sb.append('"').append(escape(e.getKey())).append("\":\"").append(escape(e.getValue())).append('"');
    }
    return sb.append('}').toString();
  }

  public static UUID stableId(Product product, Item item, Map<String, String> conditions, LocalDate from, BigDecimal num, String text) {
    var key = product + "|" + item + "|" + conditionsToJson(conditions) + "|" + from + "|"
        + (num == null ? "" : num.stripTrailingZeros().toPlainString()) + "|" + (text == null ? "" : text);
    return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
  }

  private static String escape(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static boolean blank(String s) { return s == null || s.isBlank(); }

  static List<String> splitCsv(String line) {
    var cells = new ArrayList<String>();
    var current = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (quoted) {
        if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { current.append('"'); i++; }
        else if (ch == '"') quoted = false;
        else current.append(ch);
      } else if (ch == '"') quoted = true;
      else if (ch == ',') { cells.add(current.toString()); current.setLength(0); }
      else current.append(ch);
    }
    cells.add(current.toString());
    while (cells.size() < 11) cells.add("");
    return cells;
  }
}
