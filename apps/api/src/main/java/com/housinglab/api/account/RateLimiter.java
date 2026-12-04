package com.housinglab.api.account;

import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** IP별 토큰 버킷(메모리). 로그인 시작·개발 로그인 남용 방지용. 파드마다 따로 센다. */
@Component
public class RateLimiter {
  static final int CAPACITY = 10;
  static final double REFILL_PER_SECOND = 10.0 / 60.0;
  private final ConcurrentHashMap<String, double[]> buckets = new ConcurrentHashMap<>();

  public boolean tryAcquire(String key) {
    return tryAcquire(key, System.nanoTime());
  }

  boolean tryAcquire(String key, long nowNanos) {
    if (buckets.size() > 50_000) buckets.clear();
    var b = buckets.computeIfAbsent(key, k -> new double[] {CAPACITY, nowNanos});
    synchronized (b) {
      double elapsed = (nowNanos - b[1]) / 1e9;
      b[0] = Math.min(CAPACITY, b[0] + elapsed * REFILL_PER_SECOND);
      b[1] = nowNanos;
      if (b[0] < 1) return false;
      b[0] -= 1;
      return true;
    }
  }
}
