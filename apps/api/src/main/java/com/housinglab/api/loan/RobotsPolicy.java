package com.housinglab.api.loan;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * robots.txt 해석(RFC 9309 기준 단순 구현). 우리 에이전트 이름 그룹이 있으면 그것을, 없으면 * 그룹을 쓴다.
 * 가장 긴 경로가 이기고, 길이가 같으면 Allow 가 이긴다. '*'·'$' 패턴을 지원한다.
 */
public final class RobotsPolicy {
  record Line(boolean allow, String pattern) {}

  private final List<Line> lines;

  private RobotsPolicy(List<Line> lines) {
    this.lines = lines;
  }

  public static RobotsPolicy allowAll() { return new RobotsPolicy(List.of()); }

  /** robots.txt 를 받을 수 없을 때(5xx 등) 쓰는 보수적 정책. */
  public static RobotsPolicy disallowAll() { return new RobotsPolicy(List.of(new Line(false, "/"))); }

  public static RobotsPolicy parse(String text, String agent) {
    String me = agent.toLowerCase(Locale.ROOT);
    List<Line> mine = new ArrayList<>();
    List<Line> star = new ArrayList<>();
    boolean foundMine = false;
    List<String> groupAgents = new ArrayList<>();
    boolean inRules = false;
    for (String raw : text.split("\\R")) {
      String line = raw.replaceAll("#.*", "").trim();
      if (line.isEmpty()) continue;
      int colon = line.indexOf(':');
      if (colon < 0) continue;
      String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
      String value = line.substring(colon + 1).trim();
      if (key.equals("user-agent")) {
        if (inRules) { groupAgents = new ArrayList<>(); inRules = false; }
        groupAgents.add(value.toLowerCase(Locale.ROOT));
      } else if (key.equals("allow") || key.equals("disallow")) {
        inRules = true;
        if (key.equals("disallow") && value.isEmpty()) continue; // "Disallow:" = 모두 허용
        var rule = new Line(key.equals("allow"), value);
        for (String a : groupAgents) {
          if (!a.equals("*") && me.contains(a)) { mine.add(rule); foundMine = true; }
          else if (a.equals("*")) star.add(rule);
        }
      }
    }
    return new RobotsPolicy(foundMine ? mine : star);
  }

  public boolean allowed(String path) {
    String p = path == null || path.isEmpty() ? "/" : path;
    Line best = null;
    for (var line : lines) {
      if (!matches(line.pattern(), p)) continue;
      if (best == null || line.pattern().length() > best.pattern().length()
          || (line.pattern().length() == best.pattern().length() && line.allow())) best = line;
    }
    return best == null || best.allow();
  }

  static boolean matches(String pattern, String path) {
    boolean anchored = pattern.endsWith("$");
    String body = anchored ? pattern.substring(0, pattern.length() - 1) : pattern;
    var regex = new StringBuilder("^");
    for (char ch : body.toCharArray()) {
      if (ch == '*') regex.append(".*");
      else regex.append(java.util.regex.Pattern.quote(String.valueOf(ch)));
    }
    if (anchored) regex.append('$');
    return java.util.regex.Pattern.compile(regex.toString()).matcher(path).lookingAt();
  }
}
