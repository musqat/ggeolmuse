package com.muscat.backtest.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.domain.dto.response.ComparisonResponse;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.model.ComparisonItem;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HistoryResult 이력 결과 요약")
class HistoryResultTest {

  private static PerformanceMetrics metrics(String cagr, String mdd) {
    return new PerformanceMetrics(new BigDecimal(cagr), new BigDecimal(mdd), null, null, null, null, null, null, null,
      null, List.of(), null, null, List.of());
  }

  private static HistoryResult summary(String totalReturn, String asset, String cagr, String mdd) {
    return new HistoryResult(new BigDecimal(totalReturn), new BigDecimal(asset), cagr == null ? null : new BigDecimal(cagr),
      mdd == null ? null : new BigDecimal(mdd));
  }

  @Test
  @DisplayName("전략 결과는 총 수익률 · 총자산과 원화 기준 연평균 수익률 · 최대 낙폭")
  void strategy() {
    StrategyResponse response = StrategyResponse.builder().totalReturnPercent(new BigDecimal("42.17"))
      .totalAssetKrw(new BigDecimal("14217000")).metricsKrw(metrics("12.40", "-23.85"))
      .metricsUsd(metrics("9.00", "-30.00")).build();

    assertThat(HistoryResult.of(response)).usingRecursiveComparison()
      .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
      .isEqualTo(summary("42.17", "14217000", "12.40", "-23.85"));
  }

  @Test
  @DisplayName("지표가 없는 결과는 수익률 · 총자산만")
  void noMetrics() {
    SimulationResponse response = SimulationResponse.builder().totalReturnPercent(new BigDecimal("3.10"))
      .totalAssetKrw(new BigDecimal("1031000")).build();

    assertThat(HistoryResult.of(response)).usingRecursiveComparison()
      .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
      .isEqualTo(summary("3.10", "1031000", null, null));
  }

  @Test
  @DisplayName("비교는 가장 좋은 항목의 결과로 남기고, 실린 결과가 없으면 항목의 수익률 · 원화 평가만")
  void comparisonBest() {
    StrategyResponse inner = StrategyResponse.builder().totalReturnPercent(new BigDecimal("55.00"))
      .totalAssetKrw(new BigDecimal("15500000")).metricsKrw(metrics("15.00", "-20.00")).build();
    ComparisonItem withResult = ComparisonItem.builder().totalReturnPercent(new BigDecimal("55.00")).additionalData(inner).build();
    ComparisonItem bare = ComparisonItem.builder().totalReturnPercent(new BigDecimal("7.00"))
      .currentValueKrw(new BigDecimal("1070000")).build();

    assertThat(HistoryResult.of(ComparisonResponse.builder().bestPerformer(withResult).build()).cagr())
      .isEqualByComparingTo("15.00");
    assertThat(HistoryResult.of(ComparisonResponse.builder().bestPerformer(bare).build())).usingRecursiveComparison()
      .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
      .isEqualTo(summary("7.00", "1070000", null, null));
  }

  @Test
  @DisplayName("가장 좋은 항목이 없으면 빈 요약")
  void noBest() {
    assertThat(HistoryResult.of(ComparisonResponse.builder().build())).isEqualTo(HistoryResult.NONE);
  }
}
