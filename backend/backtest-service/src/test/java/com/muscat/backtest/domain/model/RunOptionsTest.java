package com.muscat.backtest.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("RunOptions 요청의 빈 옵션 채우기")
class RunOptionsTest {

  private static final LocalDate START = LocalDate.of(2024, 1, 15);
  private static final LocalDate END = LocalDate.of(2024, 6, 14);
  private static final LocalDate TODAY = LocalDate.of(2026, 10, 9);

  // 옵션 칸을 모두 비운 단순 · 적립식 · 포트폴리오 요청
  static Stream<RunOptions> blankRequests() {
    return Stream.of(
      RunOptions.of(SimulationRequest.builder().purchaseDate(START).saleDate(END).reinvestDividends(null)
        .tradingFeeRate(null).build(), TODAY),
      RunOptions.of(DcaStrategyRequest.builder().startDate(START).endDate(END).reinvestDividends(null)
        .tradingFeeRate(null).build(), TODAY),
      RunOptions.of(PortfolioRequest.builder().startDate(START).endDate(END).build(), TODAY));
  }

  @ParameterizedTest
  @MethodSource("blankRequests")
  @DisplayName("비운 칸은 비용 0 · 자동 환율 · 재투자 안 함 · 배당 세율 0.15 · 양도세 · 연말 정리 · 기간 끝 매도 끔")
  void blankToDefault(RunOptions options) {
    assertThat(options).isEqualTo(new RunOptions(START, END, TODAY, TradeCosts.NONE, null, null, false,
      new BigDecimal("0.15"), false, false, false));
  }

  @Test
  @DisplayName("적은 칸은 그대로 옮김")
  void filled() {
    ConditionalStrategyRequest request = ConditionalStrategyRequest.builder().startDate(START).endDate(END)
      .purchaseFxRate(new BigDecimal("1300")).currentFxRate(new BigDecimal("1400")).reinvestDividends(true)
      .dividendTaxRate(BigDecimal.ZERO).tradingFeeRate(new BigDecimal("0.001")).slippageRate(new BigDecimal("0.002"))
      .capitalGainsTax(true).yearEndHarvest(true).periodEnd(PeriodEnd.SELL_AT_END).build();

    assertThat(RunOptions.of(request, TODAY)).isEqualTo(new RunOptions(START, END, TODAY,
      new TradeCosts(new BigDecimal("0.001"), new BigDecimal("0.002")), new BigDecimal("1300"), new BigDecimal("1400"),
      true, BigDecimal.ZERO, true, true, true));
  }

  @ParameterizedTest
  @CsvSource(value = {"2024-06-14,2024-06-14", "2026-10-09,2026-10-09", "2030-01-01,2026-10-09", "null,2026-10-09"},
    nullValues = "null")
  @DisplayName("평가일은 종료일, 없거나 오늘 뒤면 오늘")
  void valuationDate(LocalDate end, LocalDate expected) {
    RunOptions options = RunOptions.of(SimulationRequest.builder().purchaseDate(START).saleDate(end).build(), TODAY);

    assertThat(options.valuationDate()).isEqualTo(expected);
    assertThat(options.valuedToday()).isEqualTo(expected.equals(TODAY));
  }

  @ParameterizedTest
  @CsvSource(value = {"true,true,true", "false,true,false", "null,true,false", "true,null,false"}, nullValues = "null")
  @DisplayName("연말 정리는 양도세도 켰을 때만")
  void harvestOnlyWithTax(Boolean capitalGainsTax, Boolean yearEndHarvest, boolean expected) {
    RunOptions options = RunOptions.of(DcaStrategyRequest.builder().startDate(START).endDate(END)
      .capitalGainsTax(capitalGainsTax).yearEndHarvest(yearEndHarvest).build(), TODAY);

    assertThat(options.yearEndHarvest()).isEqualTo(expected);
    assertThat(options.withoutHarvest().yearEndHarvest()).isFalse();
  }

  @ParameterizedTest
  @CsvSource({"true,true,2026-01-14,false", "true,true,2026-01-15,true", "true,false,2026-01-15,true",
    "false,false,2026-01-15,false"})
  @DisplayName("연말 공제 비교는 공제를 채우는지와 상관없이 양도세를 켜고 시작일 + 2년이 평가일 이하일 때")
  void comparesYearEnd(boolean capitalGainsTax, boolean yearEndHarvest, LocalDate end, boolean expected) {
    RunOptions options = RunOptions.of(DcaStrategyRequest.builder().startDate(START).endDate(end)
      .capitalGainsTax(capitalGainsTax).yearEndHarvest(yearEndHarvest).build(), TODAY);

    assertThat(options.comparesYearEnd()).isEqualTo(expected);
  }
}
