package com.housinglab.api.common;

import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 같은 이미지를 두 역할로 띄운다.
 * api: 조회 트래픽만 받는다(스케줄 작업 없음). worker: 수집·배치만 돈다. all: 로컬 개발용(둘 다).
 * 수집 장애나 외부 API 지연이 조회 서비스로 번지지 않게 하려는 분리다.
 */
@Component
public class AppRole {
  private final String role;

  public AppRole(@Value("${housing-lab.role:all}") String role) {
    this.role = role.trim().toLowerCase(Locale.ROOT);
    if (!this.role.equals("api") && !this.role.equals("worker") && !this.role.equals("all")) {
      throw new IllegalArgumentException("APP_ROLE 은 api, worker, all 중 하나여야 합니다: " + role);
    }
  }

  public static AppRole of(String role) { return new AppRole(role); }

  /** 스케줄 작업(수집·동기화·정리)을 돌리는 역할인지. */
  public boolean runsJobs() { return !role.equals("api"); }

  public String name() { return role; }
}
