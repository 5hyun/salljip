package com.housinglab.api.school;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchoolStandardCsvTest {
  private static final String CSV = """
      학교ID,학교명,학교급구분,설립일자,설립형태,본교분교구분,운영상태,소재지지번주소,소재지도로명주소,시도교육청코드,시도교육청명,교육지원청코드,교육지원청명,생성일자,변경일자,위도,경도,데이터기준일자,제공기관코드,제공기관명
      B000000001,서울상월초등학교,초등학교,1990-01-01,공립,본교,운영,서울특별시 노원구 상계동 697,서울특별시 노원구 동일로 1,7010000,서울특별시교육청,7100000,서울특별시북부교육지원청,2013-11-29,2026-07-08,37.6601,127.0612,2026-10-01,B554398,한국교육시설안전원
      """;

  @Test
  void readsPortalDownloadInCp949(@TempDir Path dir) throws Exception {
    var file = dir.resolve("std.csv");
    Files.write(file, CSV.getBytes(Charset.forName("MS949")));
    var items = SchoolIngestionService.readStandardCsv(file);

    assertThat(items).singleElement().satisfies(item -> {
      var record = SchoolLocationRecord.from(item);
      assertThat(record.name()).isEqualTo("서울상월초등학교");
      assertThat(record.seoul()).isTrue();
      assertThat(record.operating()).isTrue();
      assertThat(record.address()).isEqualTo("서울특별시 노원구 동일로 1");
      assertThat(record.coordinateKind()).isEqualTo(SchoolLocationRecord.CoordinateKind.WGS84);
    });
  }

  @Test
  void readsUtf8Too(@TempDir Path dir) throws Exception {
    var file = dir.resolve("std.csv");
    Files.writeString(file, "\uFEFF" + CSV, StandardCharsets.UTF_8);

    assertThat(SchoolIngestionService.readStandardCsv(file)).hasSize(1);
  }

  @Test
  void rejectsOtherFiles(@TempDir Path dir) throws Exception {
    var file = dir.resolve("other.csv");
    Files.writeString(file, "school_name,district\nA,B\n", StandardCharsets.UTF_8);

    assertThatThrownBy(() -> SchoolIngestionService.readStandardCsv(file)).isInstanceOf(IllegalArgumentException.class);
  }
}
