package com.housinglab.api.share;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 공유 카드. 결과 요약만 저장한다.
 * - 가진 돈·대출 가정은 사용자가 "금액 보이기"를 고른 경우(showAmounts=true)에만 남긴다.
 * - 소득·보유 자산은 어떤 경우에도 저장하지 않는다(대출 계산기 원칙).
 */
@Service
public class ShareService {
  static final JsonMapper JSON = JsonMapper.builder().build();
  static final int MAX_BYTES = 8 * 1024;
  static final int TTL_DAYS = 180;
  static final Set<String> KINDS = Set.of("THEN", "COMPARE", "COMPLEX");
  // 순자산·이익 금액도 가진 돈을 거꾸로 알 수 있어 같이 숨긴다(비율만 남김).
  static final Set<String> AMOUNT_KEYS = Set.of("equityKrw", "loanKrw", "cashKrw", "finalNetWorthKrw", "gainKrw");
  static final Set<String> NEVER_KEYS = Set.of("incomeKrw", "applicantKrw", "spouseKrw", "netAssetsKrw", "assetsKrw", "income");
  private static final char[] ALPHABET = "23456789abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
  private final SecureRandom random = new SecureRandom();
  private final JdbcTemplate jdbc;
  private final Map<String, int[]> rate = new ConcurrentHashMap<>();

  public ShareService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public record Share(String id, String kind, JsonNode payload, Instant createdAt) {}

  public String create(String kind, JsonNode payload, String clientKey) {
    if (!KINDS.contains(kind)) throw new IllegalArgumentException("kind는 THEN, COMPARE, COMPLEX 중 하나예요.");
    if (payload == null || !payload.isObject()) throw new IllegalArgumentException("공유할 내용이 비어 있어요.");
    limit(clientKey);
    ObjectNode clean = sanitize((ObjectNode) payload.deepCopy());
    String json = JSON.writeValueAsString(clean);
    if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) throw new IllegalArgumentException("공유 내용이 너무 커요.");
    String id = newId();
    jdbc.update("INSERT INTO share_cards(id, kind, payload, expires_at) VALUES (?, ?, CAST(? AS JSONB), ?)",
        id, kind, json, Timestamp.from(Instant.now().plus(TTL_DAYS, ChronoUnit.DAYS)));
    return id;
  }

  public Optional<Share> find(String id) {
    if (id == null || !id.matches("[A-Za-z0-9]{6,12}")) return Optional.empty();
    return jdbc.query("SELECT id, kind, payload::text, created_at FROM share_cards WHERE id = ? AND expires_at > now()",
        (rs, i) -> new Share(rs.getString(1), rs.getString(2), JSON.readTree(rs.getString(3)), rs.getTimestamp(4).toInstant()), id)
        .stream().findFirst();
  }

  /** 개인 금액을 지운다. 중첩된 객체도 모두 훑는다. */
  static ObjectNode sanitize(ObjectNode node) {
    boolean showAmounts = node.path("showAmounts").asBoolean(false);
    strip(node, showAmounts);
    return node;
  }

  private static void strip(JsonNode node, boolean showAmounts) {
    if (node instanceof ObjectNode obj) {
      for (String key : NEVER_KEYS) obj.remove(key);
      if (!showAmounts) for (String key : AMOUNT_KEYS) obj.remove(key);
      obj.values().forEach(child -> strip(child, showAmounts));
    } else if (node.isArray()) {
      node.forEach(child -> strip(child, showAmounts));
    }
  }

  private String newId() {
    var sb = new StringBuilder(10);
    for (int i = 0; i < 10; i++) sb.append(ALPHABET[random.nextInt(ALPHABET.length)]);
    return sb.toString();
  }

  /** 한 클라이언트가 1분에 20개까지. */
  void limit(String clientKey) {
    long minute = Instant.now().getEpochSecond() / 60;
    int[] slot = rate.compute(clientKey == null ? "?" : clientKey, (k, v) -> v == null || v[0] != (int) minute ? new int[] {(int) minute, 0} : v);
    if (++slot[1] > 20) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤에 다시 시도해 주세요.");
    if (rate.size() > 10_000) rate.clear();
  }

  @org.springframework.scheduling.annotation.Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
  void purge() {
    jdbc.update("DELETE FROM share_cards WHERE expires_at <= now()");
  }
}
