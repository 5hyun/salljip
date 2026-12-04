package com.housinglab.api.complex;

import static com.housinglab.api.complex.ComplexModels.*;

import com.housinglab.api.config.CacheConfig;
import com.housinglab.api.config.JsonCache;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;

@Service
public class ComplexService {
  static final List<String> TYPES = List.of("SALE", "JEONSE", "MONTHLY");
  static final int MAX_PAGE_SIZE = 50;

  private final ComplexRepository repo;
  private final JsonCache cache;

  public ComplexService(ComplexRepository repo, JsonCache cache) {
    this.repo = repo;
    this.cache = cache;
  }

  public ComplexDetail detail(String id) {
    UUID uuid = parseId(id);
    return cache.get(CacheConfig.COMPLEX, id, new TypeReference<ComplexDetail>() {}, () -> load(uuid));
  }

  private ComplexDetail load(UUID id) {
    var info = repo.info(id).orElseThrow(() -> new NotFound("단지를 찾을 수 없어요."));
    int[] counts = repo.counts(id);
    return new ComplexDetail(info, repo.areas(id), card(id, "SALE"), card(id, "JEONSE"), counts[0], counts[1], counts[2],
        repo.dataAsOf(), SOURCE, SOURCE_URL);
  }

  PriceCard card(UUID id, String type) {
    var latest = repo.latest(id, type).orElse(null);
    if (latest == null) return null;
    LocalDate from = latest.contractDate().minusMonths(3);
    var prices = repo.prices(id, type, latest.areaM2(), from);
    Long median = PriceStats.median(prices);
    var max = repo.maxPrice(id, type, latest.areaM2()).orElse(null);
    Long maxPrice = max == null ? null : max[0];
    return new PriceCard(type, latest, median, prices.size(), from, maxPrice,
        max == null ? null : LocalDate.ofEpochDay(max[1]), maxPrice == null ? null : latest.priceKrw() - maxPrice);
  }

  public TradePage trades(String id, String type, List<BigDecimal> areas, String period, String sort, int page, int size) {
    UUID uuid = parseId(id);
    String t = type(type);
    if (page < 0) throw new IllegalArgumentException("page는 0 이상이어야 해요.");
    if (size < 1 || size > MAX_PAGE_SIZE) throw new IllegalArgumentException("size는 1~" + MAX_PAGE_SIZE + " 사이여야 해요.");
    if (!"recent".equals(sort) && !"price".equals(sort)) throw new IllegalArgumentException("sort는 recent 또는 price 여야 해요.");
    LocalDate from = from(period);
    String key = String.join("|", id, t, String.valueOf(areas), period, sort, String.valueOf(page), String.valueOf(size));
    return cache.get(CacheConfig.COMPLEX_TRADES, key, new TypeReference<TradePage>() {}, () -> {
      var q = new ComplexRepository.TradeQuery(uuid, t, areas, from, sort, page, size, true);
      return new TradePage(repo.trades(q), repo.countTrades(q), page, size, repo.dataAsOf(), SOURCE);
    });
  }

  public Series series(String id, String type, List<BigDecimal> areas, String period) {
    UUID uuid = parseId(id);
    String t = type(type);
    LocalDate from = from(period);
    String key = String.join("|", id, t, String.valueOf(areas), period);
    return cache.get(CacheConfig.COMPLEX_SERIES, key, new TypeReference<Series>() {},
        () -> new Series(t, repo.series(uuid, t, areas, from), repo.dataAsOf(), SOURCE));
  }

  public SearchResult search(String raw) {
    String q = raw == null ? "" : raw.trim();
    if (q.length() < 1) return new SearchResult(List.of(), List.of(), List.of());
    if (q.length() > 40) q = q.substring(0, 40);
    String query = q.replace("%", "").replace("_", "");
    return cache.get(CacheConfig.SEARCH, query, new TypeReference<SearchResult>() {},
        () -> new SearchResult(repo.searchComplexes(query, 8), repo.searchPlaces(query, 5), repo.searchSchools(query, 5)));
  }

  static LocalDate from(String period) {
    var today = LocalDate.now(ComplexRepository.SEOUL);
    return switch (period == null ? "3y" : period) {
      case "1y" -> today.minusYears(1);
      case "3y" -> today.minusYears(3);
      case "5y" -> today.minusYears(5);
      case "all" -> null;
      default -> throw new IllegalArgumentException("period는 1y, 3y, 5y, all 중 하나여야 해요.");
    };
  }

  static String type(String type) {
    String t = type == null ? "SALE" : type.toUpperCase(java.util.Locale.ROOT);
    if (!TYPES.contains(t)) throw new IllegalArgumentException("type은 SALE, JEONSE, MONTHLY 중 하나여야 해요.");
    return t;
  }

  static UUID parseId(String id) {
    try {
      return UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      throw new NotFound("단지를 찾을 수 없어요.");
    }
  }

  public static class NotFound extends org.springframework.web.server.ResponseStatusException {
    public NotFound(String message) { super(org.springframework.http.HttpStatus.NOT_FOUND, message); }
  }

  public String dataAsOf() {
    return repo.dataAsOf();
  }
}
