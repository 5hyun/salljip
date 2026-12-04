package com.housinglab.api.community;

import static com.housinglab.api.community.CommunityModels.*;

import com.housinglab.api.account.AccountModels.User;
import com.housinglab.api.account.AccountRepository;
import java.io.IOException;
import java.io.InputStream;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CommunityService {
  public static final String RULE = "가격 담합·비방 글은 삭제돼요. 동·호수와 연락처는 자동으로 가려져요.";
  public static final String HIDDEN_MESSAGE = "운영 규칙에 따라 숨겨졌어요.";
  static final int PAGE = 20;
  static final int AUTO_HIDE_REPORTS = 3;
  static final Pattern BANNED_AD = Pattern.compile("분양|매물|공인중개|중개사|중개사무소|부동산\\s*(사무소|중개)|급매|청약");
  static final List<String> REPORT_REASONS = List.of("담합", "비방", "개인정보", "홍보", "기타");

  private final JdbcTemplate jdbc;
  private final VerificationFileStore files;
  private final AccountRepository accounts;

  public CommunityService(JdbcTemplate jdbc, VerificationFileStore files, AccountRepository accounts) {
    this.jdbc = jdbc;
    this.files = files;
    this.accounts = accounts;
  }

  // ---------------------------------------------------------------- 권한

  public Optional<String> verifiedBuilding(String userId) {
    return jdbc.queryForList("SELECT building_id::text FROM complex_verifications WHERE user_id = ?::uuid AND status = 'APPROVED'", String.class, userId)
        .stream().findFirst();
  }

  void requireComplexMember(User user, String buildingId) {
    if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
    if (!verifiedBuilding(user.id()).map(buildingId::equals).orElse(false)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 단지를 인증한 이웃만 볼 수 있어요.");
    }
  }

  static void requireCanWrite(User user) {
    if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
    if (!user.agreed()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "약관 동의를 마쳐 주세요.");
    if ("RESTRICTED".equals(user.communityStatus())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "운영 규칙 위반으로 글쓰기가 제한됐어요.");
  }

  static String uuid(String v) {
    try {
      return UUID.fromString(v).toString();
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("식별값이 올바르지 않아요.");
    }
  }

  // ---------------------------------------------------------------- 목록

  public BoardPage board(String board, String buildingId, String category, String badgeComplex, int offset, User viewer) {
    board = board == null ? "ALL" : board.toUpperCase(Locale.ROOT);
    if (!board.equals("ALL") && !board.equals("COMPLEX")) throw new IllegalArgumentException("게시판이 올바르지 않아요.");
    String regionCode = null;
    var sql = new StringBuilder("""
        SELECT p.id, p.board, p.category, p.title, p.author_nickname, p.author_badge_building_id, b.canonical_name,
               p.like_count, p.comment_count, p.status, p.created_at
          FROM community_posts p LEFT JOIN buildings b ON b.id = p.author_badge_building_id
         WHERE p.board = ? AND p.status <> 'DELETED'""");
    var args = new ArrayList<Object>();
    args.add(board);
    if (board.equals("COMPLEX")) {
      String id = uuid(buildingId);
      requireComplexMember(viewer, id);
      sql.append(" AND p.building_id = ?::uuid");
      args.add(id);
      regionCode = regionOf(id);
    }
    if (category != null && !category.isBlank()) {
      if (!CATEGORIES.contains(category)) throw new IllegalArgumentException("말머리가 올바르지 않아요.");
      sql.append(" AND p.category = ?");
      args.add(category);
    }
    if (badgeComplex != null && !badgeComplex.isBlank()) {
      sql.append(" AND p.author_badge_building_id = ?::uuid");
      args.add(uuid(badgeComplex));
      regionCode = regionOf(uuid(badgeComplex));
    }
    // 숨긴 글은 본인과 운영자 외에는 목록에서 뺀다
    sql.append(" AND (p.status = 'VISIBLE' OR p.author_id = ?::uuid)");
    args.add(viewer == null ? UUID.randomUUID().toString() : viewer.id());
    sql.append(" ORDER BY p.created_at DESC OFFSET ? LIMIT ?");
    int off = Math.max(0, offset);
    args.add(off);
    args.add(PAGE + 1);
    var posts = jdbc.query(sql.toString(), (rs, i) -> summary(rs), args.toArray());
    boolean more = posts.size() > PAGE;
    if (more) posts = posts.subList(0, PAGE);
    return new BoardPage(pins(board, regionCode), posts, more, off + posts.size(), RULE);
  }

  String regionOf(String buildingId) {
    return jdbc.queryForList("SELECT region_code FROM buildings WHERE id = ?::uuid", String.class, buildingId).stream().findFirst().orElse(null);
  }

  static PostSummary summary(ResultSet rs) throws SQLException {
    String badgeId = rs.getString(6);
    return new PostSummary(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
        badgeId == null ? null : new Badge(badgeId, rs.getString(7)), rs.getInt(8), rs.getInt(9), !"VISIBLE".equals(rs.getString(10)),
        rs.getTimestamp(11).toInstant());
  }

  /** 광고 1개(지역이 맞는 것 우선) + 운영 공지. 광고는 보는 게시판·단지의 지역으로만 고른다. */
  public List<Pin> pins(String board, String regionCode) {
    var out = new ArrayList<Pin>();
    jdbc.query("""
        SELECT id, kind, title, body, link_url, advertiser, ad_category FROM community_pins
         WHERE kind = 'AD' AND active AND board = ? AND (region_code IS NULL OR region_code = ?)
           AND (starts_on IS NULL OR starts_on <= CURRENT_DATE) AND (ends_on IS NULL OR ends_on >= CURRENT_DATE)
         ORDER BY (region_code IS NULL), created_at DESC LIMIT 1""",
        (rs, i) -> out.add(pin(rs)), board, regionCode);
    jdbc.query("""
        SELECT id, kind, title, body, link_url, advertiser, ad_category FROM community_pins
         WHERE kind = 'NOTICE' AND active AND board = ? ORDER BY created_at DESC LIMIT 2""",
        (rs, i) -> out.add(pin(rs)), board);
    return out;
  }

  static Pin pin(ResultSet rs) throws SQLException {
    return new Pin(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7));
  }

  // ---------------------------------------------------------------- 글

  public PostDetail post(String postId, User viewer) {
    String id = uuid(postId);
    var rows = jdbc.query("""
        SELECT p.id, p.board, p.building_id, p.category, p.title, p.body, p.author_nickname, p.author_badge_building_id, b.canonical_name,
               p.like_count, p.status, p.author_id, p.created_at
          FROM community_posts p LEFT JOIN buildings b ON b.id = p.author_badge_building_id
         WHERE p.id = ?::uuid AND p.status <> 'DELETED'""", (rs, i) -> new Object[] {
            rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
            rs.getString(8), rs.getString(9), rs.getInt(10), rs.getString(11), rs.getString(12), rs.getTimestamp(13).toInstant()}, id);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "글을 찾을 수 없어요.");
    var r = rows.get(0);
    if ("COMPLEX".equals(r[1])) requireComplexMember(viewer, (String) r[2]);
    boolean mine = viewer != null && viewer.id().equals(r[11]);
    boolean hidden = !"VISIBLE".equals(r[10]);
    if (hidden && !mine) throw new ResponseStatusException(HttpStatus.NOT_FOUND, HIDDEN_MESSAGE);
    boolean liked = viewer != null && !jdbc.queryForList("SELECT 1 FROM community_likes WHERE post_id = ?::uuid AND user_id = ?::uuid",
        Integer.class, id, viewer.id()).isEmpty();
    var comments = jdbc.query("""
        SELECT id, parent_id, author_nickname, body, status, author_id, created_at FROM community_comments
         WHERE post_id = ?::uuid AND status <> 'DELETED' ORDER BY created_at""",
        (rs, i) -> {
          boolean h = !"VISIBLE".equals(rs.getString(5));
          boolean m = viewer != null && viewer.id().equals(rs.getString(6));
          return new Comment(rs.getString(1), rs.getString(2), rs.getString(3), h && !m ? HIDDEN_MESSAGE : rs.getString(4), h, m, rs.getTimestamp(7).toInstant());
        }, id);
    return new PostDetail((String) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4], (String) r[5], (String) r[6],
        r[7] == null ? null : new Badge((String) r[7], (String) r[8]), (int) r[9], liked, mine, hidden, hidden ? HIDDEN_MESSAGE : null,
        (java.time.Instant) r[12], comments);
  }

  @Transactional
  public WriteResult write(User user, WritePost w) {
    requireCanWrite(user);
    String board = w.board() == null ? "ALL" : w.board().toUpperCase(Locale.ROOT);
    String buildingId = null;
    String category = w.category();
    if (board.equals("COMPLEX")) {
      buildingId = uuid(w.buildingId());
      requireComplexMember(user, buildingId);
      if (category == null || category.isBlank()) category = "자유";
    } else if (!board.equals("ALL")) {
      throw new IllegalArgumentException("게시판이 올바르지 않아요.");
    }
    if (!CATEGORIES.contains(category)) throw new IllegalArgumentException("말머리를 골라 주세요.");
    String title = w.title() == null ? "" : w.title().trim();
    String body = w.body() == null ? "" : w.body().trim();
    if (title.isEmpty() || title.length() > 80) throw new IllegalArgumentException("제목은 1~80자로 써 주세요.");
    if (body.isEmpty() || body.length() > 5000) throw new IllegalArgumentException("본문은 1~5,000자로 써 주세요.");
    title = ContentFilter.maskPersonal(title);
    body = ContentFilter.maskPersonal(body);
    var collusion = ContentFilter.collusion(title + "\n" + body);
    String badge = null;
    if (board.equals("ALL") && user.showComplexBadge()) badge = verifiedBuilding(user.id()).orElse(null);
    var id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO community_posts(id, board, building_id, category, author_id, author_nickname, author_badge_building_id, title, body, status, hidden_reason)
        VALUES (?, ?, ?::uuid, ?, ?::uuid, ?, ?::uuid, ?, ?, ?, ?)""",
        id, board, buildingId, category, user.id(), user.nickname(), badge, title, body,
        collusion.isPresent() ? "HIDDEN" : "VISIBLE", collusion.map(c -> "COLLUSION").orElse(null));
    if (collusion.isPresent()) autoReport("POST", id.toString(), collusion.get());
    return new WriteResult(id.toString(), collusion.isPresent(), collusion.isPresent() ? HIDDEN_MESSAGE + " 집값 담합으로 보이는 표현이 있어 운영자가 확인할게요." : null);
  }

  @Transactional
  public void deletePost(User user, String postId) {
    int n = jdbc.update("UPDATE community_posts SET status = 'DELETED' WHERE id = ?::uuid AND author_id = ?::uuid", uuid(postId), user.id());
    if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "내 글만 지울 수 있어요.");
  }

  @Transactional
  public WriteResult comment(User user, String postId, WriteComment w) {
    requireCanWrite(user);
    var post = post(postId, user); // 권한·존재 확인
    if (post.hidden()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "숨겨진 글에는 댓글을 달 수 없어요.");
    String parent = null;
    if (w.parentId() != null && !w.parentId().isBlank()) {
      parent = uuid(w.parentId());
      var parentOfParent = jdbc.queryForList("SELECT parent_id::text FROM community_comments WHERE id = ?::uuid AND post_id = ?::uuid",
          String.class, parent, post.id());
      if (parentOfParent.isEmpty()) throw new IllegalArgumentException("답글을 달 댓글이 없어요.");
      if (parentOfParent.get(0) != null) parent = parentOfParent.get(0); // 답글은 한 단계까지
    }
    String body = w.body() == null ? "" : w.body().trim();
    if (body.isEmpty() || body.length() > 1000) throw new IllegalArgumentException("댓글은 1~1,000자로 써 주세요.");
    body = ContentFilter.maskPersonal(body);
    var collusion = ContentFilter.collusion(body);
    var id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO community_comments(id, post_id, parent_id, author_id, author_nickname, body, status, hidden_reason)
        VALUES (?, ?::uuid, ?::uuid, ?::uuid, ?, ?, ?, ?)""", id, post.id(), parent, user.id(), user.nickname(), body,
        collusion.isPresent() ? "HIDDEN" : "VISIBLE", collusion.map(c -> "COLLUSION").orElse(null));
    if (collusion.isPresent()) autoReport("COMMENT", id.toString(), collusion.get());
    else jdbc.update("UPDATE community_posts SET comment_count = comment_count + 1 WHERE id = ?::uuid", post.id());
    return new WriteResult(id.toString(), collusion.isPresent(), collusion.isPresent() ? HIDDEN_MESSAGE : null);
  }

  @Transactional
  public int toggleLike(User user, String postId) {
    if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
    var post = post(postId, user);
    int removed = jdbc.update("DELETE FROM community_likes WHERE post_id = ?::uuid AND user_id = ?::uuid", post.id(), user.id());
    if (removed == 0) jdbc.update("INSERT INTO community_likes(post_id, user_id) VALUES (?::uuid, ?::uuid)", post.id(), user.id());
    jdbc.update("UPDATE community_posts SET like_count = (SELECT COUNT(*) FROM community_likes WHERE post_id = ?::uuid) WHERE id = ?::uuid", post.id(), post.id());
    Integer n = jdbc.queryForObject("SELECT like_count FROM community_posts WHERE id = ?::uuid", Integer.class, post.id());
    return n == null ? 0 : n;
  }

  /** 신고. 같은 사람은 한 번만. 3번 쌓이면 자동으로 숨기고 운영자 검토. */
  @Transactional
  public boolean report(User user, String targetType, String targetId, String reason) {
    if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
    String type = targetType.toUpperCase(Locale.ROOT);
    String table = type.equals("POST") ? "community_posts" : type.equals("COMMENT") ? "community_comments" : null;
    if (table == null) throw new IllegalArgumentException("신고 대상이 올바르지 않아요.");
    String r = REPORT_REASONS.contains(reason) ? reason : "기타";
    String id = uuid(targetId);
    int inserted = jdbc.update("""
        INSERT INTO community_reports(id, target_type, target_id, reporter_id, reason) VALUES (?, ?, ?::uuid, ?::uuid, ?)
        ON CONFLICT DO NOTHING""", UUID.randomUUID(), type, id, user.id(), r);
    if (inserted == 0) return false;
    jdbc.update("UPDATE " + table + " SET report_count = report_count + 1 WHERE id = ?::uuid", id);
    jdbc.update("UPDATE " + table + " SET status = 'HIDDEN', hidden_reason = 'REPORTS' WHERE id = ?::uuid AND status = 'VISIBLE' AND report_count >= ?",
        id, AUTO_HIDE_REPORTS);
    return true;
  }

  void autoReport(String type, String id, String rule) {
    jdbc.update("INSERT INTO community_reports(id, target_type, target_id, reason, automatic) VALUES (?, ?, ?::uuid, ?, TRUE)",
        UUID.randomUUID(), type, id, "담합:" + rule);
  }

  // ---------------------------------------------------------------- 단지 인증

  @Transactional
  public String requestVerification(User user, String buildingId, InputStream file, String contentType, long size) throws IOException {
    requireCanWrite(user);
    String id = uuid(buildingId);
    if (jdbc.queryForList("SELECT 1 FROM buildings WHERE id = ?::uuid", Integer.class, id).isEmpty()) throw new IllegalArgumentException("단지를 찾을 수 없어요.");
    if (!jdbc.queryForList("SELECT 1 FROM complex_verifications WHERE user_id = ?::uuid AND status = 'PENDING'", Integer.class, user.id()).isEmpty()) {
      throw new IllegalArgumentException("이미 확인을 기다리는 인증이 있어요.");
    }
    String name = files.save(file, contentType, size);
    try {
      var vid = UUID.randomUUID();
      jdbc.update("INSERT INTO complex_verifications(id, user_id, building_id, status, file_name) VALUES (?, ?::uuid, ?::uuid, 'PENDING', ?)",
          vid, user.id(), id, name);
      return vid.toString();
    } catch (RuntimeException e) {
      files.delete(name);
      throw e;
    }
  }

  public List<Verification> verifications(String status) {
    return jdbc.query("""
        SELECT v.id, v.user_id, u.nickname, v.building_id, b.canonical_name, v.status, v.file_name IS NOT NULL, v.created_at
          FROM complex_verifications v LEFT JOIN app_users u ON u.id = v.user_id LEFT JOIN buildings b ON b.id = v.building_id
         WHERE v.status = ? ORDER BY v.created_at LIMIT 200""",
        (rs, i) -> new Verification(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
            rs.getBoolean(7), rs.getTimestamp(8).toInstant()), status);
  }

  public byte[] verificationFile(String verificationId) throws IOException {
    var name = jdbc.queryForList("SELECT file_name FROM complex_verifications WHERE id = ?::uuid AND status = 'PENDING'", String.class, uuid(verificationId));
    if (name.isEmpty() || name.get(0) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "파일이 없어요(이미 지워졌을 수 있어요).");
    return files.read(name.get(0));
  }

  /** 승인·반려 즉시 서류 파일을 지우고, 남기는 것은 단지·인증일뿐. 승인하면 이전 인증 단지는 내려간다(계정당 1곳). */
  @Transactional
  public void review(String verificationId, boolean approve, String reason) {
    String id = uuid(verificationId);
    var rows = jdbc.query("SELECT user_id, file_name FROM complex_verifications WHERE id = ?::uuid AND status = 'PENDING'",
        (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, id);
    if (rows.isEmpty()) throw new IllegalArgumentException("검토할 인증이 없어요.");
    String userId = rows.get(0)[0];
    files.delete(rows.get(0)[1]);
    if (approve) jdbc.update("UPDATE complex_verifications SET status = 'REJECTED', reject_reason = '다른 단지로 재인증' WHERE user_id = ?::uuid AND status = 'APPROVED'", userId);
    jdbc.update("UPDATE complex_verifications SET status = ?, file_name = NULL, reviewed_at = now(), reject_reason = ? WHERE id = ?::uuid",
        approve ? "APPROVED" : "REJECTED", approve ? null : (reason == null ? "확인 불가" : reason), id);
  }

  public Optional<Verification> myVerification(String userId) {
    return jdbc.query("""
        SELECT v.id, v.user_id, NULL, v.building_id, b.canonical_name, v.status, v.file_name IS NOT NULL, v.created_at
          FROM complex_verifications v LEFT JOIN buildings b ON b.id = v.building_id
         WHERE v.user_id = ?::uuid ORDER BY v.created_at DESC LIMIT 1""",
        (rs, i) -> new Verification(rs.getString(1), rs.getString(2), null, rs.getString(4), rs.getString(5), rs.getString(6), rs.getBoolean(7),
            rs.getTimestamp(8).toInstant()), userId).stream().findFirst();
  }

  // ---------------------------------------------------------------- 운영자

  public List<ReportedItem> moderationQueue() {
    var out = new ArrayList<ReportedItem>();
    jdbc.query("""
        SELECT 'POST', p.id, p.title, p.body, p.status, p.hidden_reason, p.report_count, p.author_id, p.author_nickname,
               (SELECT string_agg(r.reason, ',') FROM community_reports r WHERE r.target_id = p.id AND r.resolved_at IS NULL)
          FROM community_posts p
         WHERE EXISTS (SELECT 1 FROM community_reports r WHERE r.target_id = p.id AND r.resolved_at IS NULL)
        UNION ALL
        SELECT 'COMMENT', c.id, NULL, c.body, c.status, c.hidden_reason, c.report_count, c.author_id, c.author_nickname,
               (SELECT string_agg(r.reason, ',') FROM community_reports r WHERE r.target_id = c.id AND r.resolved_at IS NULL)
          FROM community_comments c
         WHERE EXISTS (SELECT 1 FROM community_reports r WHERE r.target_id = c.id AND r.resolved_at IS NULL)
         LIMIT 200""",
        (rs, i) -> out.add(new ReportedItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
            rs.getInt(7), rs.getString(10) == null ? List.of() : List.of(rs.getString(10).split(",")), rs.getString(8), rs.getString(9))));
    return out;
  }

  /** decision: KEEP(다시 보이기) / HIDE / DELETE */
  @Transactional
  public void moderate(String targetType, String targetId, String decision) {
    String table = "POST".equalsIgnoreCase(targetType) ? "community_posts" : "community_comments";
    String id = uuid(targetId);
    String status = switch (decision) {
      case "KEEP" -> "VISIBLE";
      case "HIDE" -> "HIDDEN";
      case "DELETE" -> "DELETED";
      default -> throw new IllegalArgumentException("처리 방법이 올바르지 않아요.");
    };
    jdbc.update("UPDATE " + table + " SET status = ?, hidden_reason = CASE WHEN ? = 'VISIBLE' THEN NULL ELSE COALESCE(hidden_reason, 'ADMIN') END WHERE id = ?::uuid",
        status, status, id);
    jdbc.update("UPDATE community_reports SET resolved_at = now(), resolution = ? WHERE target_id = ?::uuid AND resolved_at IS NULL", decision, id);
  }

  /** 경고 → 글쓰기 제한 → 탈퇴 처리. 기록을 남긴다. */
  @Transactional
  public void sanction(Sanction s, String admin) {
    String userId = uuid(s.userId());
    String action = s.action() == null ? "" : s.action().toUpperCase(Locale.ROOT);
    if (s.reason() == null || s.reason().isBlank()) throw new IllegalArgumentException("사유를 적어 주세요.");
    jdbc.update("INSERT INTO community_sanctions(id, user_id, action, reason, admin) VALUES (?, ?::uuid, ?, ?, ?)", UUID.randomUUID(), userId, action, s.reason(), admin);
    switch (action) {
      case "WARN" -> jdbc.update("UPDATE app_users SET community_status = 'WARNED' WHERE id = ?::uuid AND community_status = 'ACTIVE'", userId);
      case "RESTRICT" -> jdbc.update("UPDATE app_users SET community_status = 'RESTRICTED' WHERE id = ?::uuid", userId);
      case "BAN" -> {
        files.deletePendingFiles(userId);
        accounts.deleteUser(userId);
      }
      default -> throw new IllegalArgumentException("제재 종류가 올바르지 않아요.");
    }
  }

  public List<java.util.Map<String, Object>> sanctions() {
    return jdbc.queryForList("SELECT s.id, s.user_id, u.nickname, s.action, s.reason, s.admin, s.created_at FROM community_sanctions s LEFT JOIN app_users u ON u.id = s.user_id ORDER BY s.created_at DESC LIMIT 200");
  }

  // 고정글

  public static void validatePin(PinRequest p) {
    String kind = p.kind() == null ? "" : p.kind().toUpperCase(Locale.ROOT);
    if (!kind.equals("AD") && !kind.equals("NOTICE")) throw new IllegalArgumentException("고정글 종류는 광고·공지예요.");
    String board = p.board() == null ? "" : p.board().toUpperCase(Locale.ROOT);
    if (!board.equals("ALL") && !board.equals("COMPLEX")) throw new IllegalArgumentException("게시판을 골라 주세요.");
    if (p.title() == null || p.title().isBlank() || p.title().length() > 80) throw new IllegalArgumentException("제목은 1~80자예요.");
    if (p.body() == null || p.body().isBlank() || p.body().length() > 1000) throw new IllegalArgumentException("내용은 1~1,000자예요.");
    if (p.linkUrl() != null && !p.linkUrl().isBlank() && !p.linkUrl().startsWith("https://")) throw new IllegalArgumentException("링크는 https 주소만 넣어요.");
    if (kind.equals("AD")) {
      if (!AD_CATEGORIES.contains(p.adCategory())) throw new IllegalArgumentException("광고는 생활 제휴(이사·입주청소·인테리어·가전가구렌탈·생활서비스)만 받아요.");
      String all = p.title() + " " + p.body() + " " + (p.advertiser() == null ? "" : p.advertiser()) + " " + (p.linkUrl() == null ? "" : p.linkUrl());
      if (BANNED_AD.matcher(all).find()) throw new IllegalArgumentException("분양·매물·중개사 광고는 받지 않아요.");
      if (p.advertiser() == null || p.advertiser().isBlank()) throw new IllegalArgumentException("광고주 이름을 적어 주세요.");
    }
  }

  public String createPin(PinRequest p) {
    validatePin(p);
    var id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO community_pins(id, kind, board, region_code, ad_category, advertiser, title, body, link_url, active)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""", id, p.kind().toUpperCase(Locale.ROOT), p.board().toUpperCase(Locale.ROOT),
        blankToNull(p.regionCode()), blankToNull(p.adCategory()), blankToNull(p.advertiser()), p.title().trim(), p.body().trim(),
        blankToNull(p.linkUrl()), p.active() == null || p.active());
    return id.toString();
  }

  public void setPinActive(String id, boolean active) {
    jdbc.update("UPDATE community_pins SET active = ? WHERE id = ?::uuid", active, uuid(id));
  }

  public List<java.util.Map<String, Object>> allPins() {
    return jdbc.queryForList("SELECT id, kind, board, region_code, ad_category, advertiser, title, body, link_url, active, created_at FROM community_pins ORDER BY created_at DESC");
  }

  static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }
}
