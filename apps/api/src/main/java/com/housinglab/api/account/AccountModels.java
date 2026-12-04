package com.housinglab.api.account;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class AccountModels {
  private AccountModels() {}

  public record User(
      String id, String provider, String nickname, boolean agreed, boolean marketingOptIn,
      boolean easyLanguage, boolean largeText, boolean alertsEnabled, boolean showComplexBadge,
      String communityStatus, Instant createdAt) {}

  /** 소셜 제공자에서 받은 값. subject는 해시해서만 저장한다. */
  public record SocialProfile(String subject, String nickname) {}

  public record ProviderInfo(String id, String label, boolean available) {}

  public record MeResponse(User user, String verifiedBuildingId) {}

  public record AgreementRequest(boolean terms, boolean privacy, boolean marketing, String nickname) {}

  public record SettingsRequest(Boolean easyLanguage, Boolean largeText, Boolean marketingOptIn, Boolean alertsEnabled, Boolean showComplexBadge, String nickname) {}

  public record SavedResult(String id, String kind, String title, Map<String, Object> params, Instant createdAt) {}

  public record SaveResultRequest(String kind, String title, Map<String, Object> params) {}

  public record CompareList(String id, List<String> buildingIds, Instant createdAt) {}

  /** 로그인 전 이 기기에 모아 둔 것. 로그인하면 계정으로 합친다. */
  public record MergeRequest(List<String> favorites, List<List<String>> compareLists) {}

  public record DeletionPreview(int favorites, int compareLists, int savedResults, int notifications, int posts, int comments, boolean verifiedComplex) {}
}
