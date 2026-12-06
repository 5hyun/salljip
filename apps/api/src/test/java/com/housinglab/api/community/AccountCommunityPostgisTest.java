package com.housinglab.api.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.housinglab.api.account.AccountModels.MergeRequest;
import com.housinglab.api.account.AccountModels.SaveResultRequest;
import com.housinglab.api.account.AccountModels.SocialProfile;
import com.housinglab.api.account.AccountModels.User;
import com.housinglab.api.account.AccountRepository;
import com.housinglab.api.account.AccountService;
import com.housinglab.api.account.AccountSettings;
import com.housinglab.api.alerts.AlertService;
import com.housinglab.api.common.AppRole;
import com.housinglab.api.community.CommunityModels.WriteComment;
import com.housinglab.api.community.CommunityModels.WritePost;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.web.server.ResponseStatusException;

/**
 * 실제 PostgreSQL에서 계정·커뮤니티·알림 흐름. 모든 변경은 롤백한다.
 * 개발 DB에 V11~V13이 아직 없으면 트랜잭션 안에서만 테이블을 만든다(롤백되므로 남지 않음).
 * POSTGIS_TEST_URL=jdbc:postgresql://localhost:15432/housing_lab ./gradlew test --tests '*AccountCommunityPostgisTest'
 */
