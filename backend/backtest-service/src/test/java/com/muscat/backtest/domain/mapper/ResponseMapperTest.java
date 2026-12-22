package com.muscat.backtest.domain.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.common.enums.type.ExecutionTiming;
import com.muscat.backtest.common.enums.type.SkipReason;
import com.muscat.backtest.common.enums.type.StrategyType;
import com.muscat.backtest.common.enums.type.TransactionKind;
import com.muscat.backtest.domain.calculation.ComparisonCalculationResult;
import com.muscat.backtest.domain.calculation.StrategyCalculationResult;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaBandStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.request.SymbolComparisonRequest;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.ComparisonResponse;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.SignalChart;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.model.ComparisonItem;
import com.muscat.backtest.domain.model.OptimalTiming;
import com.muscat.backtest.domain.model.SimulationCalculationResult;
import com.muscat.backtest.domain.model.SkippedRound;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@DisplayName("ResponseMapper 단위 테스트")
class ResponseMapperTest {

  private static final String SYMBOL = "AAPL";
  private static final LocalDate START = LocalDate.of(2024, 1, 1);
  private static final LocalDate END = LocalDate.of(2024, 9, 18);
  private static final LocalDate VALUED = LocalDate.of(2024, 9, 30);
  // 못 산 회차 없음
  private static final List<SkippedRound> NONE = List.of();

  private ResponseMapper mapper;

  @BeforeEach
  void setUp() {
    mapper = new ResponseMapper();
  }

  // ===== 픽스처 =====

  // 응답이 실제로 내보내는 JSON(값이 null 인 칸도 키로 남음)
  private static JsonNode toJson(Object response) {
    return new ObjectMapper().valueToTree(response);
  }

  private static StockPriceDto price(String currentPrice) {
    return new StockPriceDto(
      SYMBOL, "Apple Inc.", new BigDecimal(currentPrice), null, null, null, null,
      END, null, null, null, null, null, null, "USD", true, "EQUITY", null);
  }

  /** 자릿수 반올림이 눈에 보이도록 소수 3자리 이상으로 채운 계산 결과 */
  private static StrategyCalculationResult calculation() {
    return StrategyCalculationResult.builder()
      .totalInvested(new BigDecimal("1000000.678"))
      .totalShares(new BigDecimal("12.3456789"))
      .averagePrice(new BigDecimal("81.005"))
      .averageFxRate(new BigDecimal("1300.123456"))
      .currentValue(new BigDecimal("1234.567"))
      .currentValueKrw(new BigDecimal("1666666.5"))
      .totalDividends(new BigDecimal("12.344"))
      .dividendsReinvested(new BigDecimal("5.678"))
      .totalAssetKrw(new BigDecimal("1667900.9"))
      .cashBalance(BigDecimal.ZERO)
      .realizedProfit(BigDecimal.ZERO)
      .totalReturnPercent(new BigDecimal("23.456"))
      .totalReturnKrw(new BigDecimal("667900.4"))
      .fxReturn(new BigDecimal("38.461"))
      .fxReturnPercent(new BigDecimal("3.846"))
      .currentFxRate(new BigDecimal("1350.0"))
      .build();
  }

  private static List<StrategyTransaction> transactions(int count) {
    return java.util.stream.IntStream.range(0, count)
      .mapToObj(i -> StrategyTransaction.builder().kind(TransactionKind.BUY)
        .date(START.plusMonths(i))
        .actualDate(START.plusMonths(i))
        .price(new BigDecimal("100"))
        .shares(new BigDecimal("1"))
        .amount(new BigDecimal("130000"))
        .fxRate(new BigDecimal("1300"))
        .trigger("월정액")
        .build())
      .toList();
  }

  @Nested
  @DisplayName("toStrategyResponse")
  class ToStrategyResponse {

    @Test
    @DisplayName("기본 환율로 산 날과 기본 환율인 평가일을 겹치지 않게 날짜순으로 싣는다")
    void defaultFxDates() {
      List<StrategyTransaction> txs = new java.util.ArrayList<>(transactions(3));
      txs.set(2, txs.get(2).withDefaultFxDate(START.plusMonths(2)));
      txs.set(0, txs.get(0).withDefaultFxDate(START));
      StrategyCalculationResult calc = calculation().toBuilder().defaultFxValuationDate(END).build();

      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), txs, calc, price("120.5"), NONE);

