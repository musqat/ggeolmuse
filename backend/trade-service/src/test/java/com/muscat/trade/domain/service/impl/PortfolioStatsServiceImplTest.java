package com.muscat.trade.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.FlowPeriod;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.config.TradeProperties;
import com.muscat.trade.domain.dto.account.ExchangeRecordDto;
import com.muscat.trade.domain.dto.response.DividendStatsResponse;
import com.muscat.trade.domain.dto.response.DividendStatsResponse.Payout;
import com.muscat.trade.domain.dto.response.DividendStatsResponse.SymbolDividend;
import com.muscat.trade.domain.dto.response.FxStatsResponse;
import com.muscat.trade.domain.dto.response.FxStatsResponse.Exchange;
import com.muscat.trade.domain.dto.response.MarketComparisonResponse;
import com.muscat.trade.domain.dto.response.MarketComparisonResponse.MarketPoint;
import com.muscat.trade.domain.dto.response.ProfitDetailResponse;
import com.muscat.trade.domain.dto.response.ProfitDetailResponse.Holding;
import com.muscat.trade.domain.dto.response.ProfitDetailResponse.MonthlyProfit;
import com.muscat.trade.domain.dto.response.ProfitDetailResponse.Sale;
import com.muscat.trade.domain.dto.response.ProfitFlowResponse.ProfitPoint;
import com.muscat.trade.domain.dto.response.SymbolContributionResponse;
import com.muscat.trade.domain.dto.response.SymbolContributionResponse.SymbolContribution;
import com.muscat.trade.domain.dto.response.TradingHabitsResponse;
import com.muscat.trade.domain.dto.response.TradingHabitsResponse.SymbolTrades;
import com.muscat.trade.domain.dto.response.TradingHabitsResponse.WeekdayTrades;
import com.muscat.trade.domain.entity.DividendPayout;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.port.AccountPort;
import com.muscat.trade.domain.port.MarketDataPort;
import com.muscat.trade.domain.repository.DividendPayoutRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.ProfitFlowService;
import com.muscat.trade.domain.service.support.DividendAmounts;
import com.muscat.trade.domain.service.support.PortfolioStatsReader;
import com.muscat.trade.domain.service.support.PortfolioStatsReader.AccountActivity;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("계좌 통계 탭 · 시장 비교 조회")
class PortfolioStatsServiceImplTest {

  private static final String USER = "user-1";
  private static final long ACCOUNT = 3L;
  private static final LocalDate TODAY = LocalDate.of(2024, 11, 10);
  private static final LocalDate CLOSE_DATE = LocalDate.of(2024, 11, 8);

  @Mock
  private TradeRepository tradeRepository;

  @Mock
  private DividendPayoutRepository dividendPayoutRepository;

  @Mock
  private MarketDataPort marketDataPort;

  @Mock
  private ProfitFlowService profitFlowService;

  @Mock
  private AccountPort accountPort;

  private PortfolioStatsServiceImpl service;

