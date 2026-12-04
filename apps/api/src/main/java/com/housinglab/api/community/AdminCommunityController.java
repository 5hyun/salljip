package com.housinglab.api.community;

import static com.housinglab.api.community.CommunityModels.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 커뮤니티 운영: 단지 인증 검토, 신고·숨김 글, 제재, 광고·공지. X-Admin-Token 필요. */
@RestController
@RequestMapping("/api/admin/community")
public class AdminCommunityController {
  static final String TOKEN_HEADER = "X-Admin-Token";
  private final CommunityService service;
  private final byte[] adminToken;

  public AdminCommunityController(CommunityService service, @Value("${housing-lab.admin-token:}") String adminToken) {
    this.service = service;
    this.adminToken = adminToken.trim().getBytes(StandardCharsets.UTF_8);
  }

  @GetMapping("/verifications")
  List<Verification> verifications(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @RequestParam(defaultValue = "PENDING") String status) {
    authorize(token);
    return service.verifications(status);
  }

  /** 검토용 사진. 캐시하지 않는다. */
  @GetMapping("/verifications/{id}/file")
  ResponseEntity<byte[]> file(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable String id) throws IOException {
    authorize(token);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
        .header("Content-Disposition", "inline").body(service.verificationFile(id));
  }

  public record ReviewRequest(boolean approve, String reason) {}

  @PostMapping("/verifications/{id}/review")
  Map<String, Object> review(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable String id, @RequestBody ReviewRequest body) {
    authorize(token);
    service.review(id, body.approve(), body.reason());
    return Map.of("ok", true, "fileDeleted", true);
  }

  @GetMapping("/reports")
  List<ReportedItem> reports(@RequestHeader(value = TOKEN_HEADER, required = false) String token) {
    authorize(token);
    return service.moderationQueue();
  }

  public record ModerateRequest(String targetType, String targetId, String decision) {}

  @PostMapping("/moderate")
  Map<String, Object> moderate(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @RequestBody ModerateRequest body) {
    authorize(token);
    service.moderate(body.targetType(), body.targetId(), body.decision());
    return Map.of("ok", true);
  }

  @GetMapping("/sanctions")
  List<Map<String, Object>> sanctions(@RequestHeader(value = TOKEN_HEADER, required = false) String token) {
    authorize(token);
    return service.sanctions();
  }

  @PostMapping("/sanctions")
  Map<String, Object> sanction(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @RequestBody Sanction body) {
    authorize(token);
    service.sanction(body, "admin");
    return Map.of("ok", true);
  }

  @GetMapping("/pins")
  List<Map<String, Object>> pins(@RequestHeader(value = TOKEN_HEADER, required = false) String token) {
    authorize(token);
    return service.allPins();
  }

  @PostMapping("/pins")
  Map<String, Object> createPin(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @RequestBody PinRequest body) {
    authorize(token);
    return Map.of("id", service.createPin(body));
  }

  @PostMapping("/pins/{id}/active")
  Map<String, Object> setActive(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable String id, @RequestParam boolean active) {
    authorize(token);
    service.setPinActive(id, active);
    return Map.of("ok", true);
  }

  private void authorize(String token) {
    if (adminToken.length == 0) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ADMIN_TOKEN이 설정되지 않아 관리자 기능을 쓸 수 없습니다.");
    if (token == null || !MessageDigest.isEqual(adminToken, token.trim().getBytes(StandardCharsets.UTF_8))) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "관리자 토큰이 올바르지 않습니다.");
    }
  }
}
