package com.housinglab.api.school;

import com.housinglab.api.ingestion.MolitResponseParser;
import com.housinglab.api.school.SchoolLocationRecord.CoordinateKind;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 전국초중등학교위치표준데이터에서 서울의 운영 중인 초·중·고만 schools 에 적재한다.
 * 같은 학교ID로 다시 받으면 갱신하고, 운영 상태가 바뀐(폐교·휴교 등) 학교는 지운다.
 */
@Service
public class SchoolIngestionService {
  private static final Logger log = LoggerFactory.getLogger(SchoolIngestionService.class);
  static final String SOURCE_ID = "SCHOOL_LOCATION_STD";
  static final Map<String, String> SEOUL_FILTER = Map.of("cddcNm", "서울특별시교육청");

  private final SchoolLocationClient client;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final int projectedSrid;

  public SchoolIngestionService(
      SchoolLocationClient client, JdbcTemplate jdbc, TransactionTemplate tx,
      // 좌표가 미터 단위로 오면 이 좌표계로 보고 WGS84로 바꾼다(기본 EPSG:5186 중부원점 GRS80).
      @Value("${housing-lab.schools.projected-srid:5186}") int projectedSrid) {
    this.client = client;
    this.jdbc = jdbc;
    this.tx = tx;
    this.projectedSrid = projectedSrid;
  }

  public record Summary(
      int fetched, int seoul, int upserted, int skippedLevel, int notOperating, int removed,
      int transformed, int invalidCoordinates, String dataAsOf) {}

  public Summary ingestSeoul() {
    if (!client.configured()) throw new IllegalStateException("DATA_GO_KR_API_KEY 가 설정되지 않았습니다.");
    var items = fetchAll(SEOUL_FILTER);
    if (items.isEmpty()) {
      // 교육청 이름 필터를 서버가 받지 않으면 전국을 받아 아래에서 서울만 고른다.
      log.info("서울 필터 결과가 없어 전국 데이터를 받아 서울만 고릅니다.");
      items = fetchAll(Map.of());
    }
    return storeSeoul(items);
  }

  /**
   * 같은 표준데이터를 포털 "파일 다운로드"(CSV, CP949 또는 UTF-8)로 받은 경우. API 장애·키 발급 전 확인용.
   * 열 이름(학교ID, 학교명, …)을 API 필드명으로 바꿔 같은 적재 과정을 탄다.
   */
  public Summary ingestSeoulFromFile(Path file) throws IOException {
    return storeSeoul(readStandardCsv(file));
  }

  static final Map<String, String> CSV_COLUMNS = Map.ofEntries(
      Map.entry("학교ID", "schoolId"), Map.entry("학교명", "schoolNm"), Map.entry("학교급구분", "schoolSe"),
      Map.entry("설립형태", "fondType"), Map.entry("운영상태", "operSttus"), Map.entry("소재지지번주소", "lnmadr"),
      Map.entry("소재지도로명주소", "rdnmadr"), Map.entry("시도교육청코드", "cddcCode"), Map.entry("시도교육청명", "cddcNm"),
      Map.entry("위도", "latitude"), Map.entry("경도", "longitude"), Map.entry("데이터기준일자", "referenceDate"));

