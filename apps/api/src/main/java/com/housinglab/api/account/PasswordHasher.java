package com.housinglab.api.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/**
 * 비밀번호 해시: Argon2id(메모리 하드) + 사용자별 랜덤 salt(16바이트) + pepper.
 *
 * <ul>
 *   <li>pepper는 DB가 아닌 서버 비밀값(PASSWORD_PEPPER)에만 있다. Argon2의 secret(K) 입력으로 넣으므로 DB가 통째로 새도
 *       pepper 없이는 사전 대입을 시작할 수 없다.</li>
 *   <li>저장 형식: {@code $argon2id$v=19$m=19456,t=2,p=1$k=<pepper 지문 8자>$<salt>$<hash>}. 파라미터·pepper 지문을 같이 적어 두어
 *       나중에 강도를 올리거나 pepper를 바꿔도 로그인할 때 새 형식으로 다시 해시한다(needsRehash).</li>
 *   <li>비교는 상수 시간(MessageDigest.isEqual). 동시에 도는 해시 수를 제한해 메모리 고갈 공격을 막는다.</li>
 * </ul>
 */
final class PasswordHasher {
  // OWASP Password Storage Cheat Sheet 권장 최소값(19 MiB, 2회, 병렬 1). 미니PC 메모리를 고려한 값.
  static final int MEMORY_KB = 19_456;
  static final int ITERATIONS = 2;
  static final int PARALLELISM = 1;
  static final int SALT_BYTES = 16;
  static final int HASH_BYTES = 32;
  static final int MAX_CONCURRENT = 4;

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Base64.Encoder B64 = Base64.getEncoder().withoutPadding();
  private static final Base64.Decoder B64D = Base64.getDecoder();

  private final Map<String, byte[]> peppers = new LinkedHashMap<>();
  private final String currentKeyId;
  private final Semaphore slots = new Semaphore(MAX_CONCURRENT, true);
  private final String dummyHash;

  /**
   * @param pepper 현재 pepper(32자 이상). 비어 있으면 로컬 로그인을 끈다.
   * @param previousPepper 바꾸기 전 pepper(선택). 이걸로 맞으면 로그인할 때 현재 pepper로 다시 해시한다.
   */
  PasswordHasher(String pepper, String previousPepper) {
    if (pepper == null || pepper.isBlank()) {
      currentKeyId = null;
      dummyHash = null;
      return;
    }
    if (pepper.length() < 32) throw new IllegalStateException("PASSWORD_PEPPER는 32자 이상의 임의 문자열이어야 해요.");
    currentKeyId = keyId(pepper);
    peppers.put(currentKeyId, pepper.getBytes(StandardCharsets.UTF_8));
    if (previousPepper != null && !previousPepper.isBlank()) peppers.putIfAbsent(keyId(previousPepper), previousPepper.getBytes(StandardCharsets.UTF_8));
    // 없는 아이디로 로그인할 때도 같은 시간이 걸리도록 비교에 쓰는 더미 해시
    dummyHash = hash(Crypto.randomToken());
  }

  boolean enabled() { return currentKeyId != null; }

