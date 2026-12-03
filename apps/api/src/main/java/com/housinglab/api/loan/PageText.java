package com.housinglab.api.loan;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** HTML → 비교용 텍스트, 해시, 줄 단위 변경 내용. */
public final class PageText {
  private static final Pattern DROP = Pattern.compile("(?is)<(script|style|noscript|svg|head)[^>]*>.*?</\\1>|<!--.*?-->");
  private static final Pattern BLOCK = Pattern.compile("(?i)</?(p|div|br|li|tr|h[1-6]|table|section|article|ul|ol|dt|dd)[^>]*>");
  private static final Pattern CELL = Pattern.compile("(?i)</?(td|th)[^>]*>");
  private static final Pattern TAG = Pattern.compile("<[^>]+>");
  /** 방문자 수·날짜 시각·세션 토큰처럼 매번 바뀌어 거짓 변경을 만드는 줄. */
  private static final Pattern NOISE = Pattern.compile("(?i)(조회수|방문자|today|현재 시각|csrf|jsessionid|\\d{2}:\\d{2}:\\d{2})");

  private PageText() {}

  public static String fromHtml(String html) {
    String s = DROP.matcher(html).replaceAll(" ");
    s = BLOCK.matcher(s).replaceAll("\n");
    s = CELL.matcher(s).replaceAll(" | ");
    s = TAG.matcher(s).replaceAll(" ");
    s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
    var out = new StringBuilder();
    for (String line : s.split("\\R")) {
      String t = line.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\s*\\|(\\s*\\|)*\\s*", " | ").trim();
      t = t.replaceAll("^\\|\\s*", "").replaceAll("\\s*\\|$", "").trim();
      if (t.isEmpty() || t.equals("|") || NOISE.matcher(t).find()) continue;
      out.append(t).append('\n');
    }
    return out.toString();
  }

  public static String sha256(String text) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** 순서 무시 줄 단위 비교. "- " 사라진 줄, "+ " 새 줄. 최대 maxLines 줄. */
  public static String diff(String before, String after, int maxLines) {
    if (before == null) return null;
    var old = new LinkedHashSet<>(List.of(before.split("\n")));
    var now = new LinkedHashSet<>(List.of(after.split("\n")));
    var lines = new ArrayList<String>();
    for (String l : old) if (!now.contains(l) && !l.isBlank()) lines.add("- " + l);
    for (String l : now) if (!old.contains(l) && !l.isBlank()) lines.add("+ " + l);
    if (lines.size() > maxLines) {
      int more = lines.size() - maxLines;
      lines = new ArrayList<>(lines.subList(0, maxLines));
      lines.add("… " + more + "줄 더");
    }
    return String.join("\n", lines);
  }

  /** 공백 차이를 무시하고 인용문이 원문에 그대로 있는지 확인한다. */
  public static boolean containsQuote(String text, String quote) {
    if (text == null || quote == null) return false;
    String q = squash(quote);
    return q.length() >= 8 && squash(text).contains(q);
  }

  static String squash(String s) {
    return s.replaceAll("\\s+", "").replace("|", "");
  }
}
