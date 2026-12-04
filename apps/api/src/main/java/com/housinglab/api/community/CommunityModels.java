package com.housinglab.api.community;

import java.time.Instant;
import java.util.List;

public final class CommunityModels {
  private CommunityModels() {}

  public static final List<String> CATEGORIES = List.of("이사", "학교", "육아", "대출", "자유");
  /** 광고로 받을 수 있는 생활 제휴 분류. 분양·매물·중개사는 받지 않는다. */
  public static final List<String> AD_CATEGORIES = List.of("이사", "입주청소", "인테리어", "가전가구렌탈", "생활서비스");

  public record Badge(String buildingId, String buildingName) {}

  public record PostSummary(String id, String board, String category, String title, String authorNickname, Badge badge,
      int likeCount, int commentCount, boolean hidden, Instant createdAt) {}

  public record Comment(String id, String parentId, String authorNickname, String body, boolean hidden, boolean mine, Instant createdAt) {}

  public record PostDetail(String id, String board, String buildingId, String category, String title, String body, String authorNickname,
      Badge badge, int likeCount, boolean liked, boolean mine, boolean hidden, String hiddenMessage, Instant createdAt, List<Comment> comments) {}

  public record Pin(String id, String kind, String title, String body, String linkUrl, String advertiser, String adCategory) {}

  public record BoardPage(List<Pin> pins, List<PostSummary> posts, boolean hasMore, int nextOffset, String rule) {}

  public record WritePost(String board, String buildingId, String category, String title, String body) {}

  public record WriteComment(String parentId, String body) {}

  public record ReportRequest(String reason) {}

  public record WriteResult(String id, boolean hidden, String message) {}

  public record Verification(String id, String userId, String nickname, String buildingId, String buildingName, String status,
      boolean hasFile, Instant createdAt) {}

  public record PinRequest(String kind, String board, String regionCode, String adCategory, String advertiser, String title, String body,
      String linkUrl, Boolean active) {}

  public record Sanction(String userId, String action, String reason) {}

  public record ReportedItem(String targetType, String targetId, String title, String body, String status, String hiddenReason,
      int reportCount, List<String> reasons, String authorId, String authorNickname) {}
}
