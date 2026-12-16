package com.muscat.backtest.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaSensitivityRequest;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse.Cell;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.strategy.MaCrossStrategy;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MaSensitivityServiceImpl 이동평균 기간 민감도 격자")
class MaSensitivityServiceImplTest {

  private static final String SYMBOL = "MAX";
  private static final LocalDate START = LocalDate.of(2024, 3, 4);
  // 오르내림을 되풀이하는 40일 종가(시작일 앞 10일은 신호용)
  private static final double[] CLOSES = {10, 11, 12, 11, 10, 9, 10, 12, 14, 13, 12, 11, 12, 14, 16, 15, 13, 12,
    13, 15, 17, 16, 14, 13, 14, 16, 18, 17, 15, 14, 15, 17, 19, 18, 16, 15, 16, 18, 20, 19};

  private final MarketDataPort marketData = mock(MarketDataPort.class);
  private final ResponseMapper responseMapper = new ResponseMapper();
  private final Clock clock = Clock.systemDefaultZone();
  private final MaSensitivityServiceImpl service = new MaSensitivityServiceImpl(marketData, responseMapper, clock);

  @BeforeEach
  void setUp() {
    List<OHLCPriceDto> prices = new ArrayList<>();
    for (int i = 0; i < CLOSES.length; i++) {
      BigDecimal close = BigDecimal.valueOf(CLOSES[i]);
      prices.add(new OHLCPriceDto(SYMBOL, START.plusDays(i - 10), close, close, close, close, close, 1_000L, "USD",
        true));
    }
    given(marketData.defaultFxRate()).willReturn(new BigDecimal("1300"));
    given(marketData.getOHLCPriceRange(eq(SYMBOL), anyString(), anyString())).willReturn(prices);
    given(marketData.getOHLCPrice(eq(SYMBOL), anyString())).willReturn(prices.getLast());
    given(marketData.getFxRate(anyString())).willReturn(new FxRateDto(START, new BigDecimal("1300")));
    given(marketData.getDividendHistory(eq(SYMBOL), anyString(), anyString())).willReturn(List.of());
    given(marketData.getBulkFxRates(any())).willReturn(java.util.Map.of());
  }

  private static MaCrossStrategyRequest strategy(int shortWindow, int longWindow) {
    return MaCrossStrategyRequest.builder().symbol(SYMBOL).startDate(START).endDate(START.plusDays(29))
      .investmentAmount(new BigDecimal("10000000")).shortWindow(shortWindow).longWindow(longWindow).build();
  }

  private static MaSensitivityRequest grid(MaCrossStrategyRequest strategy, List<Integer> shorts, List<Integer> longs) {
    return MaSensitivityRequest.builder().strategy(strategy).shortWindows(shorts).longWindows(longs).build();
  }

  @Test
  @DisplayName("2 × 2 격자는 일봉을 한 번만 받고, 고른 칸의 결과는 단일 실행과 같다")
  void fetchesOnceAndMatchesSingleRun() {
    MaSensitivityResponse response = service.run(grid(strategy(2, 5), List.of(2, 3), List.of(5, 8)));

    verify(marketData, times(1)).getOHLCPriceRange(eq(SYMBOL), anyString(), anyString());
    Cell selected = response.cells().stream().filter(Cell::selected).findFirst().orElseThrow();
    StrategyResponse single = new MaCrossStrategy(marketData, responseMapper, clock).execute(strategy(2, 5));
    assertThat(selected.totalReturnPercent()).isEqualByComparingTo(single.getTotalReturnPercent());
    assertThat(selected.mdd()).isEqualByComparingTo(single.getMetricsKrw().mdd());
    assertThat(response.selectedRank()).isEqualTo(selected.rank());
  }

  @Test
  @DisplayName("후보는 겹침을 빼고 오름차순, 짧은 기간 ≥ 긴 기간 칸은 실행하지 않고 순위는 수익률 높은 순")
  void gridOrderAndRanks() {
    MaSensitivityResponse response = service.run(grid(strategy(2, 5), List.of(5, 2, 2), List.of(8, 5)));

    assertThat(response.shortWindows()).containsExactly(2, 5);
    assertThat(response.longWindows()).containsExactly(5, 8);
    assertThat(response.cells()).extracting(Cell::shortWindow, Cell::longWindow, Cell::available)
      .containsExactly(org.assertj.core.groups.Tuple.tuple(2, 5, true), org.assertj.core.groups.Tuple.tuple(2, 8, true),
        org.assertj.core.groups.Tuple.tuple(5, 5, false), org.assertj.core.groups.Tuple.tuple(5, 8, true));
    List<Cell> ran = response.cells().stream().filter(Cell::available).toList();
    Cell best = ran.stream().max(java.util.Comparator.comparing(Cell::totalReturnPercent)).orElseThrow();
    assertThat(best.rank()).isEqualTo(1);
    assertThat(response.cells().get(2).rank()).isNull();
  }

  @Test
  @DisplayName("실행할 칸이 하나도 없으면 기간 오류")
  void noRunnableCell() {
    assertThatThrownBy(() -> service.run(grid(strategy(2, 5), List.of(10, 20), List.of(5, 8))))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.INVALID_MA_WINDOWS);
  }

  @Test
  @DisplayName("고른 기간이 격자에 없으면 고른 칸 순위는 비어 있다")
  void selectedOutsideGrid() {
    MaSensitivityResponse response = service.run(grid(strategy(3, 6), List.of(2), List.of(5)));

    assertThat(response.selectedRank()).isNull();
    assertThat(response.cells()).noneMatch(Cell::selected);
  }

  @Test
  @DisplayName("같은 수익률이면 같은 순위")
  void tiesShareRank() {
    List<BigDecimal> all = List.of(new BigDecimal("10"), new BigDecimal("10"), new BigDecimal("5"));

    assertThat(MaSensitivityServiceImpl.rank(new BigDecimal("10"), all)).isEqualTo(1);
    assertThat(MaSensitivityServiceImpl.rank(new BigDecimal("5"), all)).isEqualTo(3);
  }
}
