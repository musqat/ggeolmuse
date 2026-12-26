package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.common.enums.type.TransactionKind;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.model.HoldingStep;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HoldingEvents · HoldingSteps 산 뒤의 재투자 · 연말 정리 · 기간 끝 매도")
class HoldingEventsTest {

  private static final LocalDate BUY = LocalDate.of(2024, 1, 2);
  private static final LocalDate EX = LocalDate.of(2024, 12, 20);
  private static final LocalDate HARVEST = LocalDate.of(2024, 12, 27);
  private static final LocalDate PAY = LocalDate.of(2025, 1, 6);
  private static final LocalDate LAST = LocalDate.of(2025, 6, 27);
  private static final LocalDate VALUATION = LocalDate.of(2025, 6, 30);
  private static final Map<LocalDate, OHLCPriceDto> PRICES = Map.of(BUY, candle(BUY, "100"), EX, candle(EX, "150"),
    HARVEST, candle(HARVEST, "150"), PAY, candle(PAY, "150"), LAST, candle(LAST, "160"));
  private static final DividendHistoryDto NONE = DividendHistoryDto.of("AAPL", List.of());

  // 수수료율 0.001 · 배당 세율 0.15 로 BUY ~ VALUATION
  private static RunOptions options(boolean reinvest, boolean harvest, boolean sellAtEnd) {
    return new RunOptions(BUY, VALUATION, VALUATION, TradeCosts.of(new BigDecimal("0.001"), null), null, null, reinvest,
      new BigDecimal("0.15"), true, harvest, sellAtEnd);
  }

  // 100달러에 10주(원가 100만원)
  private static List<StrategyTransaction> tenShares() {
    return new ArrayList<>(List.of(StrategyTransaction.buy(new StrategyTransaction.Order(null, null, BUY, BUY,
      new BigDecimal("100"), new BigDecimal("1000"), null, null), BigDecimal.TEN, BigDecimal.ZERO, null,
      new BigDecimal("1000"))));
  }

  // EX 에 배당락 · PAY 에 지급하는 주당 1달러 배당
  private static DividendHistoryDto oneDollar() {
    return DividendHistoryDto.of("AAPL",
      List.of(new DividendDto("AAPL", EX, PAY, null, BigDecimal.ONE, "USD", "test")));
  }

  private static HoldingEvents.Result apply(List<StrategyTransaction> transactions, RunOptions options,
                                            DividendHistoryDto dividends) {
    return new HoldingEvents(options, PRICES, dividends, new BigDecimal("160"), FxRates.EMPTY, new BigDecimal("1000"))
      .apply(transactions, true);
  }

  @Test
  @DisplayName("모두 끄면 산 거래 그대로")
  void nothingAdded() {
    List<StrategyTransaction> transactions = tenShares();

    HoldingEvents.Result result = apply(transactions, options(false, false, false), oneDollar());

    assertThat(transactions).hasSize(1);
    assertThat(result.reinvested()).isEqualByComparingTo("0");
    assertThat(result.harvests()).isEmpty();
    assertThat(result.endSale()).isNull();
  }

  @Test
  @DisplayName("연말 정리는 연말 정리 날 종가로 팔고 다시 사 두 거래를 남김")
  void harvests() {
    List<StrategyTransaction> transactions = tenShares();

    HoldingEvents.Result result = apply(transactions, options(false, true, false), NONE);

    assertThat(result.harvests()).extracting(StrategyTransaction::kind)
      .containsExactly(TransactionKind.HARVEST_SELL, TransactionKind.HARVEST_BUY);
    assertThat(result.harvests()).allSatisfy(tx -> assertThat(tx.tradedOn()).isEqualTo(HARVEST));
    assertThat(transactions).hasSize(3);
  }

  @Test
  @DisplayName("연말 정리가 배당락일과 지급일 사이에 있으면 연말 정리를 먼저 하고 배당은 배당락일 전에 산 주식 수로 받음")
  void harvestBetweenExDateAndPayDate() {
    List<StrategyTransaction> transactions = tenShares();

    HoldingEvents.Result result = apply(transactions, options(true, true, true), oneDollar());

    assertThat(transactions).extracting(StrategyTransaction::kind).containsExactly(TransactionKind.BUY,
      TransactionKind.HARVEST_SELL, TransactionKind.HARVEST_BUY, TransactionKind.DIVIDEND_REINVESTMENT, TransactionKind.SELL);
    assertThat(result.reinvested()).isEqualByComparingTo("8.5");
    assertThat(result.endSale()).isSameAs(transactions.getLast());
    assertThat(result.endSale().tradedOn()).isEqualTo(LAST);
    assertThat(transactions.stream().map(StrategyTransaction::getShares).reduce(BigDecimal.ZERO, BigDecimal::add))
      .isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("현금 배당은 배당락일부터, 기간 끝 매도의 판 돈은 판 날부터 보유 단계의 현금에 더함")
  void stepsWithCash() {
    List<StrategyTransaction> transactions = tenShares();
    HoldingEvents.Result result = apply(transactions, options(false, false, true), oneDollar());

    List<HoldingStep> steps = HoldingSteps.of(transactions, result, new BigDecimal("5"),
      HoldingSteps.cashDividends(oneDollar(), transactions, new BigDecimal("0.15"), VALUATION));

    assertThat(steps).extracting(HoldingStep::from).containsExactly(BUY, EX, LAST);
    assertThat(steps).extracting(step -> step.shares().stripTrailingZeros().toPlainString()).containsExactly("10", "10", "0");
    // 5 + 배당 8.5, 팔고 1600 - 수수료 1.6
    assertThat(steps).extracting(step -> step.cashUsd().stripTrailingZeros().toPlainString())
      .containsExactly("5", "13.5", "1611.9");
  }

  @Test
  @DisplayName("연말 정리는 주식 수만 줄이고 현금은 그대로 둠")
  void harvestKeepsCash() {
    List<StrategyTransaction> transactions = tenShares();
    HoldingEvents.Result result = apply(transactions, options(false, true, false), NONE);

    HoldingStep last = HoldingSteps.of(transactions, result, new BigDecimal("5"), new TreeMap<>()).getLast();

    assertThat(last.from()).isEqualTo(HARVEST);
    assertThat(last.shares()).isEqualByComparingTo("9.98");
    assertThat(last.cashUsd()).isEqualByComparingTo("5");
  }

  @Test
  @DisplayName("현금 배당은 배당락일에 산 주식 · 금액 없는 배당 · 마지막 날 뒤 배당을 빼고 반올림하지 않음")
  void cashDividends() {
    DividendHistoryDto dividends = DividendHistoryDto.of("AAPL", List.of(
      new DividendDto("AAPL", BUY, null, null, BigDecimal.ONE, "USD", "test"),
      new DividendDto("AAPL", EX, null, null, new BigDecimal("0.333"), "USD", "test"),
      new DividendDto("AAPL", HARVEST, null, null, null, "USD", "test"),
      new DividendDto("AAPL", VALUATION.plusDays(1), null, null, BigDecimal.ONE, "USD", "test")));

    assertThat(HoldingSteps.cashDividends(dividends, tenShares(), new BigDecimal("0.15"), VALUATION))
      .containsOnlyKeys(EX).satisfies(received -> assertThat(received.get(EX)).isEqualByComparingTo("2.8305"));
    assertThat(HoldingSteps.cashDividends(null, tenShares(), BigDecimal.ZERO, VALUATION)).isEmpty();
  }
}
