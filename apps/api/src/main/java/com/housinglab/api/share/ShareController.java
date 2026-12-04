package com.housinglab.api.share;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
public class ShareController {
  private final ShareService service;

  public ShareController(ShareService service) {
    this.service = service;
  }

  public record CreateRequest(String kind, JsonNode payload) {}

  @PostMapping("/api/v1/shares")
  Map<String, String> create(@RequestBody CreateRequest body, HttpServletRequest request) {
    String client = request.getHeader("X-Forwarded-For");
    if (client == null || client.isBlank()) client = request.getRemoteAddr();
    return Map.of("id", service.create(body.kind(), body.payload(), client.split(",")[0].trim()));
  }

  @GetMapping("/api/v1/shares/{id}")
  ShareService.Share get(@PathVariable String id) {
    return service.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "공유 카드를 찾을 수 없거나 기간이 지났어요."));
  }
}
