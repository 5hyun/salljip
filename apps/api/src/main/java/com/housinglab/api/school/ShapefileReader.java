package com.housinglab.api.school;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 학구도 SHP(폴리곤)와 DBF(속성)만 읽는 최소 리더. 좌표 변환·구멍 판정은 PostGIS에 맡긴다.
 * 형식: ESRI Shapefile Technical Description(1998), dBASE III.
 */
final class ShapefileReader {
  private static final int POLYGON = 5;
  private static final int NULL_SHAPE = 0;

  private ShapefileReader() {}

  /** 레코드 하나. rings 는 [x0, y0, x1, y1, ...] 좌표 배열 목록(외곽·구멍 구분 없음). */
  record Feature(Map<String, String> attributes, List<double[]> rings) {}

  static List<Feature> read(byte[] shp, byte[] dbf, Charset charset) {
    var shapes = readShapes(shp);
    var records = readDbf(dbf, charset);
    if (shapes.size() != records.size()) {
      throw new IllegalArgumentException("SHP 도형 수(" + shapes.size() + ")와 DBF 행 수(" + records.size() + ")가 다릅니다.");
    }
    var features = new ArrayList<Feature>(shapes.size());
    for (int i = 0; i < shapes.size(); i++) features.add(new Feature(records.get(i), shapes.get(i)));
    return features;
  }

  static List<List<double[]>> readShapes(byte[] shp) {
    var buffer = ByteBuffer.wrap(shp);
    if (shp.length < 100 || buffer.order(ByteOrder.BIG_ENDIAN).getInt(0) != 9994) {
      throw new IllegalArgumentException("SHP 파일 형식이 아닙니다.");
    }
    int fileType = buffer.order(ByteOrder.LITTLE_ENDIAN).getInt(32);
    if (fileType != POLYGON) throw new IllegalArgumentException("폴리곤 SHP만 읽습니다(도형 유형 " + fileType + ").");

    var shapes = new ArrayList<List<double[]>>();
    int offset = 100;
    while (offset + 8 <= shp.length) {
      int contentBytes = buffer.order(ByteOrder.BIG_ENDIAN).getInt(offset + 4) * 2;
      int content = offset + 8;
      buffer.order(ByteOrder.LITTLE_ENDIAN);
      int type = buffer.getInt(content);
      if (type == NULL_SHAPE) {
        shapes.add(List.of());
      } else if (type == POLYGON) {
        int numParts = buffer.getInt(content + 36);
        int numPoints = buffer.getInt(content + 40);
        int partsAt = content + 44;
        int pointsAt = partsAt + numParts * 4;
        var rings = new ArrayList<double[]>(numParts);
        for (int p = 0; p < numParts; p++) {
          int start = buffer.getInt(partsAt + p * 4);
          int end = p + 1 < numParts ? buffer.getInt(partsAt + (p + 1) * 4) : numPoints;
          var ring = new double[(end - start) * 2];
          for (int k = start; k < end; k++) {
            ring[(k - start) * 2] = buffer.getDouble(pointsAt + k * 16);
            ring[(k - start) * 2 + 1] = buffer.getDouble(pointsAt + k * 16 + 8);
          }
          rings.add(ring);
        }
        shapes.add(rings);
      } else {
        throw new IllegalArgumentException("지원하지 않는 도형 유형: " + type);
      }
      offset = content + contentBytes;
    }
    return shapes;
  }

  static List<Map<String, String>> readDbf(byte[] dbf, Charset charset) {
    var buffer = ByteBuffer.wrap(dbf).order(ByteOrder.LITTLE_ENDIAN);
    int count = buffer.getInt(4);
    int headerLength = Short.toUnsignedInt(buffer.getShort(8));
    int recordLength = Short.toUnsignedInt(buffer.getShort(10));

    var names = new ArrayList<String>();
    var lengths = new ArrayList<Integer>();
    for (int at = 32; at + 32 <= headerLength && dbf[at] != 0x0D; at += 32) {
      int nameEnd = at;
      while (nameEnd < at + 11 && dbf[nameEnd] != 0) nameEnd++;
      names.add(new String(dbf, at, nameEnd - at, charset).trim());
      lengths.add(Byte.toUnsignedInt(dbf[at + 16]));
    }

    var rows = new ArrayList<Map<String, String>>(count);
    for (int r = 0; r < count; r++) {
      int at = headerLength + r * recordLength;
      if (at + recordLength > dbf.length) break;
      // 삭제 표시('*')된 행도 SHP 순서와 맞추려고 자리는 남긴다.
      int cursor = at + 1;
      var row = new LinkedHashMap<String, String>();
      for (int f = 0; f < names.size(); f++) {
        row.put(names.get(f), new String(dbf, cursor, lengths.get(f), charset).trim());
        cursor += lengths.get(f);
      }
      rows.add(row);
    }
    return rows;
  }
}
