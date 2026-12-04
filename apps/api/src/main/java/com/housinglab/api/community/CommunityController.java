package com.housinglab.api.community;

import static com.housinglab.api.community.CommunityModels.*;

import com.housinglab.api.account.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 커뮤니티. 전체 게시판은 누구나 읽고, 우리 단지 게시판은 그 단지 인증 회원만. */
@RestController
@RequestMapping("/api/v1/community")
public class CommunityController {
  private final CommunityService service;
  private final SessionService sessions;

  public CommunityController(CommunityService service, SessionService sessions) {
    this.service = service;
    this.sessions = sessions;
  }

  @GetMapping("/posts")
  BoardPage board(@RequestParam(defaultValue = "ALL") String board, @RequestParam(required = false) String buildingId,
      @RequestParam(required = false) String category, @RequestParam(required = false) String complex,
      @RequestParam(defaultValue = "0") int offset, HttpServletRequest request) {
    return service.board(board, buildingId, category, complex, offset, sessions.current(request).orElse(null));
  }

  @GetMapping("/posts/{id}")
  PostDetail post(@PathVariable String id, HttpServletRequest request) {
    return service.post(id, sessions.current(request).orElse(null));
  }

  @PostMapping("/posts")
  WriteResult write(@RequestBody WritePost body, HttpServletRequest request) {
    return service.write(sessions.require(request), body);
  }

  @DeleteMapping("/posts/{id}")
  Map<String, Object> delete(@PathVariable String id, HttpServletRequest request) {
    service.deletePost(sessions.require(request), id);
    return Map.of("ok", true);
  }

  @PostMapping("/posts/{id}/comments")
  WriteResult comment(@PathVariable String id, @RequestBody WriteComment body, HttpServletRequest request) {
    return service.comment(sessions.require(request), id, body);
  }

  @PostMapping("/posts/{id}/like")
  Map<String, Object> like(@PathVariable String id, HttpServletRequest request) {
    return Map.of("likeCount", service.toggleLike(sessions.require(request), id));
  }

  @PostMapping("/{type}/{id}/report")
  Map<String, Object> report(@PathVariable String type, @PathVariable String id, @RequestBody(required = false) ReportRequest body,
      HttpServletRequest request) {
    if (!type.equals("posts") && !type.equals("comments")) throw new IllegalArgumentException("신고 대상이 올바르지 않아요.");
    boolean first = service.report(sessions.require(request), type.equals("posts") ? "POST" : "COMMENT", id, body == null ? null : body.reason());
    return Map.of("ok", true, "alreadyReported", !first);
  }

  @GetMapping("/verification")
  Map<String, Object> myVerification(HttpServletRequest request) {
    var v = service.myVerification(sessions.require(request).id());
    return v.<Map<String, Object>>map(x -> Map.of("status", x.status(), "buildingId", x.buildingId(), "buildingName", x.buildingName() == null ? "" : x.buildingName()))
        .orElse(Map.of("status", "NONE"));
  }

  /** 관리비 고지서 사진. 동·호수가 보이면 가리고 올려도 된다(단지 이름만 확인). 확인하는 즉시 파일을 지운다. */
  @PostMapping(value = "/verification", consumes = "multipart/form-data")
  Map<String, Object> verify(@RequestParam String buildingId, @RequestParam MultipartFile file, HttpServletRequest request) throws IOException {
    return Map.of("id", service.requestVerification(sessions.require(request), buildingId, file.getInputStream(), file.getContentType(), file.getSize()));
  }
}
