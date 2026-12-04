package com.housinglab.api.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class DistributionBucketsTest {
  @Test
  void everyChangeLandsInExactlyOneBucket() {
    var changes = List.of("-35", "-20", "-10.01", "-0.01", "0", "9.99", "10", "25", "40", "69.9", "70", "150").stream().map(BigDecimal::new).toList();
    var buckets = HistoricalSearchModels.buckets(changes);
    assertThat(buckets).hasSize(8);
    assertThat(buckets.stream().mapToInt(HistoricalSearchModels.Bucket::count).sum()).isEqualTo(changes.size());
    assertThat(buckets.get(0)).isEqualTo(new HistoricalSearchModels.Bucket(null, -20, 1));   // -35
    assertThat(buckets.get(1).count()).isEqualTo(2);                                        // -20, -10.01
    assertThat(buckets.get(2).count()).isEqualTo(1);                                        // -0.01
    assertThat(buckets.get(3).count()).isEqualTo(2);                                        // 0, 9.99
    assertThat(buckets.get(7)).isEqualTo(new HistoricalSearchModels.Bucket(70, null, 2));   // 70, 150
  }
}