  static List<Map<String, String>> readStandardCsv(Path file) throws IOException {
    byte[] bytes = Files.readAllBytes(file);
    String text;
    try {
      text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes)).toString();
    } catch (CharacterCodingException e) {
      text = new String(bytes, Charset.forName("MS949"));
    }
    if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
    var lines = text.split("\\r?\\n");
    if (lines.length == 0) return List.of();
    var header = splitCsv(lines[0]).stream().map(String::trim).toList();
    if (!header.contains("학교ID") || !header.contains("위도")) throw new IllegalArgumentException("전국초중등학교위치표준데이터 CSV 형식이 아닙니다.");
    var items = new ArrayList<Map<String, String>>();
    for (int i = 1; i < lines.length; i++) {
      if (lines[i].isBlank()) continue;
      var cells = splitCsv(lines[i]);
      var item = new HashMap<String, String>();
      for (int c = 0; c < header.size() && c < cells.size(); c++) {
        var key = CSV_COLUMNS.get(header.get(c));
        if (key != null) item.put(key, cells.get(c).trim());
      }
      items.add(item);
    }
    return items;
  }

  /** 따옴표("...", "" 이스케이프)를 지원하는 CSV 한 줄 분리. */
  static List<String> splitCsv(String line) {
    var cells = new ArrayList<String>();
    var current = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (quoted) {
        if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { current.append('"'); i++; }
        else if (ch == '"') quoted = false;
        else current.append(ch);
      } else if (ch == '"') quoted = true;
      else if (ch == ',') { cells.add(current.toString()); current.setLength(0); }
      else current.append(ch);
    }
    cells.add(current.toString());
    return cells;
  }

  Summary storeSeoul(List<Map<String, String>> items) {
    var keep = new ArrayList<Object[]>();
    var closedIds = new ArrayList<String>();
    int seoul = 0, skippedLevel = 0, notOperating = 0, transformed = 0, invalid = 0;
    java.time.LocalDate asOf = null;
    for (var item : items) {
      var record = SchoolLocationRecord.from(item);
      if (!record.seoul() || record.schoolId().isBlank()) continue;
      seoul++;
      if (record.level() == null) { skippedLevel++; continue; }
      if (!record.operating()) { notOperating++; closedIds.add(record.schoolId()); continue; }
      double[] lngLat = toWgs84(record);
      if (lngLat == null) {
        invalid++;
        log.warn("좌표를 해석할 수 없어 건너뜀: {} ({})", record.name(), record.schoolId());
        continue;
      }
      if (record.coordinateKind() != CoordinateKind.WGS84) transformed++;
      if (record.referenceDate() != null && (asOf == null || record.referenceDate().isAfter(asOf))) asOf = record.referenceDate();
      keep.add(new Object[] {record, lngLat});
    }

    var dataAsOf = asOf;
    int[] counts = tx.execute(status -> {
      int upserted = 0, removed = 0;
      for (var row : keep) {
        var record = (SchoolLocationRecord) row[0];
        var lngLat = (double[]) row[1];
        upserted += jdbc.update("""
            INSERT INTO schools(id, source_school_id, name, level, founding_type, address, geom, source, data_as_of, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ST_SetSRID(ST_MakePoint(?, ?), 4326), ?, ?, now())
            ON CONFLICT (source, source_school_id) DO UPDATE
               SET name = EXCLUDED.name, level = EXCLUDED.level, founding_type = EXCLUDED.founding_type,
                   address = EXCLUDED.address, geom = EXCLUDED.geom, data_as_of = EXCLUDED.data_as_of, updated_at = now()""",
            UUID.randomUUID(), record.schoolId(), record.name(), record.level().name(), record.foundingType(),
            record.address(), lngLat[0], lngLat[1], SOURCE_ID,
            record.referenceDate() == null ? (dataAsOf == null ? null : Date.valueOf(dataAsOf)) : Date.valueOf(record.referenceDate()));
      }
      for (var closed : closedIds) {
        removed += jdbc.update("DELETE FROM schools WHERE source = ? AND source_school_id = ?", SOURCE_ID, closed);
      }
      return new int[] {upserted, removed};
    });

    return new Summary(items.size(), seoul, counts[0], skippedLevel, notOperating, counts[1], transformed, invalid,
        dataAsOf == null ? null : dataAsOf.toString());
  }

  private List<Map<String, String>> fetchAll(Map<String, String> filters) {
    var items = new ArrayList<Map<String, String>>();
    for (int page = 1; ; page++) {
      MolitResponseParser.Page result = client.fetch(page, filters);
      items.addAll(result.items());
      log.info("학교위치 표준데이터 {}쪽: {}건 (누적 {} / 전체 {})", page, result.items().size(), items.size(), result.totalCount());
      if (result.items().isEmpty() || items.size() >= result.totalCount()) break;
    }
    return items;
  }

  /** @return [경도, 위도] (WGS84). 해석할 수 없으면 null. */
  double[] toWgs84(SchoolLocationRecord record) {
    return switch (record.coordinateKind()) {
      case WGS84 -> new double[] {record.x(), record.y()};
      case WGS84_SWAPPED -> new double[] {record.y(), record.x()};
      case PROJECTED -> {
        var point = jdbc.queryForObject(
            "SELECT ST_X(p), ST_Y(p) FROM (SELECT ST_Transform(ST_SetSRID(ST_MakePoint(?, ?), ?), 4326) AS p) t",
            (rs, i) -> new double[] {rs.getDouble(1), rs.getDouble(2)}, record.x(), record.y(), projectedSrid);
        yield point != null && SchoolLocationRecord.inKoreaLng(point[0]) && SchoolLocationRecord.inKoreaLat(point[1]) ? point : null;
      }
      case INVALID -> null;
    };
  }
}
