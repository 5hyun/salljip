package com.housinglab.api.school;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchoolZoneImporterTest {
  private static final Charset KOREAN = Charset.forName("MS949");

  /** 폴리곤 SHP를 직접 만든다. 각 도형은 링(좌표 배열) 목록, null 이면 빈 도형. */
  private static byte[] shp(List<List<double[]>> shapes) {
    var records = new ByteArrayOutputStream();
    int number = 1;
    for (var rings : shapes) {
      ByteBuffer content;
      if (rings == null) {
        content = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0);
      } else {
        int points = rings.stream().mapToInt(r -> r.length / 2).sum();
        content = ByteBuffer.allocate(44 + rings.size() * 4 + points * 16).order(ByteOrder.LITTLE_ENDIAN);
        content.putInt(5).putDouble(0).putDouble(0).putDouble(0).putDouble(0).putInt(rings.size()).putInt(points);
        int start = 0;
        for (var ring : rings) {
          content.putInt(start);
          start += ring.length / 2;
        }
        for (var ring : rings) for (double v : ring) content.putDouble(v);
      }
      var header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(number++).putInt(content.capacity() / 2);
      records.writeBytes(header.array());
      records.writeBytes(content.array());
    }
    var file = ByteBuffer.allocate(100 + records.size());
    file.order(ByteOrder.BIG_ENDIAN).putInt(0, 9994).putInt(24, (100 + records.size()) / 2);
    file.order(ByteOrder.LITTLE_ENDIAN).putInt(28, 1000).putInt(32, 5);
    file.position(100);
    file.put(records.toByteArray());
    return file.array();
  }

  /** 문자(C) 필드만 있는 DBF. */
  private static byte[] dbf(List<String> fields, int width, List<List<String>> rows) {
    int headerLength = 32 + fields.size() * 32 + 1;
    int recordLength = 1 + fields.size() * width;
    var buffer = ByteBuffer.allocate(headerLength + rows.size() * recordLength + 1).order(ByteOrder.LITTLE_ENDIAN);
    buffer.put(0, (byte) 3).putInt(4, rows.size()).putShort(8, (short) headerLength).putShort(10, (short) recordLength);
    for (int f = 0; f < fields.size(); f++) {
      int at = 32 + f * 32;
      buffer.put(at, fields.get(f).getBytes(KOREAN));
      buffer.put(at + 11, (byte) 'C');
      buffer.put(at + 16, (byte) width);
    }
    buffer.put(headerLength - 1, (byte) 0x0D);
    for (int r = 0; r < rows.size(); r++) {
      int at = headerLength + r * recordLength;
      buffer.put(at, (byte) ' ');
      for (int f = 0; f < fields.size(); f++) {
        var cell = new byte[width];
        java.util.Arrays.fill(cell, (byte) ' ');
        var value = rows.get(r).get(f).getBytes(KOREAN);
        System.arraycopy(value, 0, cell, 0, value.length);
        buffer.put(at + 1 + f * width, cell);
      }
    }
    return buffer.array();
  }

  private static final List<String> FIELDS = List.of("HAKGUDO_ID", "HAKGUDO_NM", "HAKGUDO_GB", "EDU_UP_NM", "BASE_DT");

  @Test
  void readsPolygonsWithHolesAndKoreanAttributes() {
    var outer = new double[] {0, 0, 0, 10, 10, 10, 10, 0, 0, 0};
    var hole = new double[] {2, 2, 4, 2, 4, 4, 2, 4, 2, 2};
    var features = ShapefileReader.read(
        shp(List.of(List.of(outer, hole), List.of(outer))),
        dbf(FIELDS, 40, List.of(
            List.of("Z1", "서울상원초통학구역", "0", "서울특별시교육청", "2026-09-20"),
            List.of("Z2", "서울금옥초서울옥수초공동통학구역", "1", "서울특별시교육청", "20260920"))),
        KOREAN);

    assertThat(features).hasSize(2);
    assertThat(features.getFirst().rings()).hasSize(2);
    assertThat(features.getFirst().rings().get(1)).containsExactly(hole);
    assertThat(features.getFirst().attributes()).containsEntry("HAKGUDO_NM", "서울상원초통학구역");

    var first = SchoolZoneImporter.toZone(features.get(0));
    var second = SchoolZoneImporter.toZone(features.get(1));
    assertThat(first.shared()).isFalse();
    assertThat(second.shared()).isTrue();
    assertThat(first.baseDate()).isEqualTo(LocalDate.of(2026, 9, 20));
    assertThat(second.baseDate()).isEqualTo(LocalDate.of(2026, 9, 20));
    // 시계 방향 외곽 + 반시계 방향 구멍 → 구멍 뚫린 폴리곤 하나
    assertThat(first.wkt()).isEqualTo("MULTIPOLYGON(((0.0 0.0,0.0 10.0,10.0 10.0,10.0 0.0,0.0 0.0),(2.0 2.0,4.0 2.0,4.0 4.0,2.0 4.0,2.0 2.0)))");
  }

  @Test
  void separateOutersBecomeSeparatePolygonsAndHolesFindTheirOwner() {
    var left = new double[] {0, 0, 0, 10, 10, 10, 10, 0, 0, 0};
    var right = new double[] {20, 0, 20, 10, 30, 10, 30, 0, 20, 0};
    var holeInLeft = new double[] {2, 2, 4, 2, 4, 4, 2, 4, 2, 2};

    assertThat(SchoolZoneImporter.multiPolygonWkt(List.of(left, right, holeInLeft))).isEqualTo(
        "MULTIPOLYGON(((0.0 0.0,0.0 10.0,10.0 10.0,10.0 0.0,0.0 0.0),(2.0 2.0,4.0 2.0,4.0 4.0,2.0 4.0,2.0 2.0)),"
            + "((20.0 0.0,20.0 10.0,30.0 10.0,30.0 0.0,20.0 0.0)))");
  }

  @Test
  void unclosedRingIsClosed() {
    var open = new double[] {0, 0, 0, 10, 10, 10, 10, 0};
    assertThat(SchoolZoneImporter.multiPolygonWkt(List.of(open)))
        .isEqualTo("MULTIPOLYGON(((0.0 0.0,0.0 10.0,10.0 10.0,10.0 0.0,0.0 0.0)))");
  }

  @Test
  void skipsEmptyShapesAndBlankIds() {
    var square = new double[] {0, 0, 0, 1, 1, 1, 1, 0, 0, 0};
    var features = ShapefileReader.read(
        shp(java.util.Arrays.asList(null, List.of(square))),
        dbf(FIELDS, 20, List.of(List.of("Z1", "빈도형", "0", "서울특별시교육청", ""), List.of("", "아이디없음", "0", "서울특별시교육청", ""))),
        KOREAN);

    assertThat(features).extracting(SchoolZoneImporter::toZone).containsOnlyNulls();
  }

  @Test
  void rejectsMismatchedOrNonPolygonFiles() {
    var square = new double[] {0, 0, 0, 1, 1, 1, 1, 0, 0, 0};
    assertThatThrownBy(() -> ShapefileReader.read(shp(List.of(List.of(square))), dbf(FIELDS, 10, List.of()), KOREAN))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ShapefileReader.readShapes(new byte[100])).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void parsesLinkCsvInUtf8OrCp949() {
    var csv = """
        학구ID,학교ID,학교명,학교급구분,시도교육청코드,시도교육청명,교육지원청코드,교육지원청명,데이터기준일자
        Z000100032,B000001876,서울중화초등학교,초등학교,7010000,서울특별시교육청,7021000,서울특별시동부교육지원청,2026-09-20
        Z000100033,B000009999,"서울, 따옴표중학교",중학교,7010000,서울특별시교육청,7021000,서울특별시동부교육지원청,2026-09-20
        """;
    for (var bytes : List.of(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8), csv.getBytes(KOREAN))) {
      var links = SchoolZoneImporter.parseLinks(SchoolZoneImporter.decode(bytes));
      assertThat(links).hasSize(2);
      assertThat(links.getFirst()).isEqualTo(new SchoolZoneImporter.LinkRow("Z000100032", "B000001876", "서울중화초등학교", "초등학교"));
      assertThat(links.get(1).schoolName()).isEqualTo("서울, 따옴표중학교");
    }
  }

  @Test
  void rejectsOtherCsv() {
    assertThatThrownBy(() -> SchoolZoneImporter.parseLinks("학교ID,학교명\nB1,가"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