@EnabledIfEnvironmentVariable(named = "POSTGIS_TEST_URL", matches = ".+")
class AccountCommunityPostgisTest {
  static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d, 'I', 'H', 'D', 'R'};
  @TempDir Path dir;
  SingleConnectionDataSource ds;
  JdbcTemplate jdbc;
  AccountRepository accounts;
  AccountService accountService;
  CommunityService community;
  VerificationFileStore files;
  String buildingId;

  @BeforeEach
  void setUp() throws Exception {
    var base = new DriverManagerDataSource(System.getenv("POSTGIS_TEST_URL"), "housing_lab", "housing_lab");
    ds = new SingleConnectionDataSource(base.getConnection(), true);
    ds.getConnection().setAutoCommit(false);
    jdbc = new JdbcTemplate(ds);
    if (jdbc.queryForObject("SELECT to_regclass('app_users') IS NULL", Boolean.class)) {
      for (var v : List.of("V11__accounts.sql", "V12__community.sql", "V13__alerts.sql")) {
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration", v)));
      }
    }
    var settings = new AccountSettings("http://localhost:3000", "test-secret", true, "", "", "", "", "", "", "", "", 30, "", "", "", "", "");
    accounts = new AccountRepository(jdbc);
    accountService = new AccountService(accounts, settings, jdbc);
    files = new VerificationFileStore(dir.toString(), jdbc);
    community = new CommunityService(jdbc, files, accounts);
    buildingId = jdbc.queryForObject("SELECT id::text FROM buildings LIMIT 1", String.class);
  }

  @AfterEach
  void tearDown() throws Exception {
    ds.getConnection().rollback();
    ds.destroy();
  }

  User agreedUser(String nick) {
    var u = accountService.loginOrCreate(AccountSettings.Provider.DEV, new SocialProfile("t:" + nick, nick));
    accounts.agree(u.id(), false, nick);
    return accounts.findById(u.id()).orElseThrow();
  }

  @Test
  void sameSocialAccountMapsToOneUserAndSubjectIsNotStoredPlain() {
    var a = accountService.loginOrCreate(AccountSettings.Provider.DEV, new SocialProfile("raw-subject-1", "가나"));
    var b = accountService.loginOrCreate(AccountSettings.Provider.DEV, new SocialProfile("raw-subject-1", "다른닉"));
    assertThat(b.id()).isEqualTo(a.id());
    assertThat(a.agreed()).isFalse();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM app_users WHERE subject_hash LIKE '%raw-subject%'", Integer.class)).isZero();
  }

  @Test
  void sessionsExpire() {
    var u = agreedUser("세션");
    accounts.insertSession("h-live", u.id(), Instant.now().plusSeconds(60));
    accounts.insertSession("h-dead", u.id(), Instant.now().minusSeconds(60));
    assertThat(accounts.session("h-live")).isPresent();
    assertThat(accounts.purgeExpired()).isGreaterThanOrEqualTo(1);
    assertThat(accounts.session("h-dead")).isEmpty();
  }

  @Test
  void mergeSaveAndDeleteCascade() throws Exception {
    var u = agreedUser("머지");
    var other = jdbc.queryForObject("SELECT id::text FROM buildings OFFSET 1 LIMIT 1", String.class);
    var merged = accountService.merge(u, new MergeRequest(List.of(buildingId, buildingId, "bad"), List.of(List.of(buildingId, other), List.of(buildingId))));
    assertThat(merged).containsEntry("favorites", 2).containsEntry("compareLists", 1); // 중복은 ON CONFLICT로 1건
    assertThat(accounts.favorites(u.id())).containsExactly(buildingId);
    assertThat(accountService.merge(u, new MergeRequest(List.of(), List.of(List.of(other, buildingId))))).containsEntry("compareLists", 0);
    accountService.saveResult(u, new SaveResultRequest("then", "2021년 노원", Map.of("month", "2021-11", "equityKrw", 300000000)));
    assertThatThrownBy(() -> accountService.saveResult(u, new SaveResultRequest("then", "x", Map.of("income", 1)))).hasMessageContaining("소득");
    var post = community.write(u, new WritePost("ALL", null, "자유", "안녕하세요", "이사 왔어요"));
    files.save(new ByteArrayInputStream(PNG), "image/png", PNG.length);
    var vid = community.requestVerification(u, buildingId, new ByteArrayInputStream(PNG), "image/png", PNG.length);
    String file = jdbc.queryForObject("SELECT file_name FROM complex_verifications WHERE id = ?::uuid", String.class, vid);

    var preview = accountService.deletionPreview(u);
    assertThat(preview.favorites()).isEqualTo(1);
    assertThat(preview.savedResults()).isEqualTo(1);
    accountService.delete(u, files);
    assertThat(accounts.findById(u.id())).isEmpty();
    assertThat(Files.exists(files.path(file))).isFalse();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_favorites WHERE user_id = ?::uuid", Integer.class, u.id())).isZero();
    assertThat(jdbc.queryForObject("SELECT author_nickname FROM community_posts WHERE id = ?::uuid", String.class, post.id())).isEqualTo("탈퇴한 회원");
  }

  @Test
  void collusionIsHiddenAndReportedAndUnitsMasked() {
    var u = agreedUser("담합");
    var hidden = community.write(u, new WritePost("ALL", null, "자유", "공지", "우리 9억 밑으로 내놓지 맙시다"));
    assertThat(hidden.hidden()).isTrue();
    assertThat(community.board("ALL", null, null, null, 0, null).posts()).noneMatch(p -> p.id().equals(hidden.id()));
    assertThat(community.moderationQueue()).anyMatch(r -> r.targetId().equals(hidden.id()) && r.reasons().get(0).startsWith("담합"));
    var ok = community.write(u, new WritePost("ALL", null, "이사", "질문", "저 101동 1203호인데 주차 어떤가요"));
    assertThat(community.post(ok.id(), null).body()).contains("○○동 ○○호").doesNotContain("1203");
  }

  @Test
  void threeReportsAutoHide() {
    var author = agreedUser("작성자");
    var post = community.write(author, new WritePost("ALL", null, "자유", "제목", "본문"));
    for (var n : List.of("신고일", "신고이", "신고삼")) assertThat(community.report(agreedUser(n), "POST", post.id(), "비방")).isTrue();
    assertThat(jdbc.queryForObject("SELECT status FROM community_posts WHERE id = ?::uuid", String.class, post.id())).isEqualTo("HIDDEN");
    community.moderate("POST", post.id(), "KEEP");
    assertThat(jdbc.queryForObject("SELECT status FROM community_posts WHERE id = ?::uuid", String.class, post.id())).isEqualTo("VISIBLE");
  }

  @Test
  void complexBoardRequiresVerificationAndFileIsDeletedOnReview() throws Exception {
    var u = agreedUser("이웃");
    assertThatThrownBy(() -> community.board("COMPLEX", buildingId, null, null, 0, u)).isInstanceOf(ResponseStatusException.class);
    var vid = community.requestVerification(u, buildingId, new ByteArrayInputStream(PNG), "image/png", PNG.length);
    String file = jdbc.queryForObject("SELECT file_name FROM complex_verifications WHERE id = ?::uuid", String.class, vid);
    assertThat(community.verificationFile(vid)).hasSize(PNG.length);
    community.review(vid, true, null);
    assertThat(Files.exists(files.path(file))).isFalse();
    assertThat(jdbc.queryForObject("SELECT file_name FROM complex_verifications WHERE id = ?::uuid", String.class, vid)).isNull();
    var me = accounts.findById(u.id()).orElseThrow();
    var post = community.write(me, new WritePost("COMPLEX", buildingId, null, "우리 단지", "엘리베이터 점검 일정"));
    assertThat(community.board("COMPLEX", buildingId, null, null, 0, me).posts()).anyMatch(p -> p.id().equals(post.id()));
    var badged = community.write(me, new WritePost("ALL", null, "학교", "등굣길", "초등 등굣길 질문"));
    assertThat(community.board("ALL", null, null, buildingId, 0, null).posts()).anyMatch(p -> p.id().equals(badged.id()) && p.badge() != null);
    var reply = community.comment(me, post.id(), new WriteComment(null, "감사해요"));
    var nested = community.comment(me, post.id(), new WriteComment(reply.id(), "답글"));
    var deeper = community.comment(me, post.id(), new WriteComment(nested.id(), "답글의 답글"));
    assertThat(jdbc.queryForObject("SELECT parent_id::text FROM community_comments WHERE id = ?::uuid", String.class, deeper.id())).isEqualTo(reply.id());
  }

  @Test
  void alertsCountNewTradesOnce() {
    var u = agreedUser("알림");
    var alerts = new AlertService(jdbc, AppRole.of("worker"));
    String region = jdbc.queryForObject("SELECT region_code FROM trades LIMIT 1", String.class);
    alerts.subscribe(u.id(), new AlertService.SubscribeRequest(region, "SALE", null, null));
    jdbc.update("UPDATE alert_subscriptions SET last_checked_at = (SELECT MAX(data_as_of) - interval '1 second' FROM trades) WHERE user_id = ?::uuid", u.id());
    assertThat(alerts.run(Instant.now())).isEqualTo(1);
    assertThat(alerts.notifications(u.id())).hasSize(1).first().satisfies(n -> assertThat(n.tradeCount()).isPositive());
    assertThat(alerts.run(Instant.now())).isZero();
  }
}
