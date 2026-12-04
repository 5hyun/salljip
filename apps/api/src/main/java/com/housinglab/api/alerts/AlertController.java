package com.housinglab.api.alerts;

import com.housinglab.api.account.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
public class AlertController {
  private final AlertService service;
  private final SessionService sessions;

  public AlertController(AlertService service, SessionService sessions) {
    this.service = service;
    this.sessions = sessions;
  }

  @GetMapping("/alerts")
  List<AlertService.Subscription> list(HttpServletRequest request) {
    return service.subscriptions(sessions.requireAgreed(request).id());
  }

  @PostMapping("/alerts")
  Map<String, Object> subscribe(@RequestBody AlertService.SubscribeRequest body, HttpServletRequest request) {
    return Map.of("id", service.subscribe(sessions.requireAgreed(request).id(), body));
  }

  @DeleteMapping("/alerts/{id}")
  Map<String, Object> unsubscribe(@PathVariable String id, HttpServletRequest request) {
    service.unsubscribe(sessions.requireAgreed(request).id(), id);
    return Map.of("ok", true);
  }

  @GetMapping("/notifications")
  List<AlertService.Notification> notifications(HttpServletRequest request) {
    return service.notifications(sessions.requireAgreed(request).id());
  }

  @PostMapping("/notifications/read")
  Map<String, Object> read(HttpServletRequest request) {
    service.markRead(sessions.requireAgreed(request).id());
    return Map.of("ok", true);
  }
}
