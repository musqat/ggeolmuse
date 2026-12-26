package com.muscat.trade.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.config.TradeProperties;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.market.TradeQuote;
import com.muscat.trade.domain.dto.request.TradingCapacityRequestDto;
import com.muscat.trade.domain.dto.response.TradingCapacityResponseDto;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.MarketDataService;
import com.muscat.trade.domain.service.support.TradeAccountSupport;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("거래 가능 수량")
class TradingCapacityServiceImplTest {

  private static final String TEST_USER_ID = "test-user-uuid";
  private static final Long TEST_ACCOUNT_ID = 1L;
  private static final String TEST_SYMBOL = "AAPL";
  private static final BigDecimal TEST_PRICE = new BigDecimal("150.00");
  private static final LocalDate TEST_TRADE_DATE = LocalDate.of(2024, 1, 15);

  @Mock
  private TradeRepository tradeRepository;
  @Mock
  private HoldingsRepository holdingsRepository;
  @Mock
  private MarketDataService marketDataService;
  @Mock
  private TradeAccountSupport tradeAccountSupport;
  @Spy
  private TradeProperties tradeProperties = new TradeProperties();

  @InjectMocks
  private TradingCapacityServiceImpl tradingCapacityService;

  private final AccountBalanceDto testAccountBalance = AccountBalanceDto.builder()
    .balanceUsd(new BigDecimal("10000.00"))
    .commissionRate(new BigDecimal("0.001"))
    .build();

  @BeforeEach
  void setUp() {
    // 거래일 확정은 받은 날짜 그대로(거래일 테스트는 따로 정함)
    lenient().when(marketDataService.quoteOn(any(), any()))
      .thenAnswer(invocation -> new TradeQuote(invocation.getArgument(0), invocation.getArgument(1), null));
  }

  @Test
  @DisplayName("매수 가능 수량이 정확히 계산된다")
  void calculateBuyingCapacity_Success() {
    // given
    TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
      .accountId(String.valueOf(TEST_ACCOUNT_ID))
      .symbol(TEST_SYMBOL)
      .tradeDate(TEST_TRADE_DATE)
      .build();

    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(testAccountBalance);
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(TEST_PRICE);

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, request);

    // then
    assertThat(result).isNotNull();
    assertThat(result.symbol()).isEqualTo(TEST_SYMBOL);
    assertThat(result.currentPrice()).isEqualByComparingTo(TEST_PRICE);
    assertThat(result.availableBalance()).isEqualByComparingTo(
      testAccountBalance.getBalanceUsd());

