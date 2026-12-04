package com.housinglab.api.config;

import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.SimpleCacheErrorHandler;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext;

/**
 * 조회 캐시. REDIS_HOST 가 있으면 Redis(파드 여러 개가 같은 캐시를 씀), 없으면 캐시 없음.
 * Redis 장애 시 캐시 오류는 삼키고 DB로 바로 조회한다(서비스가 죽지 않게).
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {
  private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

  public static final String MAP_LISTINGS = "mapListings";
  public static final String COMPLEX = "complex";
  public static final String COMPLEX_TRADES = "complexTrades";
  public static final String COMPLEX_SERIES = "complexSeries";
  public static final String SEARCH = "search";
  public static final String REGION_PRICES = "regionPrices";

  /** 수집이 끝나면 비우는 캐시들(거래 데이터에 의존). */
  public static final String[] TRADE_CACHES = {MAP_LISTINGS, COMPLEX, COMPLEX_TRADES, COMPLEX_SERIES, SEARCH};

  static final Map<String, Duration> TTL = Map.of(
      MAP_LISTINGS, Duration.ofMinutes(10),
      COMPLEX, Duration.ofMinutes(30),
      COMPLEX_TRADES, Duration.ofMinutes(30),
      COMPLEX_SERIES, Duration.ofMinutes(30),
      SEARCH, Duration.ofMinutes(30),
      REGION_PRICES, Duration.ofHours(6));

  private final String redisHost;

  public CacheConfig(@Value("${housing-lab.cache.redis-host:}") String redisHost) {
    this.redisHost = redisHost.trim();
  }

  public boolean redisEnabled() { return !redisHost.isEmpty(); }

  @Bean
  @org.springframework.context.annotation.Primary
  public CacheManager cacheManager(org.springframework.beans.factory.ObjectProvider<RedisConnectionFactory> connectionFactory) {
    if (!redisEnabled()) {
      log.info("캐시 꺼짐(REDIS_HOST 없음)");
      return new NoOpCacheManager();
    }
    // 값은 JSON 문자열로 넣고, 꺼낼 때 JsonCache 가 정확한 타입으로 읽는다.
    var serializer = RedisSerializationContext.SerializationPair.fromSerializer(org.springframework.data.redis.serializer.RedisSerializer.string());
    var base = RedisCacheConfiguration.defaultCacheConfig()
        .disableCachingNullValues()
        .serializeValuesWith(serializer)
        .prefixCacheNameWith("mp:v1:");
    var builder = RedisCacheManager.builder(connectionFactory.getObject())
        .cacheDefaults(base.entryTtl(Duration.ofMinutes(10)))
        .initialCacheNames(TTL.keySet())
        .enableStatistics();
    TTL.forEach((name, ttl) -> builder.withCacheConfiguration(name, base.entryTtl(ttl)));
    log.info("Redis 캐시 켜짐: {}", redisHost);
    return builder.build();
  }

  @Override
  public CacheErrorHandler errorHandler() {
    return new SimpleCacheErrorHandler() {
      @Override public void handleCacheGetError(RuntimeException e, org.springframework.cache.Cache cache, Object key) { log.warn("캐시 읽기 실패({}): {}", cache.getName(), e.getMessage()); }
      @Override public void handleCachePutError(RuntimeException e, org.springframework.cache.Cache cache, Object key, Object value) { log.warn("캐시 쓰기 실패({}): {}", cache.getName(), e.getMessage()); }
      @Override public void handleCacheEvictError(RuntimeException e, org.springframework.cache.Cache cache, Object key) { log.warn("캐시 삭제 실패({}): {}", cache.getName(), e.getMessage()); }
      @Override public void handleCacheClearError(RuntimeException e, org.springframework.cache.Cache cache) { log.warn("캐시 비우기 실패({}): {}", cache.getName(), e.getMessage()); }
    };
  }
}
