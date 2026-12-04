package com.housinglab.api.community;

import com.housinglab.api.account.AccountService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 단지 인증 서류(관리비 고지서 사진) 임시 보관. DB에는 파일 이름만, 파일은 이 폴더에만.
 * 운영자가 승인·반려하는 즉시 지운다. 회원 탈퇴 시에도 지운다.
 */
@Component
public class VerificationFileStore implements AccountService.CommunityFileCleaner {
  private static final Logger log = LoggerFactory.getLogger(VerificationFileStore.class);
  static final long MAX_BYTES = 5L * 1024 * 1024;
  static final Set<String> TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/heic");
  private final Path dir;
  private final JdbcTemplate jdbc;

  public VerificationFileStore(@Value("${COMMUNITY_UPLOAD_DIR:${java.io.tmpdir}/mompyeon-verify}") String dir, JdbcTemplate jdbc) {
    this.dir = Path.of(dir);
    this.jdbc = jdbc;
  }

  /** 이미지 서명(매직 바이트)까지 확인한다. @return 저장한 파일 이름 */
  public String save(InputStream in, String contentType, long size) throws IOException {
    if (size <= 0 || size > MAX_BYTES) throw new IllegalArgumentException("사진은 5MB까지 올릴 수 있어요.");
    if (contentType == null || !TYPES.contains(contentType)) throw new IllegalArgumentException("사진 파일(JPG·PNG·WEBP·HEIC)만 올릴 수 있어요.");
    Files.createDirectories(dir);
    String name = UUID.randomUUID() + ".img";
    Path target = dir.resolve(name);
    byte[] bytes = in.readNBytes((int) MAX_BYTES + 1);
    if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("사진은 5MB까지 올릴 수 있어요.");
    if (!looksLikeImage(bytes)) throw new IllegalArgumentException("사진 파일만 올릴 수 있어요.");
    Files.write(target, bytes);
    return name;
  }

  static boolean looksLikeImage(byte[] b) {
    if (b.length < 12) return false;
    boolean jpeg = (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8;
    boolean png = (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    boolean webp = b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
    boolean heic = b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p';
    return jpeg || png || webp || heic;
  }

  public Path path(String name) {
    if (name == null || !name.matches("[0-9a-f-]{36}\\.img")) throw new IllegalArgumentException("파일 이름이 올바르지 않아요.");
    return dir.resolve(name);
  }

  public byte[] read(String name) throws IOException {
    return Files.readAllBytes(path(name));
  }

  public boolean delete(String name) {
    if (name == null) return false;
    try {
      return Files.deleteIfExists(path(name));
    } catch (IOException | IllegalArgumentException e) {
      log.warn("인증 파일 삭제 실패: {}", e.getMessage());
      return false;
    }
  }

  @Override
  public void deletePendingFiles(String userId) {
    for (var name : jdbc.queryForList("SELECT file_name FROM complex_verifications WHERE user_id = ?::uuid AND file_name IS NOT NULL", String.class, userId)) {
      delete(name);
    }
    jdbc.update("UPDATE complex_verifications SET file_name = NULL WHERE user_id = ?::uuid", userId);
  }

  // 테스트용
  void copyForTest(Path from, String name) throws IOException {
    Files.createDirectories(dir);
    Files.copy(from, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
  }
}
