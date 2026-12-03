package com.housinglab.api.school;

import static org.assertj.core.api.Assertions.assertThat;

import com.housinglab.api.school.SchoolLocationRecord.CoordinateKind;
import com.housinglab.api.school.SchoolModels.SchoolLevel;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SchoolLocationRecordTest {
  private static Map<String, String> item(String level, String status, String lat, String lng) {
    var item = new HashMap<String, String>();
    item.put("schoolId", "B000000001");
    item.put("schoolNm", "서울상월초등학교");
    item.put("schoolSe", level);
    item.put("fondType", "공립");
    item.put("operSttus", status);
    item.put("rdnmadr", "서울특별시 노원구 동일로 1");
    item.put("cddcCode", "7010000");
    item.put("cddcNm", "서울특별시교육청");
    item.put("latitude", lat);
    item.put("longitude", lng);
    item.put("referenceDate", "2026-10-01");
    return item;
  }

  @Test
  void readsOperatingSeoulElementarySchool() {
    var record = SchoolLocationRecord.from(item("초등학교", "운영", "37.6601", "127.0612"));

    assertThat(record.level()).isEqualTo(SchoolLevel.ELEMENTARY);
    assertThat(record.operating()).isTrue();
    assertThat(record.seoul()).isTrue();
    assertThat(record.coordinateKind()).isEqualTo(CoordinateKind.WGS84);
    assertThat(record.referenceDate()).hasToString("2026-10-01");
  }

  @Test
  void excludesOtherLevelsAndClosedSchools() {
    assertThat(SchoolLocationRecord.from(item("특수학교", "운영", "37.66", "127.06")).level()).isNull();
    assertThat(SchoolLocationRecord.from(item("고등학교", "폐(원)교", "37.66", "127.06")).operating()).isFalse();
  }

  @Test
  void detectsSwappedProjectedAndInvalidCoordinates() {
    assertThat(SchoolLocationRecord.from(item("중학교", "운영", "127.06", "37.66")).coordinateKind()).isEqualTo(CoordinateKind.WGS84_SWAPPED);
    assertThat(SchoolLocationRecord.from(item("중학교", "운영", "561000.5", "205000.2")).coordinateKind()).isEqualTo(CoordinateKind.PROJECTED);
    assertThat(SchoolLocationRecord.from(item("중학교", "운영", "", "127.06")).coordinateKind()).isEqualTo(CoordinateKind.INVALID);
    assertThat(SchoolLocationRecord.from(item("중학교", "운영", "0", "0")).coordinateKind()).isEqualTo(CoordinateKind.INVALID);
  }

  @Test
  void recognisesNonSeoulRows() {
    var item = item("고등학교", "운영", "35.19", "126.89");
    item.put("cddcCode", "7140000");
    item.put("cddcNm", "전남광주통합특별시교육청");
    item.put("rdnmadr", "전남광주통합특별시 북구 설죽로 433");

    assertThat(SchoolLocationRecord.from(item).seoul()).isFalse();
  }
}
