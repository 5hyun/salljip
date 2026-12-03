package com.housinglab.api.school;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 한국교육시설안전원 학구도 공공데이터 중 초등학교통학구역(SHP)과 학교학구도연계정보(CSV)를
 * school_zones / school_zone_schools 에 넣는다. 서울만 넣고, 넣을 때마다 통째로 바꾼다.
 */
@Service
public class SchoolZoneImporter {
  static final String SEOUL_OFFICE = "서울특별시교육청";
  static final String ELEMENTARY = "초등학교";
  /** 학구도 SHP 좌표계(Korea 2000 / Central Belt 2010). .prj 에 적혀 있다. */
  static final int SHP_SRID = 5186;
  private static final Charset KOREAN = Charset.forName("MS949");

  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;

  public SchoolZoneImporter(JdbcTemplate jdbc, TransactionTemplate tx) {
    this.jdbc = jdbc;
    this.tx = tx;
  }

  public record Summary(int zonesRead, int seoulZones, int sharedZones, int links, int linksWithoutSchool, String dataAsOf) {}

  record ZoneRow(String zoneId, String name, boolean shared, String office, LocalDate baseDate, String wkt) {}

  record LinkRow(String zoneId, String schoolId, String schoolName, String level) {}

  /** @param shapes 포털에서 받은 zip 그대로, 또는 .shp 경로(같은 폴더에 .dbf 필요) */
  public Summary importSeoul(Path shapes, Path linkCsv) throws IOException {
    var features = readFeatures(shapes);
    var zones = new ArrayList<ZoneRow>();
    for (var feature : features) {
      var zone = toZone(feature);
      if (zone != null && SEOUL_OFFICE.equals(zone.office())) zones.add(zone);
    }
    if (zones.isEmpty()) throw new IllegalArgumentException("서울 통학구역이 없습니다. 파일을 확인해 주세요.");
    var zoneIds = new HashSet<String>();
    zones.forEach(zone -> zoneIds.add(zone.zoneId()));
    var links = parseLinks(decode(Files.readAllBytes(linkCsv))).stream()
        .filter(link -> ELEMENTARY.equals(link.level()) && zoneIds.contains(link.zoneId()))
        .toList();

    LocalDate asOf = zones.stream().map(ZoneRow::baseDate).filter(d -> d != null).max(LocalDate::compareTo).orElse(null);
    tx.executeWithoutResult(status -> {
      jdbc.update("DELETE FROM school_zones");
      for (var zone : zones) {
        jdbc.update("""
            INSERT INTO school_zones(zone_id, name, shared, education_office, geom, data_as_of)
            VALUES (?, ?, ?, ?,
                    ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_Transform(ST_GeomFromText(?, ?), 4326)), 3)),
                    ?)""",
            zone.zoneId(), zone.name(), zone.shared(), zone.office(), zone.wkt(), SHP_SRID,
            zone.baseDate() == null ? null : Date.valueOf(zone.baseDate()));
      }
      for (var link : links) {
        jdbc.update("INSERT INTO school_zone_schools(zone_id, source_school_id, school_name) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
            link.zoneId(), link.schoolId(), link.schoolName());
      }
    });

    Integer missing = jdbc.queryForObject("""
        SELECT COUNT(*) FROM school_zone_schools zs
         WHERE NOT EXISTS (SELECT 1 FROM schools s WHERE s.source_school_id = zs.source_school_id AND s.level = 'ELEMENTARY')""",
        Integer.class);
    int shared = (int) zones.stream().filter(ZoneRow::shared).count();
    return new Summary(features.size(), zones.size(), shared, links.size(), missing == null ? 0 : missing,
        asOf == null ? null : asOf.toString());
  }

  static List<ShapefileReader.Feature> readFeatures(Path shapes) throws IOException {
    byte[] shp = null;
    byte[] dbf = null;
    if (shapes.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
      try (var zip = new ZipFile(shapes.toFile(), KOREAN)) {
        for (var entries = zip.entries(); entries.hasMoreElements(); ) {
          var entry = entries.nextElement();
          var name = entry.getName().toLowerCase(Locale.ROOT);
          try (var in = zip.getInputStream(entry)) {
            if (name.endsWith(".shp")) shp = in.readAllBytes();
            else if (name.endsWith(".dbf")) dbf = in.readAllBytes();
          }
        }
      }
    } else {
      var name = shapes.getFileName().toString();
      var base = name.substring(0, name.length() - 4);
      shp = Files.readAllBytes(shapes);
      dbf = Files.readAllBytes(shapes.resolveSibling(base + ".dbf"));
    }
    if (shp == null || dbf == null) throw new IllegalArgumentException("zip 안에 .shp 와 .dbf 가 모두 있어야 합니다.");
    return ShapefileReader.read(shp, dbf, KOREAN);
  }

