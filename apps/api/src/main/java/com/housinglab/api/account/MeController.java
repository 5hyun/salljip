package com.housinglab.api.account;

import static com.housinglab.api.account.AccountModels.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 내 정보. 모든 저장은 로그인 + 약관 동의 뒤에만. */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {
  private final SessionService sessions;
  private final AccountService accounts;
  private final AccountRepository repository;
  private final ObjectProvider<AccountService.CommunityFileCleaner> cleaner;
  private final IdentityService identity;

  public MeController(SessionService sessions, AccountService accounts, AccountRepository repository,
      ObjectProvider<AccountService.CommunityFileCleaner> cleaner, IdentityService identity) {
    this.identity = identity;
    this.sessions = sessions;
    this.accounts = accounts;
    this.repository = repository;
    this.cleaner = cleaner;
  }

  @PostMapping("/agreement")
  Map<String, Object> agree(@RequestBody AgreementRequest body, HttpServletRequest request) {
    var user = sessions.require(request);
    // 본인인증이 켜져 있으면 가입 마무리(약관 동의) 전에 반드시 인증. 키가 없는 동안은 요구하지 않는다.
    if (identity.enabled() && !identity.verified(user.id()))
      throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "휴대폰 본인인증을 먼저 해 주세요.");
    accounts.agree(user, body);
    return Map.of("ok", true);
  }

  @PatchMapping("/settings")
  User settings(@RequestBody SettingsRequest body, HttpServletRequest request) {
    var user = sessions.requireAgreed(request);
    accounts.updateSettings(user, body);
    return repository.findById(user.id()).orElseThrow();
  }

  @GetMapping("/favorites")
  List<String> favorites(HttpServletRequest request) {
    return repository.favorites(sessions.requireAgreed(request).id());
  }

  @PutMapping("/favorites/{buildingId}")
  Map<String, Object> addFavorite(@PathVariable String buildingId, HttpServletRequest request) {
    accounts.addFavorite(sessions.requireAgreed(request), buildingId);
    return Map.of("ok", true);
  }

  @DeleteMapping("/favorites/{buildingId}")
  Map<String, Object> removeFavorite(@PathVariable String buildingId, HttpServletRequest request) {
    repository.removeFavorite(sessions.requireAgreed(request).id(), AccountService.uuid(buildingId));
    return Map.of("ok", true);
  }

  public record CompareRequest(List<String> buildingIds) {}

  @GetMapping("/compare-lists")
  List<CompareList> compareLists(HttpServletRequest request) {
    return repository.compareLists(sessions.requireAgreed(request).id());
  }

  @PostMapping("/compare-lists")
  Map<String, Object> addCompare(@RequestBody CompareRequest body, HttpServletRequest request) {
    return Map.of("id", accounts.addCompareList(sessions.requireAgreed(request), body.buildingIds()));
  }

  @DeleteMapping("/compare-lists/{id}")
  Map<String, Object> removeCompare(@PathVariable String id, HttpServletRequest request) {
    repository.removeCompareList(sessions.requireAgreed(request).id(), AccountService.uuid(id));
    return Map.of("ok", true);
  }

  @GetMapping("/saved-results")
  List<SavedResult> savedResults(HttpServletRequest request) {
    return repository.savedResults(sessions.requireAgreed(request).id());
  }

  @PostMapping("/saved-results")
  Map<String, Object> save(@RequestBody SaveResultRequest body, HttpServletRequest request) {
    return Map.of("id", accounts.saveResult(sessions.requireAgreed(request), body));
  }

  @DeleteMapping("/saved-results/{id}")
  Map<String, Object> removeSaved(@PathVariable String id, HttpServletRequest request) {
    repository.removeSavedResult(sessions.requireAgreed(request).id(), AccountService.uuid(id));
    return Map.of("ok", true);
  }

  /** 저장 목록 화면에 단지 이름을 붙이기 위한 조회(공개 정보, 최대 50곳). */
  @GetMapping("/building-names")
  List<Map<String, Object>> buildingNames(@org.springframework.web.bind.annotation.RequestParam List<String> ids, HttpServletRequest request) {
    sessions.require(request);
    var clean = ids.stream().limit(50).map(AccountService::uuid).toList();
    if (clean.isEmpty()) return List.of();
    return repository.buildingNames(clean);
  }

  @PostMapping("/merge")
  Map<String, Integer> merge(@RequestBody MergeRequest body, HttpServletRequest request) {
    return accounts.merge(sessions.requireAgreed(request), body);
  }

  @GetMapping("/deletion-preview")
  DeletionPreview preview(HttpServletRequest request) {
    return accounts.deletionPreview(sessions.require(request));
  }

  public record DeleteRequest(boolean confirm) {}

  @DeleteMapping
  Map<String, Object> delete(@RequestBody DeleteRequest body, HttpServletRequest request, HttpServletResponse response) {
    if (body == null || !body.confirm()) throw new IllegalArgumentException("탈퇴 확인이 필요해요.");
    var user = sessions.require(request);
    accounts.delete(user, cleaner.getIfAvailable(() -> userId -> {}));
    sessions.end(request, response);
    return Map.of("ok", true);
  }
}
