package com.housinglab.api.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerificationFileStoreTest {
  static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d, 'I', 'H', 'D', 'R'};

  @Test
  void savesImagesAndDeletesThem(@TempDir Path dir) throws Exception {
    var store = new VerificationFileStore(dir.toString(), null);
    String name = store.save(new ByteArrayInputStream(PNG), "image/png", PNG.length);
    assertThat(Files.exists(store.path(name))).isTrue();
    assertThat(store.delete(name)).isTrue();
    assertThat(Files.exists(store.path(name))).isFalse();
    assertThat(store.delete(name)).isFalse();
  }

  @Test
  void rejectsNonImagesAndLargeFiles(@TempDir Path dir) {
    var store = new VerificationFileStore(dir.toString(), null);
    byte[] pdf = "%PDF-1.7 hello world".getBytes();
    assertThatThrownBy(() -> store.save(new ByteArrayInputStream(pdf), "image/png", pdf.length)).hasMessageContaining("사진 파일만");
    assertThatThrownBy(() -> store.save(new ByteArrayInputStream(PNG), "application/pdf", PNG.length)).hasMessageContaining("사진 파일");
    assertThatThrownBy(() -> store.save(new ByteArrayInputStream(PNG), "image/png", 6L * 1024 * 1024)).hasMessageContaining("5MB");
    assertThatThrownBy(() -> store.path("../../etc/passwd")).isInstanceOf(IllegalArgumentException.class);
  }
}
