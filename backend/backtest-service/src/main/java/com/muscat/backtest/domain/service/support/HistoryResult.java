package com.muscat.backtest.domain.service.support;

import com.muscat.backtest.domain.dto.response.ComparisonResponse;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.dto.response.PortfolioResponse;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.model.ComparisonItem;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/**
 * 이력 행에 남기는 결과 요약(총 수익률 · 최종 자산 · 원화 기준 연평균 수익률 · 최대 낙폭)
 */
public record HistoryResult(@Nullable BigDecimal totalReturnPercent, @Nullable BigDecimal finalAssetKrw,
                            @Nullable BigDecimal cagr, @Nullable BigDecimal mdd) {

  public static final HistoryResult NONE = new HistoryResult(null, null, null, null);

  public static HistoryResult of(StrategyResponse response) {
    return of(response.getTotalReturnPercent(), response.getTotalAssetKrw(), response.getMetricsKrw());
  }

  public static HistoryResult of(PortfolioResponse response) {
    return of(response.totalReturnPercent(), response.totalAssetKrw(), response.metricsKrw());
  }

  public static HistoryResult of(SimulationResponse response) {
    return of(response.getTotalReturnPercent(), response.getTotalAssetKrw(), response.getMetricsKrw());
  }

  // 비교는 가장 좋은 항목(전략 · 시뮬레이션 결과를 실었으면 그 결과의 지표, 아니면 수익률 · 원화 평가만)
  public static HistoryResult of(ComparisonResponse response) {
    ComparisonItem best = response.getBestPerformer();
    if (best == null) return NONE;

    return switch (best.getAdditionalData()){
      case StrategyResponse strategy -> of(strategy);
      case SimulationResponse simulation -> of(simulation);
      case null, default -> new HistoryResult(best.getTotalReturnPercent(), best.getCurrentValueKrw(), null, null);
    };
  }

  private static HistoryResult of(@Nullable BigDecimal totalReturnPercent, @Nullable BigDecimal finalAssetKrw,
                                  @Nullable PerformanceMetrics metrics) {
    return new HistoryResult(totalReturnPercent, finalAssetKrw, metrics == null ? null : metrics.cagr(),
      metrics == null ? null : metrics.mdd());
  }
}
