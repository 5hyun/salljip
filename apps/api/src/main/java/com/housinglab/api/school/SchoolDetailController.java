package com.housinglab.api.school;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 학교 상세. 순위·등급·학업성취도·진학 실적은 다루지 않는다.
 * 공립/사립, 교육청 지정 목록(혁신학교 등, 지정 연도·출처 포함)과 공시 수치(연동 시)만 보여 준다.
 */
@RestController
public class SchoolDetailController {
  static final String SCHOOLINFO_URL = "https://www.schoolinfo.go.kr/";
  private final JdbcTemplate jdbc;

  public SchoolDetailController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public record Program(String type, String label, int designationYear, String sourceUrl) {}

  public record SchoolDetail(
      String id, String name, String level, String foundingType, String address, double longitude, double latitude,
      List<Program> programs, String programsNote, PublicStats stats, String statsNote,
      String source, LocalDate dataAsOf, String schoolInfoUrl, List<String> notices) {}

  /** 학교알리미 공시 수치(학생 수·학급 수·학급당 학생 수)와 기준연도. 연동 전에는 null. */
  public record PublicStats(Integer students, Integer classes, Double studentsPerClass, Double districtAvgStudentsPerClass, Integer year) {}

  @GetMapping("/api/v1/schools/{id}")
  SchoolDetail detail(@PathVariable String id) {
    UUID uuid;
    try {
      uuid = UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "학교를 찾을 수 없어요.");
    }
    var rows = jdbc.query("""
        SELECT id::text, name, level, founding_type, address, ST_X(geom), ST_Y(geom), source, data_as_of FROM schools WHERE id = ?""",
        (rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getDouble(6),
            rs.getDouble(7), rs.getString(8), rs.getObject(9, LocalDate.class)}, uuid);
    if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "학교를 찾을 수 없어요.");
    var r = rows.getFirst();
    // 개발용 예시 행(example.invalid)은 절대 배지로 내보내지 않는다.
    var programs = jdbc.query("""
        SELECT program_type, designation_year, source_url FROM school_programs
         WHERE school_id = ? AND source_url NOT LIKE 'https://example.invalid/%' ORDER BY designation_year DESC""",
        (rs, i) -> new Program(rs.getString(1), label(rs.getString(1)), rs.getInt(2), rs.getString(3)), uuid);
    return new SchoolDetail((String) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4], (double) r[5], (double) r[6],
        programs, "서울특별시교육청 지정 공고 기준. 목록에 없으면 배지를 달지 않아요.",
        null, "학생 수·학급 수 공시는 학교알리미 연동 뒤에 보여 드려요. 지금은 학교알리미에서 직접 확인해 주세요.",
        "전국초중등학교위치표준데이터(교육부·한국교육시설안전원, 공공데이터포털)", (LocalDate) r[8], SCHOOLINFO_URL,
        List.of("학교 순위나 등급은 보여 드리지 않아요.", "가까운 학교가 배정 학교라는 뜻은 아니에요. 통학구역은 교육청 공고로 확인해 주세요."));
  }

  static String label(String type) {
    return "INNOVATION_FUTURE".equals(type) ? "서울형 혁신미래학교" : type;
  }
}
