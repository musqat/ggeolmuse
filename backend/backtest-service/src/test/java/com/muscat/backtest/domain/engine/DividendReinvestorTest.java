package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.muscat.backtest.common.enums.type.TransactionKind;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.engine.DividendReinvestor.Plan;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DividendReinvestor 배당 재투자")
class DividendReinvestorTest {

  private static final LocalDate BUY = LocalDate.of(2025, 1, 2);
  private static final LocalDate EX = LocalDate.of(2025, 6, 5);
  private static final LocalDate SATURDAY = LocalDate.of(2025, 6, 14);
  private static final LocalDate MONDAY = LocalDate.of(2025, 6, 16);
  private static final LocalDate UNTIL = LocalDate.of(2026, 6, 1);
  private static final TradeFx FX = new TradeFx(null, FxRates.EMPTY, new BigDecimal("1300"));

  private static DividendHistoryDto history(DividendDto... dividends) {
    return DividendHistoryDto.of("AAPL", List.of(dividends));
  }

  // 주당 2달러 배당
  private static DividendDto dividend(@Nullable LocalDate exDate, @Nullable LocalDate payDate) {
    return new DividendDto("AAPL", exDate, payDate, null, new BigDecimal("2"), "USD", "test");
  }

  // 배당 하나를 더 사는 날과 종가
  private static Plan plan(@Nullable LocalDate payDate, LocalDate until, OHLCPriceDto... candles) {
    return DividendReinvestor.plan(history(dividend(EX, payDate)), List.of(candles), until).getFirst();
  }

  private static StrategyTransaction bought(LocalDate date, String shares) {
    return StrategyTransaction.builder().kind(TransactionKind.BUY).date(date).actualDate(date).price(new BigDecimal("40"))
      .shares(new BigDecimal(shares)).amount(new BigDecimal("100000")).fxRate(new BigDecimal("1300")).build();
  }

  private static BigDecimal reinvest(List<StrategyTransaction> transactions, List<Plan> plans, String taxRate) {
    return DividendReinvestor.reinvest(transactions, plans, new BigDecimal(taxRate), FX, false, date -> {});
  }

  @Test
  @DisplayName("지급일이 거래일이면 지급일, 휴장일이면 다음 거래일에 더 삼")
  void onPayDateOrNextTradingDay() {
    LocalDate thursday = LocalDate.of(2025, 6, 12);

    assertThat(plan(thursday, UNTIL, candle(EX, "50"), candle(thursday, "40")))
      .extracting(Plan::planned, Plan::tradedOn, Plan::price).containsExactly(thursday, thursday, new BigDecimal("40"));
    assertThat(plan(SATURDAY, UNTIL, candle(EX, "50"), candle(MONDAY, "40")))
      .extracting(Plan::planned, Plan::tradedOn, Plan::price).containsExactly(SATURDAY, MONDAY, new BigDecimal("40"));
  }

  @Test
  @DisplayName("지급일을 모르거나 지급일이 마지막 날 뒤면 배당락일에 더 삼")
  void onExDateWithoutPayDate() {
    assertThat(plan(null, UNTIL, candle(EX, "50"), candle(MONDAY, "40")).tradedOn()).isEqualTo(EX);
    assertThat(plan(MONDAY, LocalDate.of(2025, 6, 10), candle(EX, "50"), candle(MONDAY, "40")).tradedOn()).isEqualTo(EX);
  }

  @Test
  @DisplayName("지급일부터 마지막 날까지 거래일이 없으면 앞 마지막 거래일에, 그날이 배당락일 앞이면 배당락일에 그 종가로 더 삼")
  void onLastTradingDay() {
    LocalDate friday = LocalDate.of(2025, 6, 13);

    assertThat(plan(SATURDAY, LocalDate.of(2025, 6, 15), candle(EX, "50"), candle(friday, "40"), candle(MONDAY, "30")))
      .extracting(Plan::tradedOn, Plan::price).containsExactly(friday, new BigDecimal("40"));
    assertThat(plan(null, EX, candle(EX.minusDays(1), "45")))
      .extracting(Plan::tradedOn, Plan::price).containsExactly(EX, new BigDecimal("45"));
  }

