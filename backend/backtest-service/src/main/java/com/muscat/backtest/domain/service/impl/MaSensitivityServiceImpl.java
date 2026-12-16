package com.muscat.backtest.domain.service.impl;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaSensitivityRequest;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse.Cell;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.MaSensitivityService;
import com.muscat.backtest.domain.service.support.RunMarketData;
import com.muscat.backtest.domain.strategy.MaCrossStrategy;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 이동평균 교차의 짧은 · 긴 기간 후보 격자를 한 번 받은 시세로 칸마다 실행해 지표 · 순위를 내는 서비스
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MaSensitivityServiceImpl implements MaSensitivityService {

  private final MarketDataPort marketDataPort;
  private final ResponseMapper responseMapper;
  private final Clock clock;

  // 긴 기간이 큰 칸부터 돌려 처음 받은 일봉 구간이 가장 넓게(다음 칸은 그 안에서 자름)
  @Override
  public MaSensitivityResponse run(MaSensitivityRequest request) {
    List<Integer> shorts = request.getShortWindows().stream().distinct().sorted().toList();
    List<Integer> longs = request.getLongWindows().stream().distinct().sorted().toList();
    MaCrossStrategyRequest base = request.getStrategy();
    MaCrossStrategy strategy = new MaCrossStrategy(new RunMarketData(marketDataPort), responseMapper, clock);

    Map<List<Integer>, StrategyResponse> results = new HashMap<>();
    for (int l = longs.size() - 1; l >= 0; l--) {
      for (int s : shorts) {
        int longWindow = longs.get(l);
        if (s < longWindow) {
          results.put(List.of(s, longWindow), strategy.execute(base.toBuilder()
            .shortWindow(s).longWindow(longWindow).userId(null).build()));
        }
      }
    }
    if (results.isEmpty()) {
      throw new BacktestException(BacktestResponse.INVALID_MA_WINDOWS);
    }

    int selectedShort = base.shortWindowOrDefault();
    int selectedLong = base.longWindowOrDefault();
    List<BigDecimal> returns = results.values().stream().map(StrategyResponse::getTotalReturnPercent).toList();
    List<Cell> cells = new ArrayList<>();
    Integer selectedRank = null;
    for (int s : shorts) {
      for (int longWindow : longs) {
        boolean selected = s == selectedShort && longWindow == selectedLong;
        StrategyResponse result = results.get(List.of(s, longWindow));
        if (result == null) {
          cells.add(new Cell(s, longWindow, false, null, null, null, null, null, null, selected));
          continue;
        }
        Integer rank = rank(result.getTotalReturnPercent(), returns);
        PerformanceMetrics metrics = result.getMetricsKrw();
        cells.add(new Cell(s, longWindow, true, result.getTotalReturnPercent(),
          metrics == null ? null : metrics.cagr(), metrics == null ? null : metrics.mdd(),
          metrics == null ? null : metrics.sharpe(),
          result.getTradeStats() == null ? null : result.getTradeStats().cycleCount(), rank, selected));
        if (selected) {
          selectedRank = rank;
        }
      }
    }
    log.info("이동평균 민감도 격자 완료: {} - {}칸 실행", base.getSymbol(), results.size());
    return new MaSensitivityResponse(shorts, longs, cells, selectedRank);
  }

  // 자기보다 수익률이 높은 칸 수 + 1(같으면 같은 순위)
  static Integer rank(BigDecimal value, List<BigDecimal> all) {
    if (value == null) {
      return null;
    }
    return 1 + (int) all.stream().filter(other -> other != null && other.compareTo(value) > 0).count();
  }
}
