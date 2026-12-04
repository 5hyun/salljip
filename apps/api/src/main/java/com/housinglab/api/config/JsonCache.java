package com.housinglab.api.config;

import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 캐시 도우미. 값은 JSON 문자열로 저장하고 꺼낼 때 지정한 타입으로 읽는다.
 * 캐시가 꺼져 있거나 Redis 가 죽어도 supplier 를 바로 불러 결과를 돌려준다.
 */
@Component
public class JsonCache {
  private static final Logger log = LoggerFactory.getLogger(JsonCache.class);
  private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();
  private final CacheManager caches;

  public JsonCache(CacheManager caches) {
    this.caches = caches;
  }

  public <T> T get(String cacheName, String key, TypeReference<T> type, Supplier<T> loader) {
    Cache cache = caches.getCache(cacheName);
    if (cache == null) return loader.get();
    try {
      var hit = cache.get(key, String.class);
      if (hit != null) return JSON.readValue(hit, type);
    } catch (RuntimeException e) {
      log.warn("캐시 읽기 실패({}): {}", cacheName, e.getMessage());
    }
    T value = loader.get();
    if (value == null) return null;
    try {
      cache.put(key, JSON.writeValueAsString(value));
    } catch (RuntimeException e) {
      log.warn("캐시 쓰기 실패({}): {}", cacheName, e.getMessage());
    }
    return value;
  }

  /** 수집 후 거래 데이터에 의존하는 캐시를 비운다(모든 api 파드가 같은 Redis 를 보므로 한 번이면 된다). */
  public void clearTradeCaches() {
    for (String name : CacheConfig.TRADE_CACHES) {
      try {
        Cache cache = caches.getCache(name);
        if (cache != null) cache.clear();
      } catch (RuntimeException e) {
        log.warn("캐시 비우기 실패({}): {}", name, e.getMessage());
      }
    }
  }
}