  @Test
  @DisplayName("배당락일이 없거나 마지막 날 뒤인 배당, 이력이나 일봉이 없는 배당은 뺌")
  void skipsUnusable() {
    List<OHLCPriceDto> candles = List.of(candle(EX, "50"));

    assertThat(DividendReinvestor.plan(history(dividend(null, null), dividend(UNTIL.plusDays(1), null)), candles, UNTIL)).isEmpty();
    assertThat(DividendReinvestor.plan(null, candles, UNTIL)).isEmpty();
    assertThat(DividendReinvestor.plan(new DividendHistoryDto(), candles, UNTIL)).isEmpty();
    assertThat(DividendReinvestor.plan(history(dividend(EX, null)), List.of(), UNTIL)).isEmpty();
  }

  @Test
  @DisplayName("배당락일 전에 산 주식의 세후 배당만큼 더 산 거래를 남기고 재투자 금액 합을 돌려줌")
  void reinvestsAfterTax() {
    List<StrategyTransaction> transactions = new ArrayList<>(List.of(bought(BUY, "10"), bought(EX, "5")));
    List<Plan> plans = List.of(plan(SATURDAY, UNTIL, candle(MONDAY, "40")));

    assertThat(reinvest(transactions, plans, "0.154")).isEqualByComparingTo("16.92");

    StrategyTransaction added = transactions.getLast();
    assertThat(added.getTrigger()).isEqualTo("배당 재투자");
    assertThat(added.getDate()).isEqualTo(SATURDAY);
    assertThat(added.getActualDate()).isEqualTo(MONDAY);
    assertThat(added.getShares()).isEqualByComparingTo("0.423");
  }

  @Test
  @DisplayName("앞 배당으로 더 산 날이 다음 배당락일 뒤면 그 주식은 다음 배당을 받지 않음")
  void excludesSharesBoughtAfterNextExDate() {
    LocalDate nextEx = LocalDate.of(2025, 6, 10);
    List<Plan> plans = DividendReinvestor.plan(history(dividend(EX, SATURDAY), dividend(nextEx, SATURDAY)),
      List.of(candle(MONDAY, "40")), UNTIL);
    List<StrategyTransaction> transactions = new ArrayList<>(List.of(bought(BUY, "10")));

    assertThat(reinvest(transactions, plans, "0")).isEqualByComparingTo("40");
    assertThat(transactions).hasSize(3);
  }

  @Test
  @DisplayName("배당락일 전에 산 주식이 없으면 더 사지 않음")
  void nothingHeld() {
    List<StrategyTransaction> transactions = new ArrayList<>(List.of(bought(EX, "10")));

    assertThat(reinvest(transactions, List.of(plan(null, UNTIL, candle(EX, "50"))), "0")).isEqualByComparingTo("0");
    assertThat(transactions).hasSize(1);
  }

  @Test
  @DisplayName("더 사기 전에 더 사는 날을 넘기고 더 산 날 환율 · 기본 환율 날을 남기며, 원가로 남기게 했을 때만 배당을 쓴 달러로 남김")
  void harvestDateAndFx() {
    TradeFx defaulted = new TradeFx(null, new FxRates(Map.of(MONDAY, new BigDecimal("1360")), Set.of(MONDAY)),
      new BigDecimal("1300"));
    TradeFx manual = new TradeFx(new BigDecimal("1250"), defaulted.dailyFx(), new BigDecimal("1300"));
    List<Plan> plans = List.of(plan(SATURDAY, UNTIL, candle(MONDAY, "40")));
    List<StrategyTransaction> transactions = new ArrayList<>(List.of(bought(BUY, "10")));
    List<LocalDate> passed = new ArrayList<>();

    DividendReinvestor.reinvest(transactions, plans, BigDecimal.ZERO, defaulted, false, passed::add);
    DividendReinvestor.reinvest(transactions, plans, BigDecimal.ZERO, manual, true, passed::add);

    assertThat(passed).containsExactly(MONDAY, MONDAY);
    assertThat(transactions.subList(1, 3)).extracting(tx -> tuple(tx.getFxRate().intValue(), tx.getDefaultFxDate(),
        tx.getCashUsed()))
      .containsExactly(tuple(1360, MONDAY, null), tuple(1250, null, new BigDecimal("20.00")));
  }
}