  /** 도형이 없거나 학구ID가 비면 null. HAKGUDO_GB 1 = 공동통학구역. */
  static ZoneRow toZone(ShapefileReader.Feature feature) {
    var a = feature.attributes();
    var zoneId = a.getOrDefault("HAKGUDO_ID", "");
    if (zoneId.isBlank() || feature.rings().isEmpty()) return null;
    return new ZoneRow(zoneId, a.getOrDefault("HAKGUDO_NM", zoneId), "1".equals(a.get("HAKGUDO_GB")),
        a.getOrDefault("EDU_UP_NM", ""), parseDate(a.get("BASE_DT")), multiPolygonWkt(feature.rings()));
  }

  /**
   * SHP 규칙대로 시계 방향 링은 외곽, 반시계 방향 링은 구멍으로 보고 MULTIPOLYGON WKT를 만든다.
   * 구멍은 그 첫 점을 품은 외곽에 붙이고, 못 찾으면 바로 앞 외곽에 붙인다. 남는 오류는 ST_MakeValid 가 고친다.
   */
  static String multiPolygonWkt(List<double[]> rings) {
    var outers = new ArrayList<List<double[]>>();
    var holes = new ArrayList<double[]>();
    for (var ring : rings) {
      if (ring.length < 8) continue;
      if (signedArea(ring) <= 0) outers.add(new ArrayList<>(List.of(ring)));
      else holes.add(ring);
    }
    if (outers.isEmpty()) {
      // 방향이 뒤집힌 파일이면 모두 외곽으로 본다.
      holes.forEach(ring -> outers.add(new ArrayList<>(List.of(ring))));
      holes.clear();
    }
    for (var hole : holes) {
      var owner = outers.stream().filter(polygon -> contains(polygon.getFirst(), hole[0], hole[1])).findFirst()
          .orElse(outers.getLast());
      owner.add(hole);
    }
    var wkt = new StringBuilder("MULTIPOLYGON(");
    for (int p = 0; p < outers.size(); p++) {
      if (p > 0) wkt.append(',');
      wkt.append('(');
      var polygon = outers.get(p);
      for (int r = 0; r < polygon.size(); r++) {
        if (r > 0) wkt.append(',');
        appendRing(wkt, polygon.get(r));
      }
      wkt.append(')');
    }
    return wkt.append(')').toString();
  }

  private static void appendRing(StringBuilder wkt, double[] ring) {
    wkt.append('(');
    for (int i = 0; i < ring.length; i += 2) {
      if (i > 0) wkt.append(',');
      wkt.append(ring[i]).append(' ').append(ring[i + 1]);
    }
    // 닫히지 않은 링은 첫 점으로 닫는다.
    if (ring[0] != ring[ring.length - 2] || ring[1] != ring[ring.length - 1]) wkt.append(',').append(ring[0]).append(' ').append(ring[1]);
    wkt.append(')');
  }

  /** 신발끈 공식. 양수면 반시계, 음수면 시계 방향. */
  static double signedArea(double[] ring) {
    double sum = 0;
    for (int i = 0; i + 3 < ring.length; i += 2) sum += ring[i] * ring[i + 3] - ring[i + 2] * ring[i + 1];
    return sum / 2;
  }

  static boolean contains(double[] ring, double x, double y) {
    boolean inside = false;
    for (int i = 0, j = ring.length - 2; i < ring.length; j = i, i += 2) {
      double xi = ring[i], yi = ring[i + 1], xj = ring[j], yj = ring[j + 1];
      if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside;
    }
    return inside;
  }

  /** 학교학구도연계정보 CSV: 학구ID,학교ID,학교명,학교급구분,... */
  static List<LinkRow> parseLinks(String text) {
    var lines = text.split("\\r?\\n");
    if (lines.length == 0) return List.of();
    var header = SchoolIngestionService.splitCsv(lines[0].replace("﻿", "")).stream().map(String::trim).toList();
    int zone = header.indexOf("학구ID");
    int school = header.indexOf("학교ID");
    int name = header.indexOf("학교명");
    int level = header.indexOf("학교급구분");
    if (zone < 0 || school < 0 || name < 0 || level < 0) throw new IllegalArgumentException("학교학구도연계정보 CSV 형식이 아닙니다.");
    var rows = new ArrayList<LinkRow>();
    for (int i = 1; i < lines.length; i++) {
      if (lines[i].isBlank()) continue;
      var cells = SchoolIngestionService.splitCsv(lines[i]);
      if (cells.size() <= Math.max(Math.max(zone, school), Math.max(name, level))) continue;
      rows.add(new LinkRow(cells.get(zone).trim(), cells.get(school).trim(), cells.get(name).trim(), cells.get(level).trim()));
    }
    return rows;
  }

  /** 포털 CSV는 CP949로 올 때가 많다. UTF-8로 읽히지 않으면 CP949로 읽는다. */
  static String decode(byte[] bytes) {
    try {
      return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes)).toString();
    } catch (CharacterCodingException e) {
      return new String(bytes, KOREAN);
    }
  }

  private static LocalDate parseDate(String value) {
    if (value == null || value.isBlank()) return null;
    var text = value.trim();
    try {
      // DBF 날짜(D) 필드는 yyyyMMdd, 문자 필드는 yyyy-MM-dd 로 온다.
      return text.length() == 8 ? LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE) : LocalDate.parse(text);
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
