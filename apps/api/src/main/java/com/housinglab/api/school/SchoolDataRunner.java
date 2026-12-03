package com.housinglab.api.school;

import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * 학교 데이터 일회성 작업. IngestionRunner와 같이 실행 후 종료한다. 예:
 * <pre>
 * --housing-lab.schools.ingest=seoul                       학교 위치 수집(서울, 오픈API · DATA_GO_KR_API_KEY)
 * --housing-lab.schools.ingest-file=path/to/표준데이터.csv  같은 데이터를 포털 파일 다운로드로 넣기(키 발급 전·API 장애 시)
 * --housing-lab.schools.zones=path/to/초등학교통학구역.zip   초등학교 통학구역(SHP zip 또는 .shp)
 *   --housing-lab.schools.zone-links=path/to/학교학구도연계정보.csv
 * </pre>
 * 통학구역은 학교 위치를 먼저 넣은 뒤에 넣는다(연계 학교ID를 schools 에서 찾는다).
 */
@Component
@ConditionalOnExpression("'${housing-lab.schools.ingest:}' != '' or '${housing-lab.schools.ingest-file:}' != '' or '${housing-lab.schools.zones:}' != ''")
public class SchoolDataRunner implements ApplicationRunner {
  private static final Logger log = LoggerFactory.getLogger(SchoolDataRunner.class);

  private final SchoolIngestionService ingestion;
  private final SchoolZoneImporter zoneImporter;
  private final ConfigurableApplicationContext context;
  private final String ingest;
  private final String ingestFile;
  private final String zones;
  private final String zoneLinks;

  public SchoolDataRunner(
      SchoolIngestionService ingestion,
      SchoolZoneImporter zoneImporter,
      ConfigurableApplicationContext context,
      @Value("${housing-lab.schools.ingest:}") String ingest,
      @Value("${housing-lab.schools.ingest-file:}") String ingestFile,
      @Value("${housing-lab.schools.zones:}") String zones,
      @Value("${housing-lab.schools.zone-links:}") String zoneLinks) {
    this.ingestion = ingestion;
    this.zoneImporter = zoneImporter;
    this.context = context;
    this.ingest = ingest;
    this.ingestFile = ingestFile;
    this.zones = zones;
    this.zoneLinks = zoneLinks;
  }

  @Override
  public void run(ApplicationArguments args) {
    int exitCode = 0;
    try {
      if (!ingest.isBlank() || !ingestFile.isBlank()) {
        if (!ingest.isBlank() && !"seoul".equalsIgnoreCase(ingest)) throw new IllegalArgumentException("지금은 seoul 만 수집합니다: " + ingest);
        var s = ingestFile.isBlank() ? ingestion.ingestSeoul() : ingestion.ingestSeoulFromFile(Path.of(ingestFile));
        log.info("[학교 수집 결과] 받음 {}건 / 서울 {}건 / 적재(신규·갱신) {}곳 / 초중고 외 제외 {}건 / 운영 중 아님 {}건(삭제 {}곳) / 좌표 변환 {}건 / 좌표 오류 {}건 / 기준일 {}",
            s.fetched(), s.seoul(), s.upserted(), s.skippedLevel(), s.notOperating(), s.removed(), s.transformed(), s.invalidCoordinates(), s.dataAsOf());
        if (s.upserted() == 0) exitCode = 1;
      }
      if (!zones.isBlank()) {
        if (zoneLinks.isBlank()) throw new IllegalArgumentException("--housing-lab.schools.zone-links 에 학교학구도연계정보 CSV 경로가 필요합니다.");
        var s = zoneImporter.importSeoul(Path.of(zones), Path.of(zoneLinks));
        log.info("[통학구역 적재 결과] 읽음 {}개 / 서울 {}개(공동통학구역 {}개) / 학교 연결 {}건(schools 에 없는 학교 {}건) / 기준일 {}",
            s.zonesRead(), s.seoulZones(), s.sharedZones(), s.links(), s.linksWithoutSchool(), s.dataAsOf());
      }
    } catch (Exception e) {
      log.error("학교 데이터 작업 실패: {}", e.getMessage());
      exitCode = 1;
    }
    int code = exitCode;
    System.exit(SpringApplication.exit(context, () -> code));
  }
}