    // 66주는 9,900 + 수수료 9.90 = 9,909.90, 67주는 가격만 10,050
    assertThat(result.maxShares()).isEqualByComparingTo("66");
    assertThat(result.totalValue()).isEqualByComparingTo("9909.90");
  }

  @Test
  @DisplayName("체결가가 0 이면 나누지 않고 매수 가능 수량 0 을 준다")
  void calculateBuyingCapacity_ZeroPrice_ZeroShares() {
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("100.00", null, "0"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(BigDecimal.ZERO);

    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(null, null));

    assertThat(result.maxShares()).isEqualByComparingTo("0");
    assertThat(result.totalValue()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("슬리피지를 더한 체결가와 수수료까지 넣어 센다")
  void calculateBuyingCapacity_SlippageAndFee_CountsTradeTotal() {
    // given
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("90.00", "0.001", "0.0025"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("8.97"));

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(null, null));

    // then
    // 체결가 8.97 × 1.001 = 8.97897, 10주는 89.79 + 수수료 0.22 = 90.01 로 잔액 초과
    assertThat(result.currentPrice()).isEqualByComparingTo("8.97");
    assertThat(result.maxShares()).isEqualByComparingTo("9");
    assertThat(result.totalValue()).isEqualByComparingTo("81.01");
  }

  @Test
  @DisplayName("가격 유형을 고르면 그 가격으로 센다")
  void calculateBuyingCapacity_PriceType_UsesThatPrice() {
    // given
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("100.00", null, "0"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.HIGH, null)).willReturn(new BigDecimal("10.00"));

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(PriceType.HIGH, null));

    // then
    assertThat(result.currentPrice()).isEqualByComparingTo("10.00");
    assertThat(result.maxShares()).isEqualByComparingTo("10");
  }

  @Test
  @DisplayName("지정가는 슬리피지 없이 입력한 가격으로 센다")
  void calculateBuyingCapacity_Manual_SkipsSlippage() {
    // given
    BigDecimal manualPrice = new BigDecimal("9.00");
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("90.00", "0.001", "0"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.MANUAL, manualPrice)).willReturn(manualPrice);

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(PriceType.MANUAL, manualPrice));

    // then
    // 슬리피지가 더해졌으면 9.009 라 9주
    assertThat(result.maxShares()).isEqualByComparingTo("10");
  }

  @Test
  @DisplayName("수수료 반올림까지 체결 때와 같게 센다")
  void calculateBuyingCapacity_FeeRounding_MatchesTradeTotal() {
    // given
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("100.35", null, "0.0025"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("10.01"));

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(null, null));

    // then
    // 10주는 100.10 + 수수료 0.25025 → 0.25 = 100.35 로 잔액과 같음
    assertThat(result.maxShares()).isEqualByComparingTo("10");
    assertThat(result.totalValue()).isEqualByComparingTo("100.35");
  }

  @Test
  @DisplayName("잔액이 한 주 값보다 적으면 0주")
  void calculateBuyingCapacity_NotEnoughForOneShare_ReturnsZero() {
    // given
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("5.00", null, "0.0025"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("8.97"));

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(null, null));

    // then
    assertThat(result.maxShares()).isEqualByComparingTo("0");
  }

  private TradingCapacityRequestDto capacityRequest(PriceType priceType,
                                                    BigDecimal manualPrice) {
    return TradingCapacityRequestDto.builder()
      .accountId(String.valueOf(TEST_ACCOUNT_ID))
      .symbol(TEST_SYMBOL)
      .tradeDate(TEST_TRADE_DATE)
      .priceType(priceType)
      .manualPrice(manualPrice)
      .build();
  }

  private AccountBalanceDto balance(String balanceUsd, String slippageRate, String feeRate) {
    return AccountBalanceDto.builder()
      .balanceUsd(new BigDecimal(balanceUsd))
      .commissionRate(new BigDecimal(feeRate))
      .slippageRate(slippageRate == null ? null : new BigDecimal(slippageRate))
      .build();
  }

  @Test
  @DisplayName("매도 가능 수량이 정확히 계산된다")
  void calculateSellingCapacity_Success() {
    // given
    BigDecimal currentHoldings = new BigDecimal("50");
    BigDecimal sellableQuantity = new BigDecimal("40");

    TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
      .accountId(String.valueOf(TEST_ACCOUNT_ID))
      .symbol(TEST_SYMBOL)
      .tradeDate(TEST_TRADE_DATE)
      .build();

    Holdings holdings = Holdings.builder()
      .totalQuantity(currentHoldings)
      .build();

    given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
      TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
      .willReturn(Optional.of(holdings));
    given(tradeRepository.calculateSellableQuantity(
      TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
      .willReturn(sellableQuantity);
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(testAccountBalance);
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(TEST_PRICE);

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateSellingCapacity(
      TEST_USER_ID, request);

    // then
    assertThat(result).isNotNull();
    assertThat(result.symbol()).isEqualTo(TEST_SYMBOL);
    assertThat(result.currentHoldings()).isEqualByComparingTo(currentHoldings);
    assertThat(result.maxSellableShares()).isEqualByComparingTo(sellableQuantity);
    assertThat(result.currentPrice()).isEqualByComparingTo(TEST_PRICE);
    // 40주 × 150 = 6,000 에서 수수료 6.00 을 뺌
    assertThat(result.totalValue()).isEqualByComparingTo("5994.00");
  }

  @Test
  @DisplayName("매도 가능 금액은 슬리피지로 싸진 체결가에서 수수료를 빼고 센다")
  void calculateSellingCapacity_SlippageAndFee_CountsProceeds() {
    // given
    stubSellable("10");
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("0.00", "0.001", "0.0025"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("100.00"));

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateSellingCapacity(
      TEST_USER_ID, capacityRequest(null, null));

    // then
    // 체결가 100 × 0.999 = 99.90. 10주는 999.00 에서 수수료 2.4975 → 2.50 을 빼 996.50
    assertThat(result.currentPrice()).isEqualByComparingTo("100.00");
    assertThat(result.totalValue()).isEqualByComparingTo("996.50");
  }

  @Test
  @DisplayName("매도 가능 금액도 가격 유형을 고르면 그 가격으로 센다")
  void calculateSellingCapacity_PriceType_UsesThatPrice() {
    // given
    stubSellable("10");
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("0.00", null, "0"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.HIGH, null)).willReturn(new BigDecimal("10.00"));

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateSellingCapacity(
      TEST_USER_ID, capacityRequest(PriceType.HIGH, null));

    // then
    assertThat(result.currentPrice()).isEqualByComparingTo("10.00");
    assertThat(result.totalValue()).isEqualByComparingTo("100.00");
  }

  @Test
  @DisplayName("지정가 매도는 슬리피지 없이 입력한 가격으로 센다")
  void calculateSellingCapacity_Manual_SkipsSlippage() {
    // given
    BigDecimal manualPrice = new BigDecimal("9.00");
    stubSellable("10");
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(balance("0.00", "0.001", "0"));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.MANUAL, manualPrice)).willReturn(manualPrice);

    // when
    TradingCapacityResponseDto result = tradingCapacityService.calculateSellingCapacity(
      TEST_USER_ID, capacityRequest(PriceType.MANUAL, manualPrice));

    // then
    // 슬리피지가 더해졌으면 8.99 라 89.90
    assertThat(result.totalValue()).isEqualByComparingTo("90.00");
  }

  @Test
  @DisplayName("매도 가능 수량도 계좌가 없거나 남의 계좌면 계좌 오류를 그대로 돌려준다")
  void calculateSellingCapacity_AccountNotFound_KeepsError() {
    // given
    TradeException notFound = new TradeException(TradeResponse.ACCOUNT_NOT_FOUND);
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willThrow(notFound);

    // when & then
    assertThatThrownBy(() -> tradingCapacityService.calculateSellingCapacity(
      TEST_USER_ID, capacityRequest(null, null))).isSameAs(notFound);
  }

  // 보유 · 매도 가능 수량을 같은 값으로
  private void stubSellable(String quantity) {
    given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
      TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
      .willReturn(Optional.of(Holdings.builder().totalQuantity(new BigDecimal(quantity)).build()));
    given(tradeRepository.calculateSellableQuantity(
      TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
      .willReturn(new BigDecimal(quantity));
  }

  @Test
  @DisplayName("그 날짜 가격이 없으면 가격 없음 오류를 그대로 돌려준다")
  void calculateBuyingCapacity_PriceUnavailable_KeepsError() {
    // given
    TradeException unavailable = new TradeException(TradeResponse.PRICE_DATA_UNAVAILABLE);
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(testAccountBalance);
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willThrow(unavailable);

    // when & then
    assertThatThrownBy(() -> tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(null, null))).isSameAs(unavailable);
  }

  @Test
  @DisplayName("지정가가 그 날짜 가격 범위를 벗어나면 그 오류를 그대로 돌려준다")
  void calculateBuyingCapacity_ManualOutOfRange_KeepsError() {
    // given
    BigDecimal manualPrice = new BigDecimal("999.00");
    TradeException outOfRange = new TradeException(TradeResponse.MANUAL_PRICE_OUT_OF_RANGE);
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(testAccountBalance);
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.MANUAL, manualPrice)).willThrow(outOfRange);

    // when & then
    assertThatThrownBy(() -> tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(PriceType.MANUAL, manualPrice))).isSameAs(outOfRange);
  }

  @Test
  @DisplayName("계좌가 없거나 남의 계좌면 계좌 오류를 그대로 돌려준다")
  void calculateBuyingCapacity_AccountNotFound_KeepsError() {
    // given
    TradeException notFound = new TradeException(TradeResponse.ACCOUNT_NOT_FOUND);
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willThrow(notFound);

    // when & then
    assertThatThrownBy(() -> tradingCapacityService.calculateBuyingCapacity(
      TEST_USER_ID, capacityRequest(null, null))).isSameAs(notFound);
  }

  @Test
  @DisplayName("매도 가능 수량도 가격 없음 오류를 그대로 돌려준다")
  void calculateSellingCapacity_PriceUnavailable_KeepsError() {
    // given
    TradeException unavailable = new TradeException(TradeResponse.PRICE_DATA_UNAVAILABLE);
    stubSellable("10");
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
      .willReturn(testAccountBalance);
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willThrow(unavailable);

    // when & then
    assertThatThrownBy(() -> tradingCapacityService.calculateSellingCapacity(
      TEST_USER_ID, capacityRequest(null, null))).isSameAs(unavailable);
  }

  @Test
  @DisplayName("매도 가능 수량 계산 중 보유 조회가 실패하면 시장 데이터 오류로 바꾸지 않는다")
  void calculateSellingCapacity_HoldingsLookupFails_NotMarketDataError() {
    TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
      .accountId(String.valueOf(TEST_ACCOUNT_ID)).symbol(TEST_SYMBOL).tradeDate(TEST_TRADE_DATE).build();
    IllegalStateException dbDown = new IllegalStateException("db down");
    given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
      .willThrow(dbDown);

    assertThatThrownBy(() -> tradingCapacityService.calculateSellingCapacity(TEST_USER_ID, request))
      .isSameAs(dbDown);
  }

  @Test
  @DisplayName("매수 가능 수량은 확정한 거래일 가격으로 계산하고 그 날짜로 답한다")
  void capacityUsesResolvedDate() {
    TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
      .accountId(String.valueOf(TEST_ACCOUNT_ID))
      .symbol(TEST_SYMBOL)
      .tradeDate(LocalDate.of(2024, 1, 13))
      .build();
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
    given(marketDataService.quoteOn(TEST_SYMBOL, LocalDate.of(2024, 1, 13))).willReturn(new TradeQuote(TEST_SYMBOL, LocalDate.of(2024, 1, 12), null));
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, LocalDate.of(2024, 1, 12), null), PriceType.CLOSE, null))
      .willReturn(TEST_PRICE);

    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(TEST_USER_ID, request);

    assertThat(result.tradeDate()).isEqualTo(LocalDate.of(2024, 1, 12));
    assertThat(result.currentPrice()).isEqualByComparingTo(TEST_PRICE);
  }

  @Test
  @DisplayName("매수 가능 수량은 보유와 정산을 기다리는 매수를 더해도 보유량 칸을 넘지 않는다")
  void calculateBuyingCapacity_SubtractsHeldQuantity() {
    TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
      .accountId(String.valueOf(TEST_ACCOUNT_ID)).symbol(TEST_SYMBOL).tradeDate(TEST_TRADE_DATE).build();
    given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
    given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
      .willReturn(TEST_PRICE);
    given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
      .willReturn(Optional.of(Holdings.builder().totalQuantity(new BigDecimal("999999980.999999")).build()));
    given(tradeRepository.sumPendingBuyQuantity(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
      .willReturn(Optional.of(new BigDecimal("9")));

    assertThat(tradingCapacityService.calculateBuyingCapacity(TEST_USER_ID, request).maxShares()).isEqualByComparingTo("10");
  }
}