  /** pepper 자체가 아닌, pepper의 SHA-256 앞 8자. 어느 pepper로 만든 해시인지 구분만 한다. */
  static String keyId(String pepper) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pepper.getBytes(StandardCharsets.UTF_8))).substring(0, 8);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** NIST SP 800-63B: 비교 전에 유니코드 정규화(NFKC). 같은 글자를 다른 코드로 입력해도 같은 비밀번호가 된다. */
  static byte[] normalize(String password) {
    return Normalizer.normalize(password, Normalizer.Form.NFKC).getBytes(StandardCharsets.UTF_8);
  }

  String hash(String password) {
    requireEnabled();
    byte[] salt = new byte[SALT_BYTES];
    RANDOM.nextBytes(salt);
    byte[] out = derive(password, salt, MEMORY_KB, ITERATIONS, PARALLELISM, peppers.get(currentKeyId), HASH_BYTES);
    try {
      return "$argon2id$v=19$m=" + MEMORY_KB + ",t=" + ITERATIONS + ",p=" + PARALLELISM + "$k=" + currentKeyId + "$" + B64.encodeToString(salt) + "$"
          + B64.encodeToString(out);
    } finally {
      Arrays.fill(out, (byte) 0);
    }
  }

  /** 저장된 해시가 없으면(없는 아이디) 더미 해시로 같은 계산을 하고 false. */
  boolean verify(String password, Optional<String> stored) {
    requireEnabled();
    var parsed = stored.flatMap(PasswordHasher::parse);
    var target = parsed.filter(p -> peppers.containsKey(p.keyId())).orElseGet(() -> parse(dummyHash).orElseThrow());
    byte[] actual = derive(password, target.salt(), target.memoryKb(), target.iterations(), target.parallelism(), peppers.get(target.keyId()),
        target.hash().length);
    try {
      boolean same = MessageDigest.isEqual(actual, target.hash());
      return same && parsed.isPresent() && parsed.get().keyId().equals(target.keyId());
    } finally {
      Arrays.fill(actual, (byte) 0);
    }
  }

  /** 강도 설정이 바뀌었거나 이전 pepper로 만든 해시면 true. 로그인에 성공했을 때 다시 해시한다. */
  boolean needsRehash(String stored) {
    var p = parse(stored);
    return p.isEmpty() || !p.get().keyId().equals(currentKeyId) || p.get().memoryKb() < MEMORY_KB || p.get().iterations() < ITERATIONS
        || p.get().parallelism() != PARALLELISM || p.get().hash().length != HASH_BYTES;
  }

  record Parsed(int memoryKb, int iterations, int parallelism, String keyId, byte[] salt, byte[] hash) {}

  static Optional<Parsed> parse(String stored) {
    if (stored == null) return Optional.empty();
    String[] parts = stored.split("\\$");
    // ["", "argon2id", "v=19", "m=..,t=..,p=..", "k=xxxxxxxx", salt, hash]
    if (parts.length != 7 || !parts[1].equals("argon2id") || !parts[2].equals("v=19") || !parts[4].startsWith("k=")) return Optional.empty();
    try {
      int m = 0, t = 0, p = 0;
      for (String kv : parts[3].split(",")) {
        String[] pair = kv.split("=", 2);
        int v = Integer.parseInt(pair[1]);
        switch (pair[0]) {
          case "m" -> m = v;
          case "t" -> t = v;
          case "p" -> p = v;
          default -> { return Optional.empty(); }
        }
      }
      // 저장값이 조작돼 터무니없는 비용을 요구하지 못하게 범위를 막는다.
      if (m < 8 * 1024 || m > 256 * 1024 || t < 1 || t > 10 || p < 1 || p > 4) return Optional.empty();
      byte[] salt = B64D.decode(parts[5]);
      byte[] hash = B64D.decode(parts[6]);
      if (salt.length < 16 || hash.length < 16 || hash.length > 64) return Optional.empty();
      return Optional.of(new Parsed(m, t, p, parts[4].substring(2), salt, hash));
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  private byte[] derive(String password, byte[] salt, int memoryKb, int iterations, int parallelism, byte[] pepper, int length) {
    byte[] pw = normalize(password);
    boolean acquired = false;
    try {
      acquired = slots.tryAcquire(5, TimeUnit.SECONDS);
      if (!acquired) throw new Busy();
      var params = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
          .withVersion(Argon2Parameters.ARGON2_VERSION_13)
          .withMemoryAsKB(memoryKb)
          .withIterations(iterations)
          .withParallelism(parallelism)
          .withSalt(salt)
          .withSecret(pepper)
          .build();
      var generator = new Argon2BytesGenerator();
      generator.init(params);
      byte[] out = new byte[length];
      generator.generateBytes(pw, out);
      return out;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new Busy();
    } finally {
      if (acquired) slots.release();
      Arrays.fill(pw, (byte) 0);
    }
  }

  private void requireEnabled() {
    if (!enabled()) throw new IllegalStateException("PASSWORD_PEPPER가 없어 로컬 로그인이 꺼져 있어요.");
  }

  /** 해시 계산 자리가 모두 차 있을 때(동시 요청 폭주). 503으로 돌려준다. */
  static final class Busy extends org.springframework.web.server.ResponseStatusException {
    Busy() { super(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE, "잠시 뒤 다시 시도해 주세요."); }
  }
}