  private long ids = 1;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2024-11-10T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    service = new PortfolioStatsServiceImpl(
      new PortfolioStatsReader(tradeRepository, dividendPayoutRepository, marketDataPort),
      profitFlowService, accountPort, new TradeProperties(), clock);
  }

  private Trade trade(long accountId, TradeType type, String symbol, String quantity, String price, String fee,
                      LocalDate tradeDate, TradeStatus status) {
    return Trade.builder()
      .id(ids++)
      .userId(USER)
      .accountId(accountId)
      .symbol(symbol)
      .tradeType(type)
      .quantity(new BigDecimal(quantity))
      .price(new BigDecimal(price))
      .fee(new BigDecimal(fee))
      .totalAmount(BigDecimal.ZERO)
      .tradeDate(tradeDate)
      .executedAt(tradeDate.atTime(10, 0))
      .createdAt(tradeDate.atTime(10, 0))
      .status(status)
      .build();
  }

  private Trade buy(long accountId, String symbol, String quantity, String price, String fee, LocalDate date) {
    return trade(accountId, TradeType.BUY, symbol, quantity, price, fee, date, TradeStatus.COMPLETED);
  }

  private Trade sell(long accountId, String symbol, String quantity, String price, String fee, LocalDate date) {
    return trade(accountId, TradeType.SELL, symbol, quantity, price, fee, date, TradeStatus.COMPLETED);
  }

  private static DividendPayout payout(String symbol, LocalDate exDate, String net) {
    return payout(ACCOUNT, symbol, exDate, net);
  }

  private static DividendPayout payout(long accountId, String symbol, LocalDate exDate, String net) {
    return DividendPayout.of(USER, accountId, symbol, exDate,
      new DividendAmounts(new BigDecimal("0.20"), new BigDecimal("10"), new BigDecimal(net), BigDecimal.ZERO,
        new BigDecimal(net)), LocalDateTime.of(2024, 9, 1, 9, 0));
  }

  private static OHLCPriceDto candle(String symbol, LocalDate date, String close) {
    BigDecimal price = new BigDecimal(close);
    return new OHLCPriceDto(symbol, date, price, price, price, price, price, 1000L, "USD", true);
  }

  private void ownAccount(List<Trade> trades, DividendPayout... payouts) {
    given(tradeRepository.findFirstByAccountIdOrderByIdAsc(ACCOUNT)).willReturn(Optional.of(trades.getFirst()));
    given(tradeRepository.findByUserIdAndAccountId(USER, ACCOUNT)).willReturn(trades);
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of(payouts));
  }

  private void fx(Map<String, BigDecimal> rates) {
    given(marketDataPort.getBulkFxRates(List.copyOf(rates.keySet().stream().sorted().toList())))
      .willReturn(rates);
  }

  // 요청한 날짜 가운데 rates 에 있는 날짜만 돌려주는 일괄 환율
  private void fxByDate(Map<String, BigDecimal> rates) {
    given(marketDataPort.getBulkFxRates(anyList())).willAnswer(invocation -> {
      List<String> dates = invocation.getArgument(0);
      return dates.stream().filter(rates::containsKey).collect(Collectors.toMap(date -> date, rates::get));
    });
  }

  private static ExchangeRecordDto krwToUsd(long accountId, LocalDate date, String usd, String rate) {
    BigDecimal dollars = new BigDecimal(usd);
    BigDecimal fxRate = new BigDecimal(rate);
    return new ExchangeRecordDto(accountId, date.atTime(10, 15, 30), "KRW", "USD", dollars.multiply(fxRate), dollars,
      fxRate);
  }

  private static ExchangeRecordDto usdToKrw(long accountId, LocalDate date, String usd, String rate) {
    BigDecimal dollars = new BigDecimal(usd);
    BigDecimal fxRate = new BigDecimal(rate);
    return new ExchangeRecordDto(accountId, date.atTime(10, 15, 30), "USD", "KRW", dollars, dollars.multiply(fxRate),
      fxRate);
  }

  private static ProfitPoint point(LocalDate date, String profitKrw) {
    return new ProfitPoint(date, new BigDecimal(profitKrw), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
      BigDecimal.ZERO);
  }

  @Test
  @DisplayName("수익 자세히는 기간 안 매도를 판 날 환율로, 기간 끝에 들고 있는 종목을 마지막 수익 흐름 점 날짜 종가 · 환율로 내고 달마다 수익은 수익 흐름 점으로 낸다")
  void profit_OneAccount() {
    Trade inPeriod = sell(ACCOUNT, "AAPL", "2", "120.00", "0.00", LocalDate.of(2024, 10, 20));
    ownAccount(List.of(
      buy(ACCOUNT, "AAPL", "10", "100.00", "1.00", LocalDate.of(2024, 9, 2)),
      sell(ACCOUNT, "AAPL", "4", "110.00", "0.00", LocalDate.of(2024, 10, 1)),
      inPeriod,
      trade(ACCOUNT, TradeType.SELL, "AAPL", "1", "130.00", "0.00", LocalDate.of(2024, 11, 5),
        TradeStatus.PENDING)));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 10, 10), "500"), point(LocalDate.of(2024, 10, 31), "900"),
      point(CLOSE_DATE, "1200")));
    given(marketDataPort.getOHLCPriceRange("AAPL", "2024-10-25", "2024-11-08"))
      .willReturn(List.of(candle("AAPL", CLOSE_DATE, "125.00")));
    fx(Map.of("2024-10-20", new BigDecimal("1350"), "2024-11-08", new BigDecimal("1400")));

    ProfitDetailResponse response = service.profit(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.monthly()).extracting(MonthlyProfit::month)
      .containsExactly(YearMonth.of(2024, 10), YearMonth.of(2024, 11));
    assertThat(response.monthly()).extracting(MonthlyProfit::profitKrw)
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("400"), new BigDecimal("300"));
    assertThat(response.sales()).hasSize(1);
    Sale sale = response.sales().getFirst();
    assertThat(sale.tradeId()).isEqualTo(inPeriod.getId());
    assertThat(sale.accountId()).isEqualTo(ACCOUNT);
    assertThat(sale.realizedUsd()).isEqualByComparingTo("40.00");
    assertThat(sale.fxRate()).isEqualByComparingTo("1350");
    assertThat(sale.realizedKrw()).isEqualByComparingTo("54000");
    assertThat(sale.returnPercent()).isEqualByComparingTo("20.00");
    assertThat(response.realizedKrw()).isEqualByComparingTo("54000");
    Holding holding = response.holdings().getFirst();
    assertThat(holding.symbol()).isEqualTo("AAPL");
    assertThat(holding.quantity()).isEqualByComparingTo("4");
    assertThat(holding.averagePriceUsd()).isEqualByComparingTo("100.00");
    assertThat(holding.closeUsd()).isEqualByComparingTo("125.00");
    assertThat(holding.closeDate()).isEqualTo(CLOSE_DATE);
    assertThat(holding.unrealizedUsd()).isEqualByComparingTo("100.00");
    assertThat(holding.unrealizedKrw()).isEqualByComparingTo("140000");
    assertThat(holding.returnPercent()).isEqualByComparingTo("25.00");
    assertThat(response.unrealizedKrw()).isEqualByComparingTo("140000");
    verify(profitFlowService).points(eq(USER),
      argThat(activities -> activities.size() == 1 && activities.getFirst().accountId() == ACCOUNT
        && activities.getFirst().trades().size() == 4),
      eq(TODAY));
  }

  @Test
  @DisplayName("전체 계좌 수익 자세히는 모든 계좌의 매도를 모으고 들고 있는 종목은 종목마다 합친다")
  void profit_AllAccountsMergesHoldings() {
    LocalDate soldOn = LocalDate.of(2024, 10, 1);
    Trade aaplBuy = buy(ACCOUNT, "AAPL", "2", "100.00", "0.00", LocalDate.of(2024, 9, 2));
    Trade otherAaplBuy = buy(4L, "AAPL", "1", "130.00", "0.00", LocalDate.of(2024, 9, 3));
    Trade aaplSell = sell(ACCOUNT, "AAPL", "1", "150.00", "0.00", soldOn);
    Trade msftBuy = buy(4L, "MSFT", "1", "50.00", "0.00", LocalDate.of(2024, 9, 3));
    Trade msftSell = sell(4L, "MSFT", "1", "60.00", "0.00", soldOn);
    given(tradeRepository.findByUserId(USER)).willReturn(List.of(msftSell, aaplSell, msftBuy, otherAaplBuy, aaplBuy));
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of());
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 9, 30), "100"), point(soldOn, "300"), point(CLOSE_DATE, "500")));
    given(marketDataPort.getOHLCPriceRange("AAPL", "2024-10-25", "2024-11-08"))
      .willReturn(List.of(candle("AAPL", CLOSE_DATE, "120.00")));
    fx(Map.of("2024-10-01", new BigDecimal("1300"), "2024-11-08", new BigDecimal("1400")));

    ProfitDetailResponse response = service.profit(USER, "all", FlowPeriod.ALL);

    assertThat(response.monthly()).extracting(MonthlyProfit::profitKrw)
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("100"), new BigDecimal("200"), new BigDecimal("200"));
    assertThat(response.sales()).extracting(Sale::tradeId).containsExactly(msftSell.getId(), aaplSell.getId());
    assertThat(response.sales()).extracting(Sale::realizedKrw)
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("13000"), new BigDecimal("65000"));
    assertThat(response.realizedKrw()).isEqualByComparingTo("78000");
    assertThat(response.holdings()).hasSize(1);
    Holding aapl = response.holdings().getFirst();
    assertThat(aapl.quantity()).isEqualByComparingTo("2");
    assertThat(aapl.averagePriceUsd()).isEqualByComparingTo("115.00");
    assertThat(aapl.unrealizedKrw()).isEqualByComparingTo("14000");
    assertThat(aapl.returnPercent()).isEqualByComparingTo("4.35");
    verify(tradeRepository, never()).findFirstByAccountIdOrderByIdAsc(any());
  }

  @Test
  @DisplayName("종목별 기여는 기간 시작 전날과 마지막 수익 흐름 점 날짜의 종가 · 환율로 칸마다 늘어난 원화를 낸다")
  void symbols_EndMinusDayBeforePeriod() {
    ownAccount(List.of(
        buy(ACCOUNT, "AAPL", "10", "100.00", "1.00", LocalDate.of(2024, 9, 2)),
        sell(ACCOUNT, "AAPL", "4", "110.00", "0.50", LocalDate.of(2024, 10, 20)),
        buy(ACCOUNT, "MSFT", "1", "50.00", "0.00", LocalDate.of(2024, 10, 25))),
      payout("AAPL", LocalDate.of(2024, 11, 1), "2.00"));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 10, 10), "5000"), point(CLOSE_DATE, "173000")));
    given(marketDataPort.getOHLCPriceRange("AAPL", "2024-09-26", "2024-11-08")).willReturn(List.of(
      candle("AAPL", LocalDate.of(2024, 10, 10), "105.00"), candle("AAPL", CLOSE_DATE, "120.00")));
    given(marketDataPort.getOHLCPriceRange("MSFT", "2024-10-25", "2024-11-08"))
      .willReturn(List.of(candle("MSFT", CLOSE_DATE, "55.00")));
    fx(Map.of("2024-10-10", new BigDecimal("1300"), "2024-11-08", new BigDecimal("1400")));

    SymbolContributionResponse response = service.symbols(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.symbols()).extracting(SymbolContribution::symbol).containsExactly("AAPL", "MSFT");
    SymbolContribution aapl = response.symbols().getFirst();
    assertThat(aapl.realizedKrw()).isEqualByComparingTo("56000");
    assertThat(aapl.unrealizedKrw()).isEqualByComparingTo("103000");
    assertThat(aapl.dividendKrw()).isEqualByComparingTo("2800");
    assertThat(aapl.feeKrw()).isEqualByComparingTo("800");
    assertThat(aapl.totalKrw()).isEqualByComparingTo("161000");
    assertThat(aapl.sharePercent()).isEqualByComparingTo("95.83");
    assertThat(response.symbols().getLast().totalKrw()).isEqualByComparingTo("7000");
    assertThat(response.symbols().getLast().sharePercent()).isEqualByComparingTo("4.17");
    assertThat(response.totalKrw()).isEqualByComparingTo("168000");
  }

  @Test
  @DisplayName("전체 기간 종목별 기여는 시작 전 값 없이 기간 끝 값만 보고 계좌마다의 종목을 합친다")
  void symbols_AllPeriodAllAccounts() {
    given(tradeRepository.findByUserId(USER)).willReturn(List.of(
      buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 9, 2)),
      buy(4L, "AAPL", "1", "110.00", "0.00", LocalDate.of(2024, 9, 3))));
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of());
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(point(CLOSE_DATE, "42000")));
    given(marketDataPort.getOHLCPriceRange("AAPL", "2024-10-25", "2024-11-08"))
      .willReturn(List.of(candle("AAPL", CLOSE_DATE, "120.00")));
    fx(Map.of("2024-11-08", new BigDecimal("1400")));

    SymbolContributionResponse response = service.symbols(USER, "all", FlowPeriod.ALL);

    assertThat(response.symbols()).hasSize(1);
    assertThat(response.symbols().getFirst().unrealizedKrw()).isEqualByComparingTo("42000");
    assertThat(response.symbols().getFirst().sharePercent()).isEqualByComparingTo("100");
    assertThat(response.symbols().getFirst().held()).isTrue();
    assertThat(response.totalKrw()).isEqualByComparingTo("42000");
  }

  @Test
  @DisplayName("수익 자세히 · 종목별 기여의 기간 끝은 마지막 수익 흐름 점 날짜라 전체 기간 평가 손익과 종목 합이 그 점의 수익과 같다")
  void profitAndSymbols_EndAtLastFlowPoint() {
    ownAccount(List.of(buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 9, 2))));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 9, 2), "0"), point(CLOSE_DATE, "27600")));
    given(marketDataPort.getOHLCPriceRange(eq("AAPL"), any(), any()))
      .willReturn(List.of(candle("AAPL", CLOSE_DATE, "120.00")));
    fxByDate(Map.of("2024-11-08", new BigDecimal("1380"), "2024-11-10", new BigDecimal("1400")));

    ProfitDetailResponse profit = service.profit(USER, "3", FlowPeriod.ALL);
    SymbolContributionResponse symbols = service.symbols(USER, "3", FlowPeriod.ALL);

    assertThat(profit.holdings().getFirst().closeDate()).isEqualTo(CLOSE_DATE);
    assertThat(profit.unrealizedKrw()).isEqualByComparingTo("27600");
    assertThat(symbols.totalKrw()).isEqualByComparingTo("27600");
  }

  @Test
  @DisplayName("기간 안 수익 흐름 점이 없으면 종목별 기여의 기간 끝은 오늘이다")
  void symbols_NoFlowPointInPeriodEndsToday() {
    ownAccount(List.of(buy(ACCOUNT, "AAPL", "10", "100.00", "0.00", LocalDate.of(2024, 9, 2))));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 9, 30), "13000")));
    given(marketDataPort.getOHLCPriceRange("AAPL", "2024-09-26", "2024-11-10"))
      .willReturn(List.of(candle("AAPL", LocalDate.of(2024, 9, 30), "110.00")));
    fx(Map.of("2024-10-10", new BigDecimal("1300"), "2024-11-10", new BigDecimal("1400")));

    SymbolContributionResponse response = service.symbols(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.symbols().getFirst().unrealizedKrw()).isEqualByComparingTo("10000");
    assertThat(response.totalKrw()).isEqualByComparingTo("10000");
  }

  @Test
  @DisplayName("배당은 배당락일이 기간 안인 배당만 배당락일 환율로 바꾼다")
  void dividends_OneAccountInPeriod() {
    ownAccount(List.of(buy(ACCOUNT, "KO", "10", "60.00", "0.00", LocalDate.of(2024, 9, 2))),
      payout("KO", LocalDate.of(2024, 10, 10), "1.00"), payout("KO", LocalDate.of(2024, 10, 15), "2.00"),
      payout("AAPL", LocalDate.of(2024, 11, 1), "0.50"));
    fx(Map.of("2024-10-15", new BigDecimal("1350"), "2024-11-01", new BigDecimal("1400")));

    DividendStatsResponse response = service.dividends(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.netKrw()).isEqualByComparingTo("3400");
    assertThat(response.netUsd()).isEqualByComparingTo("2.50");
    assertThat(response.payoutCount()).isEqualTo(2);
    assertThat(response.payouts()).extracting(Payout::exDate)
      .containsExactly(LocalDate.of(2024, 11, 1), LocalDate.of(2024, 10, 15));
    assertThat(response.payouts()).extracting(Payout::netKrw)
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("700"), new BigDecimal("2700"));
    assertThat(response.symbols()).extracting(SymbolDividend::symbol).containsExactly("KO", "AAPL");
    verifyNoInteractions(profitFlowService, accountPort);
  }

  @Test
  @DisplayName("전체 계좌 배당은 계좌마다 배당 줄을 두고 종목 합은 계좌를 합친다")
  void dividends_AllAccounts() {
    LocalDate exDate = LocalDate.of(2024, 10, 15);
    given(tradeRepository.findByUserId(USER)).willReturn(List.of(
      buy(ACCOUNT, "KO", "10", "60.00", "0.00", LocalDate.of(2024, 9, 2)),
      buy(4L, "KO", "5", "60.00", "0.00", LocalDate.of(2024, 9, 3))));
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of(
      payout(4L, "KO", exDate, "1.00"), payout("KO", exDate, "2.00")));
    fx(Map.of("2024-10-15", new BigDecimal("1350")));

    DividendStatsResponse response = service.dividends(USER, "all", FlowPeriod.ALL);

    assertThat(response.payouts()).extracting(Payout::accountId).containsExactly(ACCOUNT, 4L);
    assertThat(response.symbols()).hasSize(1);
    assertThat(response.symbols().getFirst().netUsd()).isEqualByComparingTo("3.00");
    assertThat(response.symbols().getFirst().payoutCount()).isEqualTo(2);
    assertThat(response.netKrw()).isEqualByComparingTo("4050");
    verify(tradeRepository, never()).findFirstByAccountIdOrderByIdAsc(any());
  }

  @Test
  @DisplayName("환율 효과는 조회한 계좌의 환전 기록만 오늘과 기간 시작 전날 환율로 내고 기간 안 환전 날짜의 시장 환율도 함께 받으며 체결이 없는 계좌도 낸다")
  void fx_OneAccountWithDayBeforePeriod() {
    given(tradeRepository.findFirstByAccountIdOrderByIdAsc(ACCOUNT)).willReturn(Optional.empty());
    given(accountPort.getExchangeRecords(USER)).willReturn(List.of(
      krwToUsd(ACCOUNT, LocalDate.of(2024, 9, 2), "1000.00", "1300"),
      krwToUsd(4L, LocalDate.of(2024, 10, 20), "500.00", "1350"),
      krwToUsd(ACCOUNT, LocalDate.of(2024, 10, 20), "1000.00", "1350")));
    fx(Map.of("2024-10-10", new BigDecimal("1340"), "2024-10-20", new BigDecimal("1352.4"),
      "2024-11-10", new BigDecimal("1385.2")));

    FxStatsResponse response = service.fx(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.fxEffectKrw()).isEqualByComparingTo("80400");
    assertThat(response.heldUsd()).isEqualByComparingTo("2000.00");
    assertThat(response.averageRate()).isEqualByComparingTo("1325.00");
    assertThat(response.currentRate()).isEqualByComparingTo("1385.20");
    assertThat(response.exchanges()).extracting(Exchange::accountId).containsExactly(ACCOUNT);
    assertThat(response.exchanges().getFirst().effectKrw()).isEqualByComparingTo("35200");
    assertThat(response.exchanges().getFirst().marketRate()).isEqualByComparingTo("1352.40");
    verify(tradeRepository, never()).findByUserIdAndAccountId(any(), any());
    verifyNoInteractions(dividendPayoutRepository, profitFlowService);
  }

  @Test
  @DisplayName("전체 계좌 · 전체 기간 환율 효과는 모든 계좌의 환전 기록을 오늘 환율로 내고 환전 날짜마다 시장 환율을 함께 낸다")
  void fx_AllAccountsAllPeriod() {
    given(accountPort.getExchangeRecords(USER)).willReturn(List.of(
      krwToUsd(ACCOUNT, LocalDate.of(2024, 9, 2), "1000.00", "1300"),
      usdToKrw(4L, LocalDate.of(2024, 11, 1), "300.00", "1380")));
    fx(Map.of("2024-09-02", new BigDecimal("1310"), "2024-11-01", new BigDecimal("1382"),
      "2024-11-10", new BigDecimal("1385.2")));

    FxStatsResponse response = service.fx(USER, "all", FlowPeriod.ALL);

    assertThat(response.fxEffectKrw()).isEqualByComparingTo("83640");
    assertThat(response.exchangeCount()).isEqualTo(2);
    assertThat(response.krwToUsdKrw()).isEqualByComparingTo("1300000");
    assertThat(response.usdToKrwUsd()).isEqualByComparingTo("300.00");
    assertThat(response.exchanges()).extracting(Exchange::marketRate)
      .containsExactly(new BigDecimal("1382.00"), new BigDecimal("1310.00"));
    verifyNoInteractions(tradeRepository);
  }

  @Test
  @DisplayName("환전 기록이 없으면 효과 0 · 빈 목록이고 지금 환율만 낸다")
  void fx_NoExchanges() {
    given(accountPort.getExchangeRecords(USER)).willReturn(List.of());
    fx(Map.of("2024-11-10", new BigDecimal("1385.2")));

    FxStatsResponse response = service.fx(USER, "all", FlowPeriod.ONE_YEAR);

    assertThat(response.fxEffectKrw()).isEqualByComparingTo("0");
    assertThat(response.heldUsd()).isEqualByComparingTo("0");
    assertThat(response.averageRate()).isNull();
    assertThat(response.currentRate()).isEqualByComparingTo("1385.20");
    assertThat(response.exchanges()).isEmpty();
  }

  @Test
  @DisplayName("환전 기록을 못 받으면 사용자 서비스 오류로 예외가 나고 시세는 부르지 않는다")
  void fx_UserServiceError() {
    given(accountPort.getExchangeRecords(USER))
      .willThrow(new TradeException(TradeResponse.USER_SERVICE_ERROR));

    assertThatThrownBy(() -> service.fx(USER, "all", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.USER_SERVICE_ERROR.name());
    verifyNoInteractions(marketDataPort);
  }

  @Test
  @DisplayName("환율 효과도 계좌 값이 숫자 · all 이 아니면 잘못된 계좌로 예외가 나고 사용자 서비스는 부르지 않는다")
  void fx_InvalidAccount_NoUserCall() {
    assertThatThrownBy(() -> service.fx(USER, "abc", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.INVALID_ACCOUNT_ID.name());
    verifyNoInteractions(accountPort, tradeRepository);
  }

  @Test
  @DisplayName("거래 패턴은 조회한 계좌의 기간 안 완료 체결로 세고 보유 기간은 기간 앞 매수부터 짝지으며 시세 · 환율은 부르지 않는다")
  void habits_OneAccount() {
    ownAccount(List.of(
        buy(ACCOUNT, "AAPL", "10", "100.00", "0.00", LocalDate.of(2024, 9, 2)),
        buy(ACCOUNT, "AAPL", "5", "110.00", "1.00", LocalDate.of(2024, 10, 14)),
        sell(ACCOUNT, "AAPL", "12", "120.00", "1.00", LocalDate.of(2024, 10, 21)),
        trade(ACCOUNT, TradeType.SELL, "AAPL", "1", "130.00", "0.00", LocalDate.of(2024, 11, 5),
          TradeStatus.PENDING),
        sell(ACCOUNT, "AAPL", "3", "100.00", "0.00", CLOSE_DATE)),
      payout("AAPL", LocalDate.of(2024, 10, 15), "2.00"));

    TradingHabitsResponse response = service.habits(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.buyCount()).isEqualTo(1);
    assertThat(response.sellCount()).isEqualTo(2);
    assertThat(response.tradingDays()).isEqualTo(3);
    assertThat(response.averageHoldingDays()).isEqualByComparingTo("38.6");
    assertThat(response.winCount()).isEqualTo(1);
    assertThat(response.lossCount()).isEqualTo(1);
    assertThat(response.winRatePercent()).isEqualByComparingTo("50.00");
    assertThat(response.weekdays()).extracting(WeekdayTrades::count).containsExactly(2, 0, 0, 0, 1, 0, 0);
    assertThat(response.topSymbols()).hasSize(1);
    SymbolTrades aapl = response.topSymbols().getFirst();
    assertThat(aapl.symbol()).isEqualTo("AAPL");
    assertThat(aapl.tradeCount()).isEqualTo(3);
    assertThat(aapl.buyCount()).isEqualTo(1);
    assertThat(aapl.sellCount()).isEqualTo(2);
    assertThat(aapl.amountUsd()).isEqualByComparingTo("2290.00");
    verifyNoInteractions(marketDataPort, profitFlowService, accountPort);
  }

  @Test
  @DisplayName("전체 계좌 거래 패턴은 보유 기간을 계좌마다 짝짓고 거래한 날과 많이 거래한 종목은 계좌를 합친다")
  void habits_AllAccounts() {
    LocalDate sameDay = LocalDate.of(2024, 10, 21);
    given(tradeRepository.findByUserId(USER)).willReturn(List.of(
      buy(ACCOUNT, "MSFT", "1", "50.00", "0.00", sameDay),
      sell(4L, "AAPL", "1", "110.00", "0.00", sameDay),
      buy(4L, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 10, 14)),
      buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 9, 2))));
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of());

    TradingHabitsResponse response = service.habits(USER, "all", FlowPeriod.ALL);

    assertThat(response.buyCount()).isEqualTo(3);
    assertThat(response.sellCount()).isEqualTo(1);
    assertThat(response.tradingDays()).isEqualTo(3);
    assertThat(response.averageHoldingDays()).isEqualByComparingTo("7.0");
    assertThat(response.winRatePercent()).isEqualByComparingTo("100.00");
    assertThat(response.topSymbols()).extracting(SymbolTrades::symbol).containsExactly("AAPL", "MSFT");
    assertThat(response.topSymbols().getFirst().tradeCount()).isEqualTo(3);
    assertThat(response.topSymbols().getFirst().amountUsd()).isEqualByComparingTo("310.00");
    verify(tradeRepository, never()).findFirstByAccountIdOrderByIdAsc(any());
  }

  @Test
  @DisplayName("시장 비교는 계좌 수익 흐름의 기간 점 날짜마다 SPY 수익을 내고 SPY 종가는 첫 체결일 앞 14일부터, 환율은 기간 점과 그 앞 마지막 점 날짜로 받는다")
  void market_OneAccount() {
    LocalDate laborDay = LocalDate.of(2024, 9, 2);
    ownAccount(List.of(
      buy(ACCOUNT, "AAPL", "10", "100.00", "0.00", laborDay),
      trade(ACCOUNT, TradeType.BUY, "AAPL", "1", "130.00", "0.00", LocalDate.of(2024, 8, 1), TradeStatus.CANCELLED)));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(laborDay, "0"), point(LocalDate.of(2024, 10, 9), "500"), point(LocalDate.of(2024, 10, 11), "800"),
      point(CLOSE_DATE, "900")));
    given(marketDataPort.getOHLCPriceRange("SPY", "2024-08-19", "2024-11-10")).willReturn(List.of(
      candle("SPY", LocalDate.of(2024, 8, 30), "500.00"), candle("SPY", LocalDate.of(2024, 10, 11), "550.00"),
      candle("SPY", CLOSE_DATE, "600.00")));
    fx(Map.of("2024-10-09", new BigDecimal("1300"), "2024-10-11", new BigDecimal("1350"),
      "2024-11-08", new BigDecimal("1400")));

    MarketComparisonResponse response = service.market(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.symbol()).isEqualTo("SPY");
    assertThat(response.points()).extracting(MarketPoint::date)
      .containsExactly(LocalDate.of(2024, 10, 11), CLOSE_DATE);
    assertThat(response.points()).extracting(MarketPoint::profitKrw)
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("135000"), new BigDecimal("280000"));
    assertThat(response.currentProfitKrw()).isEqualByComparingTo("280000");
    verify(profitFlowService).points(eq(USER),
      argThat(activities -> activities.size() == 1 && activities.getFirst().accountId() == ACCOUNT
        && activities.getFirst().trades().size() == 2),
      eq(TODAY));
  }

  @Test
  @DisplayName("전체 계좌 시장 비교는 계좌마다 셈한 SPY 수익을 날짜마다 더하고 SPY 종가는 한 번만 받는다")
  void market_AllAccounts() {
    LocalDate first = LocalDate.of(2024, 9, 2);
    LocalDate second = LocalDate.of(2024, 9, 3);
    given(tradeRepository.findByUserId(USER)).willReturn(List.of(
      buy(4L, "MSFT", "2", "50.00", "0.00", second),
      buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", first)));
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of());
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willAnswer(invocation -> {
      List<AccountActivity> activities = invocation.getArgument(1);
      return activities.getFirst().accountId() == ACCOUNT
        ? List.of(point(first, "0"), point(CLOSE_DATE, "100"))
        : List.of(point(second, "0"), point(CLOSE_DATE, "200"));
    });
    given(marketDataPort.getOHLCPriceRange("SPY", "2024-08-19", "2024-11-10")).willReturn(List.of(
      candle("SPY", first, "100.00"), candle("SPY", second, "125.00"), candle("SPY", CLOSE_DATE, "130.00")));
    fx(Map.of("2024-09-02", new BigDecimal("1300"), "2024-09-03", new BigDecimal("1310"),
      "2024-11-08", new BigDecimal("1400")));

    MarketComparisonResponse response = service.market(USER, "all", FlowPeriod.ALL);

    assertThat(response.points()).extracting(MarketPoint::date).containsExactly(first, second, CLOSE_DATE);
    assertThat(response.points()).extracting(MarketPoint::profitKrw)
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("0"), new BigDecimal("0"), new BigDecimal("47600"));
    assertThat(response.currentProfitKrw()).isEqualByComparingTo("47600");
    verify(profitFlowService, times(2)).points(eq(USER), argThat(activities -> activities.size() == 1), eq(TODAY));
    verify(marketDataPort, times(1)).getOHLCPriceRange(eq("SPY"), any(), any());
    verify(tradeRepository, never()).findFirstByAccountIdOrderByIdAsc(any());
  }

  @Test
  @DisplayName("SPY 종가를 못 받거나 첫 체결일 이하 SPY 종가가 없으면 빈 점 · 0 이고 환율은 부르지 않는다")
  void market_NoSpyCloses() {
    ownAccount(List.of(buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 9, 2))));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 9, 2), "0"), point(CLOSE_DATE, "100")));
    given(marketDataPort.getOHLCPriceRange("SPY", "2024-08-19", "2024-11-10"))
      .willThrow(new TradeException(TradeResponse.MARKET_DATA_SERVICE_ERROR))
      .willReturn(List.of(candle("SPY", CLOSE_DATE, "600.00")));

    MarketComparisonResponse failed = service.market(USER, "3", FlowPeriod.ALL);
    MarketComparisonResponse late = service.market(USER, "3", FlowPeriod.ALL);

    assertThat(failed).isEqualTo(new MarketComparisonResponse("SPY", List.of(), BigDecimal.ZERO));
    assertThat(late).isEqualTo(new MarketComparisonResponse("SPY", List.of(), BigDecimal.ZERO));
    verify(marketDataPort, never()).getBulkFxRates(anyList());
  }

  @Test
  @DisplayName("기간 안 수익 흐름 점이 없으면 시장 비교는 빈 점 · 0 이고 시세는 부르지 않는다")
  void market_NoPointsInPeriod() {
    ownAccount(List.of(buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 9, 2))));
    given(profitFlowService.points(eq(USER), anyList(), eq(TODAY))).willReturn(List.of(
      point(LocalDate.of(2024, 9, 2), "0"), point(LocalDate.of(2024, 9, 30), "100")));

    MarketComparisonResponse response = service.market(USER, "3", FlowPeriod.ONE_MONTH);

    assertThat(response.points()).isEmpty();
    assertThat(response.currentProfitKrw()).isEqualByComparingTo("0");
    verifyNoInteractions(marketDataPort);
  }

  @Test
  @DisplayName("체결이 없는 계좌는 빈 목록 · 합 0 · 수 0 이고 시세는 부르지 않는다")
  void emptyAccount_NoMarketCalls() {
    given(tradeRepository.findFirstByAccountIdOrderByIdAsc(ACCOUNT)).willReturn(Optional.empty());
    given(tradeRepository.findByUserIdAndAccountId(USER, ACCOUNT)).willReturn(List.of());
    given(dividendPayoutRepository.findByUserId(USER)).willReturn(List.of());

    ProfitDetailResponse profit = service.profit(USER, "3", FlowPeriod.THREE_MONTHS);
    SymbolContributionResponse symbols = service.symbols(USER, "3", FlowPeriod.ONE_YEAR);
    DividendStatsResponse dividends = service.dividends(USER, "3", FlowPeriod.ALL);
    TradingHabitsResponse habits = service.habits(USER, "3", FlowPeriod.ONE_MONTH);
    MarketComparisonResponse market = service.market(USER, "3", FlowPeriod.ALL);

    assertThat(profit.monthly()).isEmpty();
    assertThat(profit.sales()).isEmpty();
    assertThat(profit.holdings()).isEmpty();
    assertThat(profit.realizedKrw()).isEqualByComparingTo("0");
    assertThat(profit.unrealizedKrw()).isEqualByComparingTo("0");
    assertThat(symbols.symbols()).isEmpty();
    assertThat(symbols.totalKrw()).isEqualByComparingTo("0");
    assertThat(dividends.payouts()).isEmpty();
    assertThat(dividends.netKrw()).isEqualByComparingTo("0");
    assertThat(habits.buyCount()).isZero();
    assertThat(habits.sellCount()).isZero();
    assertThat(habits.tradingDays()).isZero();
    assertThat(habits.averageHoldingDays()).isNull();
    assertThat(habits.winRatePercent()).isNull();
    assertThat(habits.weekdays()).extracting(WeekdayTrades::count).containsExactly(0, 0, 0, 0, 0, 0, 0);
    assertThat(habits.topSymbols()).isEmpty();
    assertThat(market.points()).isEmpty();
    assertThat(market.currentProfitKrw()).isEqualByComparingTo("0");
    verifyNoInteractions(marketDataPort);
  }

  @Test
  @DisplayName("체결 테이블의 계좌 주인이 다르면 계좌 접근 거부로 예외가 나고 수익 흐름 · 시세 · 사용자 서비스는 부르지 않는다")
  void otherUsersAccount_AccessDenied() {
    Trade others = buy(ACCOUNT, "AAPL", "1", "100.00", "0.00", LocalDate.of(2024, 9, 2));
    ReflectionTestUtils.setField(others, "userId", "user-2");
    given(tradeRepository.findFirstByAccountIdOrderByIdAsc(ACCOUNT)).willReturn(Optional.of(others));

    assertThatThrownBy(() -> service.profit(USER, "3", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.ACCOUNT_ACCESS_DENIED.name());
    assertThatThrownBy(() -> service.symbols(USER, "3", FlowPeriod.ALL))
      .isInstanceOf(TradeException.class)
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.ACCOUNT_ACCESS_DENIED.name());
    assertThatThrownBy(() -> service.dividends(USER, "3", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.ACCOUNT_ACCESS_DENIED.name());
    assertThatThrownBy(() -> service.habits(USER, "3", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.ACCOUNT_ACCESS_DENIED.name());
    assertThatThrownBy(() -> service.fx(USER, "3", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.ACCOUNT_ACCESS_DENIED.name());
    assertThatThrownBy(() -> service.market(USER, "3", FlowPeriod.ALL))
      .hasFieldOrPropertyWithValue("errorCode", TradeResponse.ACCOUNT_ACCESS_DENIED.name());
    verifyNoInteractions(profitFlowService, marketDataPort, accountPort);
  }
}
