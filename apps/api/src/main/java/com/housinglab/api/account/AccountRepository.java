package com.housinglab.api.account;

import static com.housinglab.api.account.AccountModels.*;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class AccountRepository {
  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String USER_COLUMNS = "id, provider, nickname, agreed_at, marketing_opt_in, easy_language, large_text, alerts_enabled, show_complex_badge, community_status, created_at";
  private final JdbcTemplate jdbc;

  public AccountRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  static User user(ResultSet rs) throws SQLException {
    return new User(rs.getString("id"), rs.getString("provider"), rs.getString("nickname"), rs.getTimestamp("agreed_at") != null,
        rs.getBoolean("marketing_opt_in"), rs.getBoolean("easy_language"), rs.getBoolean("large_text"), rs.getBoolean("alerts_enabled"),
        rs.getBoolean("show_complex_badge"), rs.getString("community_status"), rs.getTimestamp("created_at").toInstant());
  }

  public Optional<User> findById(String id) {
    return jdbc.query("SELECT " + USER_COLUMNS + " FROM app_users WHERE id = ?::uuid", (rs, i) -> user(rs), id).stream().findFirst();
  }

  public Optional<User> findBySubject(String provider, String subjectHash) {
    return jdbc.query("SELECT " + USER_COLUMNS + " FROM app_users WHERE provider = ? AND subject_hash = ?", (rs, i) -> user(rs), provider, subjectHash)
        .stream().findFirst();
  }

  public User create(String provider, String subjectHash, String nickname) {
    var id = UUID.randomUUID();
    jdbc.update("INSERT INTO app_users(id, provider, subject_hash, nickname) VALUES (?, ?, ?, ?)", id, provider, subjectHash, nickname);
    return findById(id.toString()).orElseThrow();
  }

  public void agree(String userId, boolean marketing, String nickname) {
    jdbc.update("""
        UPDATE app_users SET terms_version = ?, privacy_version = ?, agreed_at = now(), marketing_opt_in = ?, nickname = ?
         WHERE id = ?::uuid""", AccountSettings.TERMS_VERSION, AccountSettings.PRIVACY_VERSION, marketing, nickname, userId);
  }

  public void updateSettings(String userId, SettingsRequest r, String nickname) {
    jdbc.update("""
        UPDATE app_users SET
          easy_language = COALESCE(?, easy_language), large_text = COALESCE(?, large_text),
          marketing_opt_in = COALESCE(?, marketing_opt_in), alerts_enabled = COALESCE(?, alerts_enabled),
          show_complex_badge = COALESCE(?, show_complex_badge), nickname = COALESCE(?, nickname)
         WHERE id = ?::uuid""", r.easyLanguage(), r.largeText(), r.marketingOptIn(), r.alertsEnabled(), r.showComplexBadge(), nickname, userId);
  }

  // ---------------------------------------------------------------- 세션

  public void insertSession(String tokenHash, String userId, Instant expires) {
    jdbc.update("INSERT INTO user_sessions(token_hash, user_id, expires_at) VALUES (?, ?::uuid, ?)", tokenHash, userId, Timestamp.from(expires));
  }

  public record SessionRow(String userId, Instant expiresAt) {}

  public Optional<SessionRow> session(String tokenHash) {
    return jdbc.query("SELECT user_id, expires_at FROM user_sessions WHERE token_hash = ?",
        (rs, i) -> new SessionRow(rs.getString(1), rs.getTimestamp(2).toInstant()), tokenHash).stream().findFirst();
  }

  public void extendSession(String tokenHash, Instant expires) {
    jdbc.update("UPDATE user_sessions SET expires_at = ? WHERE token_hash = ?", Timestamp.from(expires), tokenHash);
  }

  public void deleteSession(String tokenHash) {
    jdbc.update("DELETE FROM user_sessions WHERE token_hash = ?", tokenHash);
  }

  public int purgeExpired() {
    jdbc.update("DELETE FROM oauth_states WHERE created_at < now() - interval '10 minutes'");
    jdbc.update("DELETE FROM identity_verification_requests WHERE created_at < now() - interval '1 day'");
    return jdbc.update("DELETE FROM user_sessions WHERE expires_at < now()");
  }

  // ---------------------------------------------------------------- OAuth state

  public record OAuthState(String provider, String codeVerifier, String nonce, String returnTo) {}

  public void saveState(String state, String provider, String verifier, String nonce, String returnTo) {
    jdbc.update("INSERT INTO oauth_states(state, provider, code_verifier, nonce, return_to) VALUES (?, ?, ?, ?, ?)", state, provider, verifier, nonce, returnTo);
  }

  /** 한 번만 쓴다(읽으면서 지움). 10분 지난 것은 무효. */
  public Optional<OAuthState> consumeState(String state) {
    var found = jdbc.query("""
        DELETE FROM oauth_states WHERE state = ? AND created_at > now() - interval '10 minutes'
        RETURNING provider, code_verifier, nonce, return_to""",
        (rs, i) -> new OAuthState(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), state);
    return found.stream().findFirst();
  }

  // ---------------------------------------------------------------- 저장 데이터

  public List<String> favorites(String userId) {
    return jdbc.queryForList("SELECT building_id::text FROM user_favorites WHERE user_id = ?::uuid ORDER BY created_at DESC", String.class, userId);
  }

  public void addFavorite(String userId, String buildingId) {
    jdbc.update("INSERT INTO user_favorites(user_id, building_id) VALUES (?::uuid, ?::uuid) ON CONFLICT DO NOTHING", userId, buildingId);
  }

  public void removeFavorite(String userId, String buildingId) {
    jdbc.update("DELETE FROM user_favorites WHERE user_id = ?::uuid AND building_id = ?::uuid", userId, buildingId);
  }

  public List<CompareList> compareLists(String userId) {
    return jdbc.query("SELECT id, building_ids, created_at FROM user_compare_lists WHERE user_id = ?::uuid ORDER BY created_at DESC",
        (rs, i) -> new CompareList(rs.getString(1), uuidList(rs.getArray(2)), rs.getTimestamp(3).toInstant()), userId);
  }

  public String addCompareList(String userId, List<String> ids) {
    var id = UUID.randomUUID();
    jdbc.update(con -> {
      var ps = con.prepareStatement("INSERT INTO user_compare_lists(id, user_id, building_ids) VALUES (?, ?::uuid, ?)");
      ps.setObject(1, id);
      ps.setString(2, userId);
      ps.setArray(3, con.createArrayOf("uuid", ids.stream().map(UUID::fromString).toArray()));
      return ps;
    });
    return id.toString();
  }

  public void removeCompareList(String userId, String id) {
    jdbc.update("DELETE FROM user_compare_lists WHERE user_id = ?::uuid AND id = ?::uuid", userId, id);
  }

  static List<String> uuidList(Array array) throws SQLException {
    var out = new ArrayList<String>();
    for (Object o : (Object[]) array.getArray()) out.add(o.toString());
    return out;
  }

  public List<SavedResult> savedResults(String userId) {
    return jdbc.query("SELECT id, kind, title, params_json::text, created_at FROM user_saved_results WHERE user_id = ?::uuid ORDER BY created_at DESC LIMIT 100",
        (rs, i) -> new SavedResult(rs.getString(1), rs.getString(2), rs.getString(3),
            JSON.readValue(rs.getString(4), new TypeReference<Map<String, Object>>() {}), rs.getTimestamp(5).toInstant()), userId);
  }

  public String saveResult(String userId, String kind, String title, Map<String, Object> params) {
    var id = UUID.randomUUID();
    jdbc.update("INSERT INTO user_saved_results(id, user_id, kind, title, params_json) VALUES (?, ?::uuid, ?, ?, CAST(? AS JSONB))",
        id, userId, kind, title, JSON.writeValueAsString(params));
    return id.toString();
  }

  public void removeSavedResult(String userId, String id) {
    jdbc.update("DELETE FROM user_saved_results WHERE user_id = ?::uuid AND id = ?::uuid", userId, id);
  }

  public List<Map<String, Object>> buildingNames(List<String> ids) {
    return jdbc.query(con -> {
      var ps = con.prepareStatement("SELECT id::text AS id, canonical_name AS name, region_code AS \"regionCode\" FROM buildings WHERE id = ANY(?)");
      ps.setArray(1, con.createArrayOf("uuid", ids.stream().map(UUID::fromString).toArray()));
      return ps;
    }, (rs, i) -> Map.<String, Object>of("id", rs.getString(1), "name", rs.getString(2), "regionCode", rs.getString(3)));
  }

  public int count(String table, String userId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id = ?::uuid", Integer.class, userId);
    return n == null ? 0 : n;
  }

  public int countAuthored(String table, String userId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE author_id = ?::uuid", Integer.class, userId);
    return n == null ? 0 : n;
  }

  /**
   * 회원 탈퇴: 계정 행을 지우면 세션·관심 단지·비교·저장 결과·알림·인증 기록이 함께 지워진다(ON DELETE CASCADE).
   * 커뮤니티 글·댓글은 다른 사람의 대화가 끊기지 않게 본문만 남기고 작성자를 "탈퇴한 회원"으로 바꾼다.
   */
  public void deleteUser(String userId) {
    jdbc.update("UPDATE community_posts SET author_nickname = '탈퇴한 회원', author_badge_building_id = NULL WHERE author_id = ?::uuid", userId);
    jdbc.update("UPDATE community_comments SET author_nickname = '탈퇴한 회원' WHERE author_id = ?::uuid", userId);
    jdbc.update("DELETE FROM app_users WHERE id = ?::uuid", userId);
  }
}