      assertThat(result.getDefaultFxDates()).containsExactly(START, START.plusMonths(2), END);
    }

    @Test
    @DisplayName("배당 이력을 못 받은 계산이면 배당 못 받은 종목에 요청 종목, 아니면 빈 목록")
    void dividendUnavailableSymbols() {
      StrategyCalculationResult missing = calculation().toBuilder().dividendsUnavailable(true).build();

      assertThat(mapper.toStrategyResponse(dcaRequest(), transactions(2), missing, price("120.5"), NONE)
        .getDividendUnavailableSymbols()).containsExactly(SYMBOL);
      assertThat(mapper.toStrategyResponse(dcaRequest(), transactions(2), calculation(), price("120.5"), NONE)
        .getDividendUnavailableSymbols()).isEmpty();
    }

    @Test
    @DisplayName("기본 환율을 쓴 날이 없으면 빈 목록이다")
    void noDefaultFxDates() {
      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), transactions(2), calculation(), price("120.5"), NONE);

      assertThat(result.getDefaultFxDates()).isEmpty();
    }

    @Test
    @DisplayName("DCA 요청이면 strategyType 이 DCA")
    void dca_타입() {
      DcaStrategyRequest request = DcaStrategyRequest.builder()
        .symbol(SYMBOL).startDate(START).endDate(END)
        .amountPerPurchase(new BigDecimal("100000")).purchaseDay(15)
        .build();

      StrategyResponse result =
        mapper.toStrategyResponse(request, transactions(3), calculation(), price("120.5"), NONE);

      assertThat(result.getStrategyType()).isEqualTo(StrategyType.DCA);
      assertThat(result.getSymbol()).isEqualTo(SYMBOL);
      assertThat(result.getStartDate()).isEqualTo(START);
      assertThat(result.getEndDate()).isEqualTo(END);
    }

    @Test
    @DisplayName("조건부 요청이면 strategyType 이 CONDITIONAL_PURCHASE")
    void 조건부_타입() {
      ConditionalStrategyRequest request = new ConditionalStrategyRequest();
      request.setSymbol(SYMBOL);
      request.setStartDate(START);
      request.setEndDate(END);

      StrategyResponse result =
        mapper.toStrategyResponse(request, transactions(2), calculation(), price("120.5"), NONE);

      assertThat(result.getStrategyType()).isEqualTo(StrategyType.CONDITIONAL_PURCHASE);
    }

    @Test
    @DisplayName("이동평균 교차 요청이면 strategyType 이 MA_CROSS 이고 종목 · 기간을 그대로 싣는다")
    void 이동평균_타입() {
      MaCrossStrategyRequest request = MaCrossStrategyRequest.builder()
        .symbol(SYMBOL).startDate(START).endDate(END).investmentAmount(new BigDecimal("1000000"))
        .build();

      StrategyResponse result =
        mapper.toStrategyResponse(request, transactions(2), calculation(), price("120.5"), NONE);

      assertThat(result.getStrategyType()).isEqualTo(StrategyType.MA_CROSS);
      assertThat(result.getSymbol()).isEqualTo(SYMBOL);
      assertThat(result.getStartDate()).isEqualTo(START);
      assertThat(result.getEndDate()).isEqualTo(END);
    }

    @Test
    @DisplayName("이동평균 밴드 요청이면 strategyType 이 MA_BAND 이고 종목 · 기간을 그대로 싣는다")
    void 밴드_타입() {
      MaBandStrategyRequest request = MaBandStrategyRequest.builder()
        .symbol(SYMBOL).startDate(START).endDate(END).investmentAmount(new BigDecimal("1000000"))
        .build();

      StrategyResponse result =
        mapper.toStrategyResponse(request, transactions(2), calculation(), price("120.5"), NONE);

      assertThat(result.getStrategyType()).isEqualTo(StrategyType.MA_BAND);
      assertThat(result.getSymbol()).isEqualTo(SYMBOL);
      assertThat(result.getStartDate()).isEqualTo(START);
      assertThat(result.getEndDate()).isEqualTo(END);
    }

    @Test
    @DisplayName("미매수 회차(날짜 · 이유)를 그대로 싣는다")
    void 못산_회차() {
      List<SkippedRound> rounds = List.of(new SkippedRound(LocalDate.of(2024, 1, 15), SkipReason.NO_PRICE),
        new SkippedRound(LocalDate.of(2024, 2, 15), SkipReason.CALCULATION_ERROR));
      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), transactions(3), calculation(), price("120.5"),
        rounds);

      assertThat(result.getSkippedRounds()).isEqualTo(rounds);
    }

    @Test
    @DisplayName("거래 건수는 양도세 납부 줄을 빼고 세고, 납부 줄은 낸 달러와 함께 거래 내역에 싣는다")
    void 거래_건수() {
      List<StrategyTransaction> txs = new java.util.ArrayList<>(transactions(7));
      txs.add(StrategyTransaction.builder().kind(TransactionKind.TAX_PAYMENT).date(END).actualDate(END).price(BigDecimal.ZERO).shares(BigDecimal.ZERO)
        .amount(BigDecimal.ZERO).fee(BigDecimal.ZERO).fxRate(new BigDecimal("1300")).taxPaid(new BigDecimal("434.92"))
        .trigger("양도세 납부").build());

      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), txs, calculation(), price("120.5"), NONE);

      assertThat(result.getTotalTransactions()).isEqualTo(7);
      assertThat(result.getTransactions()).hasSize(8);
      JsonNode json = toJson(result).get("transactions");
      assertThat(json.get(7).get("taxPaid").decimalValue()).isEqualByComparingTo("434.92");
      assertThat(json.get(0).get("taxPaid").isNull()).isTrue();
    }

    @Test
    @DisplayName("거래 건수는 연말 정리 매도 · 재매수를 빼고 센다")
    void 거래_건수_연말_정리() {
      List<StrategyTransaction> txs = new java.util.ArrayList<>(transactions(3));
      txs.add(StrategyTransaction.builder().kind(TransactionKind.HARVEST_SELL).date(END).actualDate(END).price(BigDecimal.TEN)
        .shares(new BigDecimal("-1")).amount(BigDecimal.ZERO).fxRate(new BigDecimal("1300")).trigger("손실 상계 매도")
        .build());
      txs.add(StrategyTransaction.builder().kind(TransactionKind.HARVEST_BUY).date(END).actualDate(END).price(BigDecimal.TEN).shares(BigDecimal.ONE)
        .amount(BigDecimal.ZERO).fxRate(new BigDecimal("1300")).trigger("손실 상계 재매수").build());

      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), txs, calculation(), price("120.5"), NONE);

      assertThat(result.getTotalTransactions()).isEqualTo(3);
      assertThat(result.getTransactions()).hasSize(5);
    }

    @Test
    @DisplayName("화면이 읽지 않는 칸(전략 설명 · 재투자 배당 · 원화 잔액 · 수수료 합계 · 달러 총 수익 · 성과 요약)은 응답에 없다")
    void 안_읽는_칸_없음() throws Exception {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(3), calculation(), price("120.5"), NONE);

      JsonNode json = toJson(result);

      assertThat(json.has("totalInvested")).isTrue();
      assertThat(json.has("strategyDetails")).isFalse();
      assertThat(json.has("dividendsReinvested")).isFalse();
      assertThat(json.has("remainingCashKrw")).isFalse();
      assertThat(json.has("totalTradingFee")).isFalse();
      assertThat(json.has("totalReturn")).isFalse();
      assertThat(json.has("performanceSummary")).isFalse();
    }

    @Test
    @DisplayName("거래가 없어도 0건으로 처리한다")
    void 거래_없음() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), List.of(), calculation(), price("120.5"), NONE);

      assertThat(result.getTotalTransactions()).isZero();
      assertThat(result.getTransactions()).isEmpty();
    }

    @Test
    @DisplayName("KRW 금액은 소수점을 버리고 정수로 만든다")
    void krw_반올림() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(1), calculation(), price("120.5"), NONE);

      // 1000000.678 → 1000001 (HALF_UP)
      assertThat(result.getTotalInvested()).isEqualByComparingTo("1000001");
      assertThat(result.getTotalInvested().scale()).isZero();
      // 1666666.5 → 1666667
      assertThat(result.getCurrentValueKrw()).isEqualByComparingTo("1666667");
    }

    @Test
    @DisplayName("USD 금액은 소수 두 자리로 맞춘다")
    void usd_반올림() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(1), calculation(), price("120.5"), NONE);

      assertThat(result.getCurrentValue()).isEqualByComparingTo("1234.57");
      assertThat(result.getCurrentValue().scale()).isEqualTo(2);
      assertThat(result.getTotalReturnPercent()).isEqualByComparingTo("23.46");
      assertThat(result.getFxReturn()).isEqualByComparingTo("38.46");
    }

    @Test
    @DisplayName("주식 수는 소수 여섯 자리를 유지한다")
    void 주식수_자릿수() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(1), calculation(), price("120.5"), NONE);

      // 소수점 이하 유지(자르면 소액 적립식에서 수량이 0 이 됨)
      assertThat(result.getTotalShares().scale()).isEqualTo(6);
      assertThat(result.getTotalShares()).isEqualByComparingTo("12.345679");
    }

    @Test
    @DisplayName("환율은 반올림하지 않고 그대로 넘긴다")
    void 환율_원본_유지() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(1), calculation(), price("120.5"), NONE);

      assertThat(result.getAverageFxRate()).isEqualByComparingTo("1300.123456");
      assertThat(result.getCurrentFxRate()).isEqualByComparingTo("1350.0");
    }

    @Test
    @DisplayName("현재가는 시세를 그대로 쓴다")
    void 현재가() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(1), calculation(), price("120.5"), NONE);

      assertThat(result.getCurrentPrice()).isEqualByComparingTo("120.5");
    }

    @Test
    @DisplayName("전량 매도로 끝나면 평균 단가를 비우고 남은 현금 · 실현 손익을 달러 두 자리로 싣는다")
    void soldOut() {
      StrategyCalculationResult calc = calculation().toBuilder().averagePrice(null)
        .cashBalance(new BigDecimal("1100.456")).realizedProfit(new BigDecimal("100.004")).build();

      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), transactions(1), calc, price("120.5"), NONE);

      assertThat(result.getAveragePrice()).isNull();
      assertThat(result.getCashBalance()).isEqualByComparingTo("1100.46");
      assertThat(result.getRealizedProfit()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("매도가 없으면 남은 현금 · 실현 손익이 0 이다")
    void noSellCash() {
      StrategyResponse result = mapper.toStrategyResponse(dcaRequest(), transactions(1), calculation(), price("120.5"),
        NONE);

      assertThat(result.getCashBalance()).isEqualByComparingTo("0");
      assertThat(result.getRealizedProfit()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("배당수익률을 현재 평가금액 기준으로 계산한다")
    void 배당수익률() {
      StrategyResponse result = mapper.toStrategyResponse(
        dcaRequest(), transactions(1), calculation(), price("120.5"), NONE);

      // 12.344 / (12.3456789 * 120.5) * 100 = 0.8297... → 0.83
      assertThat(result.getDividendYield()).isEqualByComparingTo("0.83");
    }

    private DcaStrategyRequest dcaRequest() {
      return DcaStrategyRequest.builder()
        .symbol(SYMBOL).startDate(START).endDate(END)
        .amountPerPurchase(new BigDecimal("100000")).purchaseDay(15)
        .build();
    }
  }

  @Nested
  @DisplayName("toComparisonResponse")
  class ToComparisonResponse {

    @Test
    @DisplayName("요청과 계산 결과를 옮기고, 최고 · 최저 항목에는 원래 응답을 다시 싣지 않는다")
    void 전달() {
      SimulationResponse detail = SimulationResponse.builder().symbol("AAPL")
        .dailyValues(List.of(new DailyValue(START, BigDecimal.TEN, new BigDecimal("13000")))).build();
      ComparisonItem best = ComparisonItem.builder().name("최고").code("AAPL")
        .totalReturnPercent(new BigDecimal("23.46")).additionalData(detail).build();
      ComparisonItem worst = ComparisonItem.builder().name("최저").code("TSLA").build();

      SymbolComparisonRequest request = new SymbolComparisonRequest();
      request.setStartDate(START);
      request.setEndDate(END);
      request.setInvestmentAmount(new BigDecimal("1000000"));

      ComparisonCalculationResult calc = ComparisonCalculationResult.builder()
        .bestPerformer(best)
        .worstPerformer(worst)
        .averageReturn(new BigDecimal("12.34"))
        .medianReturn(new BigDecimal("10.00"))
        .build();

      ComparisonResponse result =
        mapper.toComparisonResponse(request, List.of(best, worst), calc);

      assertThat(result.getStartDate()).isEqualTo(START);
      assertThat(result.getEndDate()).isEqualTo(END);
      assertThat(result.getInvestmentAmount()).isEqualByComparingTo("1000000");
      assertThat(result.getItems()).containsExactly(best, worst);
      assertThat(result.getBestPerformer()).satisfies(item -> {
        assertThat(item.getName()).isEqualTo("최고");
        assertThat(item.getTotalReturnPercent()).isEqualByComparingTo("23.46");
        assertThat(item.getAdditionalData()).isNull();
      });
      assertThat(result.getWorstPerformer().getName()).isEqualTo("최저");
      assertThat(result.getItems().getFirst().getAdditionalData()).isSameAs(detail);
      assertThat(result.getAverageReturn()).isEqualByComparingTo("12.34");
      assertThat(result.getMedianReturn()).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("화면이 읽지 않는 요약 문장 · 상세 맵은 응답에 없다")
    void 안_읽는_칸_없음() {
      SymbolComparisonRequest request = new SymbolComparisonRequest();
      request.setStartDate(START);
      request.setEndDate(END);
      ComparisonCalculationResult calc = ComparisonCalculationResult.builder()
        .averageReturn(BigDecimal.ONE)
        .medianReturn(BigDecimal.ONE)
        .build();

      JsonNode json = toJson(mapper.toComparisonResponse(request, List.of(), calc));

      assertThat(json.has("averageReturn")).isTrue();
      assertThat(json.has("summary")).isFalse();
      assertThat(json.has("analysisDetails")).isFalse();
    }

    @Test
    @DisplayName("비교 대상이 없어도 빈 목록으로 만든다")
    void 항목_없음() {
      SymbolComparisonRequest request = new SymbolComparisonRequest();
      request.setStartDate(START);
      request.setEndDate(END);
      request.setInvestmentAmount(BigDecimal.ONE);

      ComparisonResponse result = mapper.toComparisonResponse(
        request, List.of(), ComparisonCalculationResult.builder().build());

      assertThat(result.getItems()).isEmpty();
      assertThat(result.getBestPerformer()).isNull();
    }
  }

  @Nested
  @DisplayName("toSimulationResponse")
  class ToSimulationResponse {

    @Test
    @DisplayName("통화별 자릿수를 나눠서 맞춘다")
    void 통화별_반올림() {
      SimulationResponse result = simulate(new BigDecimal("500.4"), null, null, null, null, null);

      assertThat(result.getCurrentValue().scale()).isEqualTo(2);      // USD
      assertThat(result.getCurrentValueKrw().scale()).isZero();       // KRW
      assertThat(result.getShares().scale()).isEqualTo(6);            // 주식 수
    }

    @Test
    @DisplayName("잔액이 있으면 현재 환율로 원화 잔액을 만든다")
    void 잔액_환산() {
      SimulationResponse result = simulate(new BigDecimal("100"), null, null, null, null, null);

      // 100 USD * 1350 = 135,000 KRW
      assertThat(result.getRemainingCashKrw()).isEqualByComparingTo("135000");
    }

    @Test
    @DisplayName("잔액이 0이면 원화 잔액도 0")
    void 잔액_없음() {
      SimulationResponse result = simulate(BigDecimal.ZERO, null, null, null, null, null);

      assertThat(result.getRemainingCashKrw()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("잔액이 음수여도 환산하지 않고 0으로 둔다")
    void 잔액_음수() {
      // isPositive 로 음수 환산 차단
      SimulationResponse result =
        simulate(new BigDecimal("-50"), null, null, null, null, null);

      assertThat(result.getRemainingCashKrw()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("최적 매매 정보가 없으면 null 을 유지한다")
    void 최적값_없음() {
      SimulationResponse result = simulate(BigDecimal.TEN, null, null, null, null, null);

      assertThat(result.getOptimalBuyPrice()).isNull();
      assertThat(result.getOptimalSellPrice()).isNull();
      assertThat(result.getOptimalReturnPercent()).isNull();
      assertThat(result.getDividendsReinvested()).isNull();
    }

    @Test
    @DisplayName("최적 매매 정보가 있으면 날짜는 그대로, 값은 USD 자릿수로 맞춘다")
    void 최적값_있음() {
      SimulationResponse result = simulate(
        BigDecimal.TEN,
        new BigDecimal("100.456"), new BigDecimal("150.454"),
        new BigDecimal("49.786"), new BigDecimal("7.891"),
        List.of(LocalDate.of(2024, 3, 1)));

      assertThat(result.getOptimalBuyDate()).isEqualTo(LocalDate.of(2024, 2, 1));
      assertThat(result.getOptimalSellDate()).isEqualTo(LocalDate.of(2024, 8, 1));
      assertThat(result.getOptimalBuyPrice()).isEqualByComparingTo("100.46");
      assertThat(result.getOptimalSellPrice()).isEqualByComparingTo("150.45");
      assertThat(result.getOptimalReturnPercent()).isEqualByComparingTo("49.79");
      assertThat(result.getDividendsReinvested()).isEqualByComparingTo("7.89");
      assertThat(result.getDividendReinvestDates()).containsExactly(LocalDate.of(2024, 3, 1));
    }

    @Test
    @DisplayName("화면이 읽지 않는 달러 총 수익 · 성과 요약은 응답에 없다")
    void 안_읽는_칸_없음() {
      JsonNode json = toJson(simulate(BigDecimal.TEN, null, null, null, null, null));

      assertThat(json.has("totalReturnKrw")).isTrue();
      assertThat(json.has("totalReturn")).isFalse();
      assertThat(json.has("performanceSummary")).isFalse();
    }

    @Test
    @DisplayName("요청 값과 받은 평가일은 그대로 옮긴다")
    void 요청_전달() {
      SimulationResponse result = simulate(BigDecimal.TEN, null, null, null, null, null);

      assertThat(result.getSymbol()).isEqualTo(SYMBOL);
      assertThat(result.getPurchaseDate()).isEqualTo(START);
      assertThat(result.getInvestmentAmount()).isEqualByComparingTo("1000000");
      assertThat(result.getCurrentDate()).isEqualTo(VALUED);
    }

    private SimulationResponse simulate(
      BigDecimal remainingCash,
      BigDecimal optimalBuyPrice, BigDecimal optimalSellPrice,
      BigDecimal optimalReturnPercent, BigDecimal dividendsReinvested,
      List<LocalDate> reinvestDates) {

      SimulationRequest request = SimulationRequest.builder()
        .symbol(SYMBOL)
        .purchaseDate(START)
        .investmentAmount(new BigDecimal("1000000"))
        .build();

      SimulationCalculationResult calculation = new SimulationCalculationResult(
        new BigDecimal("1000000"),       // investmentKrw
        new BigDecimal("100.00"),        // purchasePriceUsd
        new BigDecimal("12.3456789"),    // shares
        new BigDecimal("120.50"),        // currentPriceUsd
        new BigDecimal("1234.567"),      // currentValueUsd
        new BigDecimal("1666666.5"),     // currentValueKrw
        new BigDecimal("234.567"),       // stockReturn
        new BigDecimal("23.456"),        // stockReturnPercent
        new BigDecimal("1300.00"),       // purchaseFxRate
        new BigDecimal("1350.00"),       // currentFxRate
        new BigDecimal("38.461"),        // fxReturn
        new BigDecimal("3.846"),         // fxReturnPercent
        new BigDecimal("12.344"),        // totalDividends
        new BigDecimal("1.234"),         // dividendYield
        new BigDecimal("2.505"),         // tradingFee
        remainingCash,
        new BigDecimal("1667900.9"),     // totalAssetKrw
        new BigDecimal("667900.4"),      // totalReturnKrw
        new BigDecimal("23.456"),        // totalReturnPercent
        dividendsReinvested,
        reinvestDates,
        List.of(),
        List.of(),
        null);
      OptimalTiming timing = new OptimalTiming(
        optimalBuyPrice == null ? null : LocalDate.of(2024, 2, 1),
        optimalBuyPrice,
        optimalSellPrice == null ? null : LocalDate.of(2024, 8, 1),
        optimalSellPrice,
        optimalReturnPercent);

      return mapper.toSimulationResponse(request, calculation, timing, VALUED);
    }
  }

  @Nested
  @DisplayName("toComparisonItem")
  class ToComparisonItem {

    @Test
    @DisplayName("시뮬레이션은 category 가 SYMBOL")
    void 시뮬레이션_변환() {
      SimulationResponse simulation = SimulationResponse.builder()
        .symbol(SYMBOL)
        .investmentAmount(new BigDecimal("1000000"))
        .shares(new BigDecimal("12.345679"))
        .purchasePrice(new BigDecimal("100.00"))
        .currentValue(new BigDecimal("1234.57"))
        .currentValueKrw(new BigDecimal("1666667"))
        .totalReturnPercent(new BigDecimal("23.46"))
        .totalReturnKrw(new BigDecimal("667900"))
        .fxReturn(new BigDecimal("38.46"))
        .fxReturnPercent(new BigDecimal("3.85"))
        .totalDividends(new BigDecimal("12.34"))
        .optimalBuyDate(LocalDate.of(2024, 2, 1))
        .optimalSellDate(LocalDate.of(2024, 8, 1))
        .build();

      ComparisonItem item = mapper.toComparisonItemFromSimulation(simulation, "애플");

      assertThat(item.getName()).isEqualTo("애플");
      assertThat(item.getCode()).isEqualTo(SYMBOL);
      assertThat(item.getCategory()).isEqualTo("SYMBOL");
      assertThat(item.getTotalReturnPercent()).isEqualByComparingTo("23.46");
      // 날짜는 문자열로
      assertThat(item.getOptimalBuyDate()).isEqualTo("2024-02-01");
      assertThat(item.getOptimalSellDate()).isEqualTo("2024-08-01");
      assertThat(item.getAdditionalData()).isEqualTo(simulation);
    }

    @Test
    @DisplayName("시뮬레이션 · 전략 응답의 양도세를 비교 항목에 그대로 옮긴다")
    void 양도세() {
      CapitalGainsTax tax = new CapitalGainsTax(
        List.of(new CapitalGainsTax.Year(2024, new BigDecimal("3000000"), new BigDecimal("2500000"), new BigDecimal("110000"),
          LocalDate.of(2025, 5, 1), new BigDecimal("110000"))),
        new BigDecimal("110000"), new BigDecimal("110000"), BigDecimal.ZERO, new BigDecimal("1420000"),
        new BigDecimal("8470000"), new BigDecimal("9890000"), new BigDecimal("23.63"));

      assertThat(mapper.toComparisonItemFromSimulation(
        SimulationResponse.builder().symbol(SYMBOL).capitalGainsTax(tax).build(), "애플").getCapitalGainsTax())
        .isEqualTo(tax);
      assertThat(mapper.toComparisonItemFromStrategy(
        StrategyResponse.builder().symbol(SYMBOL).capitalGainsTax(tax).build(), "DCA").getCapitalGainsTax())
        .isEqualTo(tax);
      assertThat(mapper.toComparisonItemFromStrategy(StrategyResponse.builder().symbol(SYMBOL).build(), "DCA")
        .getCapitalGainsTax()).isNull();
    }

    private final DailyValue day = new DailyValue(LocalDate.of(2024, 1, 2), BigDecimal.TEN, new BigDecimal("13000"),
      new BigDecimal("-1.50"), new BigDecimal("-2.00"));

    @Test
    @DisplayName("비교 항목의 원래 응답에 낙폭을 뺀 일별 값을 싣는다")
    void 일별_값() {
      SimulationResponse simulation = SimulationResponse.builder().symbol(SYMBOL)
        .metricsKrw(com.muscat.backtest.domain.dto.response.PerformanceMetrics.empty())
        .dailyValues(List.of(day))
        .build();

      ComparisonItem item = mapper.toComparisonItemFromSimulation(simulation, "애플");

      SimulationResponse carried = (SimulationResponse) item.getAdditionalData();
      assertThat(carried.getDailyValues())
        .containsExactly(new DailyValue(LocalDate.of(2024, 1, 2), BigDecimal.TEN, new BigDecimal("13000")));
      assertThat(carried.getMetricsKrw()).isNotNull();
      // 넘긴 응답은 그대로
      assertThat(simulation.getDailyValues()).containsExactly(day);
    }

    @Test
    @DisplayName("비교 항목의 원래 응답에는 매수일별 수익률을 싣지 않는다")
    void 매수일별_수익률_뺌() {
      SimulationResponse simulation = SimulationResponse.builder().symbol(SYMBOL)
        .purchaseDayReturns(List.of(new com.muscat.backtest.domain.dto.response.PurchaseDayReturn(
          LocalDate.of(2024, 1, 2), BigDecimal.ONE, BigDecimal.ONE)))
        .build();

      SimulationResponse carried = (SimulationResponse) mapper.toComparisonItemFromSimulation(simulation, "애플")
        .getAdditionalData();

      assertThat(carried.getPurchaseDayReturns()).isEmpty();
      assertThat(simulation.getPurchaseDayReturns()).hasSize(1);
    }

    @Test
    @DisplayName("전략 비교 항목의 원래 응답에도 낙폭을 뺀 일별 값을 싣는다")
    void 전략_일별_값() {
      StrategyResponse strategy = StrategyResponse.builder().symbol(SYMBOL).dailyValues(List.of(day)).build();

      ComparisonItem item = mapper.toComparisonItemFromStrategy(strategy, "DCA");

      assertThat(((StrategyResponse) item.getAdditionalData()).getDailyValues())
        .containsExactly(new DailyValue(LocalDate.of(2024, 1, 2), BigDecimal.TEN, new BigDecimal("13000")));
      assertThat(strategy.getDailyValues()).containsExactly(day);
    }

    @Test
    @DisplayName("JSON 에서 비교 항목의 일별 값에는 낙폭 칸이 없고 단일 응답에는 있다")
    void 일별_값_json() {
      StrategyResponse strategy = StrategyResponse.builder().symbol(SYMBOL).dailyValues(List.of(day)).build();

      JsonNode compared = toJson(mapper.toComparisonItemFromStrategy(strategy, "DCA"))
        .get("additionalData").get("dailyValues").get(0);
      JsonNode single = toJson(strategy).get("dailyValues").get(0);

      assertThat(compared.get("valueKrw").decimalValue()).isEqualByComparingTo("13000");
      assertThat(compared.has("drawdownUsd")).isFalse();
      assertThat(compared.has("drawdownKrw")).isFalse();
      assertThat(single.get("drawdownKrw").decimalValue()).isEqualByComparingTo("-2.00");
    }

    @Test
    @DisplayName("전략 비교 항목의 원래 응답에는 이동평균 차트 · 체결 시점을 싣지 않고, 단일 응답 JSON 에서 평균이 안 찬 날은 평균 칸이 없다")
    void 이동평균_차트_뺌() {
      SignalChart chart = new SignalChart(SYMBOL,
        List.of(SignalChart.Point.averages(LocalDate.of(2024, 1, 2), new BigDecimal("185.64"), null, null),
          SignalChart.Point.averages(LocalDate.of(2024, 1, 3), new BigDecimal("186.10"), new BigDecimal("185.87"),
            new BigDecimal("184.20"))),
        List.of(new SignalChart.Cross(LocalDate.of(2024, 1, 3), SignalChart.CrossType.GOLDEN)));
      StrategyResponse strategy = StrategyResponse.builder().symbol(SYMBOL).signalChart(chart)
        .executionTiming(ExecutionTiming.SAME_DAY_CLOSE).build();

      ComparisonItem item = mapper.toComparisonItemFromStrategy(strategy, "이동평균");

      assertThat(((StrategyResponse) item.getAdditionalData()).getSignalChart()).isNull();
      assertThat(((StrategyResponse) item.getAdditionalData()).getExecutionTiming()).isNull();
      assertThat(strategy.getSignalChart()).isEqualTo(chart);
      JsonNode single = toJson(strategy).get("signalChart");
      assertThat(single.get("points").get(0).has("shortAverage")).isFalse();
      assertThat(single.get("points").get(0).has("longAverage")).isFalse();
      assertThat(single.get("points").get(1).get("longAverage").decimalValue()).isEqualByComparingTo("184.20");
      assertThat(single.get("crosses").get(0).get("type").asText()).isEqualTo("GOLDEN");
    }

    @Test
    @DisplayName("밴드 점은 JSON 에 평균 · 위 선 · 아래 선만 싣고 두 이동평균 칸은 없으며, 평균이 안 찬 날은 세 칸이 없다")
    void 밴드_차트_칸() {
      SignalChart chart = new SignalChart(SYMBOL,
        List.of(SignalChart.Point.band(LocalDate.of(2024, 1, 2), new BigDecimal("185.64"), null, null, null),
          SignalChart.Point.band(LocalDate.of(2024, 1, 3), new BigDecimal("186.10"), new BigDecimal("180.20"),
            new BigDecimal("184.71"), new BigDecimal("175.70"))),
        List.of());

      JsonNode points = toJson(StrategyResponse.builder().symbol(SYMBOL).signalChart(chart).build())
        .get("signalChart").get("points");

      assertThat(points.get(0).size()).isEqualTo(2);
      assertThat(points.get(1).has("shortAverage")).isFalse();
      assertThat(points.get(1).has("longAverage")).isFalse();
      assertThat(points.get(1).get("average").decimalValue()).isEqualByComparingTo("180.20");
      assertThat(points.get(1).get("upperBand").decimalValue()).isEqualByComparingTo("184.71");
      assertThat(points.get(1).get("lowerBand").decimalValue()).isEqualByComparingTo("175.70");
    }

    @Test
    @DisplayName("비교 항목에는 화면이 읽지 않는 달러 총 수익 · 성과 메모를 싣지 않는다")
    void 안_읽는_칸_없음() {
      JsonNode fromSimulation = toJson(
        mapper.toComparisonItemFromSimulation(SimulationResponse.builder().symbol(SYMBOL).build(), "애플"));
      JsonNode fromStrategy = toJson(
        mapper.toComparisonItemFromStrategy(StrategyResponse.builder().symbol(SYMBOL).build(), "DCA"));

      for (JsonNode item : List.of(fromSimulation, fromStrategy)) {
        assertThat(item.has("totalReturnPercent")).isTrue();
        assertThat(item.has("totalReturn")).isFalse();
        assertThat(item.has("performanceNote")).isFalse();
      }
    }

    @Test
    @DisplayName("최적 매매일이 없으면 문자열도 null")
    void 최적일_없음() {
      SimulationResponse simulation = SimulationResponse.builder().symbol(SYMBOL).build();

      ComparisonItem item = mapper.toComparisonItemFromSimulation(simulation, "애플");

      assertThat(item.getOptimalBuyDate()).isNull();
      assertThat(item.getOptimalSellDate()).isNull();
    }

    @Test
    @DisplayName("전략은 category 가 STRATEGY")
    void 전략_변환() {
      StrategyResponse strategy = StrategyResponse.builder()
        .symbol(SYMBOL)
        .totalInvested(new BigDecimal("1000001"))
        .totalShares(new BigDecimal("12.345679"))
        .averagePrice(new BigDecimal("81.01"))
        .currentValue(new BigDecimal("1234.57"))
        .currentValueKrw(new BigDecimal("1666667"))
        .totalReturnPercent(new BigDecimal("23.46"))
        .totalReturnKrw(new BigDecimal("667900"))
        .fxReturn(new BigDecimal("38.46"))
        .fxReturnPercent(new BigDecimal("3.85"))
        .totalDividends(new BigDecimal("12.34"))
        .build();

      ComparisonItem item = mapper.toComparisonItemFromStrategy(strategy, "DCA");

      assertThat(item.getName()).isEqualTo("DCA");
      assertThat(item.getCategory()).isEqualTo("STRATEGY");
      assertThat(item.getAdditionalData()).isEqualTo(strategy);
      // 전략에는 최적 매매 개념 없음
      assertThat(item.getOptimalBuyDate()).isNull();
    }
  }
}
