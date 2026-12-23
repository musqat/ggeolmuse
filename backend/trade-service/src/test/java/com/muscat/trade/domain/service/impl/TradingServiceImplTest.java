package com.muscat.trade.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.never;
import static org.mockito.BDDMockito.verify;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.calls;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.exception.NotEnoughHoldingsException;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.common.logging.TradeLogger;
import com.muscat.trade.common.metrics.TradeMetrics;
import com.muscat.trade.config.TradeProperties;
import com.muscat.trade.domain.dto.OrderCommand;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.market.TradeQuote;
import com.muscat.trade.domain.dto.request.TradingCapacityRequestDto;
import com.muscat.trade.domain.dto.response.TradeResponseDto;
import com.muscat.trade.domain.dto.response.TradingCapacityResponseDto;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.entity.IdempotencyRecord;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.event.TradeSavedEvent;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.MarketDataService;
import com.muscat.trade.domain.service.support.IdempotencyGuard;
import com.muscat.trade.domain.service.support.TradeAccountSupport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@DisplayName("TradingService 단위 테스트")
class TradingServiceImplTest {

  @Mock
  private TradeRepository tradeRepository;
  @Mock
  private HoldingsRepository holdingsRepository;
  @Mock
  private MarketDataService marketDataService;
  @Mock
  private TradeLogger tradeLogger;
  @Mock
  private TradeProperties tradeProperties;
  @Mock
  private TradeAccountSupport tradeAccountSupport;
  @Mock
  private ApplicationEventPublisher eventPublisher;
  @Mock
  private TradeMetrics tradeMetrics;
  @Mock
  private IdempotencyGuard idempotencyGuard;
  @Spy
  private TransactionTemplate transactionTemplate =
    new TransactionTemplate(org.mockito.Mockito.mock(PlatformTransactionManager.class));

  @Spy
  private Clock clock = Clock.systemDefaultZone();

  @InjectMocks
  private TradingServiceImpl tradingService;

  private static final String TEST_USER_ID = "test-user-uuid";
  private static final Long TEST_ACCOUNT_ID = 1L;
  private static final String TEST_SYMBOL = "AAPL";
  private static final BigDecimal TEST_QUANTITY = new BigDecimal("10");
  private static final BigDecimal TEST_PRICE = new BigDecimal("150.00");
  private static final LocalDate TEST_TRADE_DATE = LocalDate.of(2024, 1, 15);

  private AccountBalanceDto testAccountBalance;
  private TradeProperties.Calculation calculationProps;

  @BeforeEach
  void setUp() {
    testAccountBalance = AccountBalanceDto.builder()
      .balanceUsd(new BigDecimal("10000.00"))
      .commissionRate(new BigDecimal("0.001"))
      .build();

    calculationProps = new TradeProperties.Calculation();
    calculationProps.setPricePrecision(2);

    // 거래일 확정은 받은 날짜 그대로(거래일 테스트는 따로 정함)
    lenient().when(marketDataService.quoteOn(any(), any())).thenAnswer(invocation -> new TradeQuote(invocation.getArgument(0), invocation.getArgument(1), null));
  }

  private void stubTradePropertiesForHoldingsUpdate() {
    given(tradeProperties.getCalculation()).willReturn(calculationProps);
  }

  @Nested
  @DisplayName("주식 매수 테스트")
  class BuyStockTests {

    @Test
    @DisplayName("매수는 대기로 저장하고 보유는 그대로 둔 채 체결 이벤트를 알린다")
    void buyStock_SavesPendingWithoutHoldings() {
      // given
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
      given(tradeRepository.save(any(Trade.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null));

      // then
      ArgumentCaptor<Trade> tradeCaptor = ArgumentCaptor.forClass(Trade.class);
      verify(tradeRepository).save(tradeCaptor.capture());
      assertThat(tradeCaptor.getValue().getStatus()).isEqualTo(TradeStatus.PENDING);
      assertThat(tradeCaptor.getValue().getTotalAmount()).isEqualByComparingTo("1501.50");
      assertThat(result.status()).isEqualTo(TradeStatus.PENDING);
      assertThat(result.quantity()).isEqualByComparingTo(TEST_QUANTITY);

      verify(holdingsRepository, never()).findByUserIdAndAccountIdAndSymbolWithLock(any(), any(), any());
      verify(holdingsRepository, never()).save(any(Holdings.class));
      verify(eventPublisher).publishEvent(any(TradeSavedEvent.class));
      verify(tradeMetrics, never()).recordCompleted(any(), any());
    }

    @Test
    @DisplayName("매수는 계좌 슬리피지율만큼 비싸게 체결된다")
    void buyStock_WithSlippage_RaisesTradePrice() {
      // given
      stubTradePropertiesForHoldingsUpdate();
      testAccountBalance = AccountBalanceDto.builder()
        .balanceUsd(new BigDecimal("10000.00"))
        .commissionRate(new BigDecimal("0.001"))
        .slippageRate(new BigDecimal("0.001"))
        .build();
      BigDecimal expectedPrice = new BigDecimal("150.15"); // 150.00 × 1.001
      BigDecimal fee = new BigDecimal("1.50");

      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(fee);
      given(tradeRepository.save(any(Trade.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null));

      // then
      ArgumentCaptor<Trade> tradeCaptor = ArgumentCaptor.forClass(Trade.class);
      verify(tradeRepository).save(tradeCaptor.capture());
      assertThat(tradeCaptor.getValue().getPrice()).isEqualByComparingTo(expectedPrice);

      // 수수료도 조정된 체결가 기준
      ArgumentCaptor<BigDecimal> amountCaptor = ArgumentCaptor.forClass(BigDecimal.class);
      verify(tradeAccountSupport).calculateFee(eq(testAccountBalance), amountCaptor.capture());
      assertThat(amountCaptor.getValue()).isEqualByComparingTo("1501.50"); // 10 × 150.15
    }

    @Test
    @DisplayName("직접 입력 가격에는 슬리피지를 반영하지 않고 가격 유형을 체결에 남긴다")
    void buyStock_ManualPrice_KeepsInputPrice() {
      // given
      BigDecimal manualPrice = new BigDecimal("100.00");
      testAccountBalance = AccountBalanceDto.builder()
        .balanceUsd(new BigDecimal("10000.00"))
        .commissionRate(new BigDecimal("0.001"))
        .slippageRate(new BigDecimal("0.001"))
        .build();

      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.MANUAL, manualPrice))
        .willReturn(manualPrice);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.00"));
      given(tradeRepository.save(any(Trade.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.MANUAL, manualPrice, TradeType.BUY, null));

      // then
      ArgumentCaptor<Trade> tradeCaptor = ArgumentCaptor.forClass(Trade.class);
      verify(tradeRepository).save(tradeCaptor.capture());
      assertThat(tradeCaptor.getValue().getPrice()).isEqualByComparingTo(manualPrice);
      assertThat(tradeCaptor.getValue().getPriceType()).isEqualTo(PriceType.MANUAL);
    }

    @Test
    @DisplayName("수량 × 체결가가 센트 반올림으로 0 이면 주문 단계에서 TRADE_AMOUNT_TOO_SMALL")
    void buyStock_ZeroAmount_Rejected() {
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      lenient().when(tradeAccountSupport.calculateFee(any(), any())).thenReturn(BigDecimal.ZERO);

      // 0.000001주 × 150 달러 = 0.00015 → 0.00
      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL,
        new BigDecimal("0.000001"), TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null)))
        .isInstanceOf(TradeException.class)
        .extracting("code").isEqualTo(TradeResponse.TRADE_AMOUNT_TOO_SMALL);
      verify(tradeRepository, never()).save(any(Trade.class));
    }

    @Test
    @DisplayName("보유 수량에 더해 보유 칸 상한을 넘는 매수는 주문 단계에서 HOLDING_QUANTITY_EXCEEDED")
    void buyStock_OverHoldingLimit_Rejected() {
      Holdings held = Holdings.builder().userId(TEST_USER_ID).accountId(TEST_ACCOUNT_ID).symbol(TEST_SYMBOL)
        .totalQuantity(new BigDecimal("999999995")).avgPurchasePrice(new BigDecimal("0.01")).build();
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(new BigDecimal("0.01"));
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      lenient().when(tradeAccountSupport.calculateFee(any(), any())).thenReturn(BigDecimal.ZERO);
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(held));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL,
        new BigDecimal("5"), TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null)))
        .isInstanceOf(TradeException.class)
        .extracting("code").isEqualTo(TradeResponse.HOLDING_QUANTITY_EXCEEDED);
      verify(tradeRepository, never()).save(any(Trade.class));
    }

    @Test
    @DisplayName("잔액 부족 시 매수 실패")
    void buyStock_InsufficientBalance_ThrowsException() {
      // given
      BigDecimal tradeAmount = TEST_QUANTITY.multiply(TEST_PRICE);
      BigDecimal fee = new BigDecimal("1.50");
      BigDecimal totalAmount = tradeAmount.add(fee);

      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(fee);
      willThrow(new TradeException(TradeResponse.INSUFFICIENT_BALANCE))
        .given(tradeAccountSupport).validateBuyBalance(eq(TEST_USER_ID),
          eq(String.valueOf(TEST_ACCOUNT_ID)), any(BigDecimal.class), any());

      // when & then
      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null)))
        .isInstanceOf(TradeException.class)
        .hasMessageContaining("잔액");

      verify(tradeRepository, never()).save(any(Trade.class));
      verify(holdingsRepository, never()).save(any(Holdings.class));
      verify(eventPublisher, never()).publishEvent(any(Object.class));
    }
  }

  @Nested
  @DisplayName("지수 심볼 주문 테스트")
  class IndexSymbolTests {

    @Test
    @DisplayName("지수 심볼은 매수 · 매도 모두 시세 · 잔액 · 보유를 보기 전에 400 으로 막는다")
    void indexSymbol_Rejected() {
      assertIndexRejected(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, "^GSPC", TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null)));
      assertIndexRejected(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, "^NDX", TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null)));

      verifyNoInteractions(marketDataService, tradeAccountSupport, holdingsRepository, tradeRepository, eventPublisher);
    }

    private void assertIndexRejected(ThrowingCallable order) {
      assertThatThrownBy(order).isInstanceOfSatisfying(TradeException.class, e -> {
        assertThat(e.getCode()).isEqualTo(TradeResponse.INDEX_NOT_TRADABLE);
        assertThat(e.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
      });
    }
  }

  @Nested
  @DisplayName("주식 매도 테스트")
  class SellStockTests {

    @Test
    @DisplayName("락을 잡은 뒤 다른 매도가 보유를 가져갔으면 거래 처리 오류가 아니라 보유 부족으로 끝난다")
    void sellStock_HoldingsTakenUnderLock_InsufficientHoldings() {
      stubTradePropertiesForHoldingsUpdate();
      Holdings beforeLock = Holdings.builder().id(1L).userId(TEST_USER_ID).accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL).totalQuantity(new BigDecimal("20")).avgPurchasePrice(new BigDecimal("140.00"))
        .totalInvestedAmount(new BigDecimal("2800.00")).build();
      Holdings underLock = Holdings.builder().id(1L).userId(TEST_USER_ID).accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL).totalQuantity(new BigDecimal("1")).avgPurchasePrice(new BigDecimal("140.00"))
        .totalInvestedAmount(new BigDecimal("140.00")).build();

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(beforeLock));
      given(tradeRepository.calculateSellableQuantity(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
        .willReturn(new BigDecimal("20"));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
      given(tradeRepository.save(any(Trade.class))).willAnswer(inv -> inv.getArgument(0));
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(underLock));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, new BigDecimal("10"), TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null)))
        .isInstanceOf(TradeException.class)
        .hasMessage(TradeResponse.INSUFFICIENT_HOLDINGS.getMessage());
      verify(eventPublisher, never()).publishEvent(any(TradeSavedEvent.class));
    }

    @Test
    @DisplayName("락을 잡은 뒤 날짜 기준 매도 가능량을 다시 보고, 그 사이 다른 매도가 가져갔으면 저장하지 않고 막는다")
    void sellStock_SellableTakenBeforeLock_Rejected() {
      Holdings holdings = Holdings.builder().id(1L).userId(TEST_USER_ID).accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL).totalQuantity(new BigDecimal("20")).avgPurchasePrice(new BigDecimal("140.00"))
        .totalInvestedAmount(new BigDecimal("2800.00")).build();

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(holdings));
      // 사전 검사 때는 20, 락을 잡은 뒤에는 같은 날짜 매도가 먼저 커밋돼 5
      given(tradeRepository.calculateSellableQuantity(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
        .willReturn(new BigDecimal("20"), new BigDecimal("5"));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(holdings));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, new BigDecimal("10"), TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null)))
        .isInstanceOf(TradeException.class)
        .hasMessage(TradeResponse.INSUFFICIENT_SELLABLE_QUANTITY.getMessage());

      InOrder order = inOrder(holdingsRepository, tradeRepository);
      order.verify(holdingsRepository).findByUserIdAndAccountIdAndSymbolWithLock(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL);
      order.verify(tradeRepository, calls(1))
        .calculateSellableQuantity(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE);
      verify(tradeRepository, never()).save(any(Trade.class));
    }

    @Test
    @DisplayName("정상적으로 주식이 매도된다 (부분 매도)")
    void sellStock_PartialSell_Success() {
      // given
      stubTradePropertiesForHoldingsUpdate();
      BigDecimal existingQuantity = new BigDecimal("20");
      BigDecimal avgPrice = new BigDecimal("140.00");
      BigDecimal totalInvestedAmount = existingQuantity.multiply(avgPrice);

      Holdings existingHoldings = Holdings.builder()
        .id(1L)
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .totalQuantity(existingQuantity)
        .avgPurchasePrice(avgPrice)
        .totalInvestedAmount(totalInvestedAmount)
        .build();

      BigDecimal sellQuantity = new BigDecimal("10");
      BigDecimal tradeAmount = sellQuantity.multiply(TEST_PRICE);
      BigDecimal fee = new BigDecimal("1.50");
      BigDecimal totalAmount = tradeAmount.subtract(fee);

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));
      given(tradeRepository.calculateSellableQuantity(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
        .willReturn(existingQuantity);
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(fee);
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));

      Trade savedTrade = Trade.builder()
        .id(1L)
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .tradeType(TradeType.SELL)
        .quantity(sellQuantity)
        .price(TEST_PRICE)
        .totalAmount(totalAmount)
        .fee(fee)
        .tradeDate(TEST_TRADE_DATE)
        .executedAt(LocalDateTime.now())
        .build();
      given(tradeRepository.save(any(Trade.class))).willReturn(savedTrade);

      // when
      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, sellQuantity, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null));

      // then
      assertThat(result).isNotNull();
      assertThat(result.tradeType()).isEqualTo(TradeType.SELL);
      assertThat(result.quantity()).isEqualByComparingTo(sellQuantity);

      // Holdings 수량 감소 확인 (평균단가는 유지)
      BigDecimal remainingQuantity = existingQuantity.subtract(sellQuantity);
      assertThat(existingHoldings.getTotalQuantity()).isEqualByComparingTo(remainingQuantity);
      assertThat(existingHoldings.getAvgPurchasePrice()).isEqualByComparingTo(avgPrice);

      verify(holdingsRepository, never()).delete(any());
      verify(eventPublisher).publishEvent(any(TradeSavedEvent.class));
      verify(tradeMetrics).recordCompleted(savedTrade.getTradeType(), savedTrade.getTotalAmount());
    }

    @Test
    @DisplayName("매도는 계좌 슬리피지율만큼 싸게 체결된다")
    void sellStock_WithSlippage_LowersTradePrice() {
      // given
      stubTradePropertiesForHoldingsUpdate();
      BigDecimal existingQuantity = new BigDecimal("20");
      BigDecimal avgPrice = new BigDecimal("140.00");
      Holdings existingHoldings = Holdings.builder()
        .id(1L)
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .totalQuantity(existingQuantity)
        .avgPurchasePrice(avgPrice)
        .totalInvestedAmount(existingQuantity.multiply(avgPrice))
        .build();
      testAccountBalance = AccountBalanceDto.builder()
        .balanceUsd(new BigDecimal("10000.00"))
        .commissionRate(new BigDecimal("0.001"))
        .slippageRate(new BigDecimal("0.001"))
        .build();
      BigDecimal sellQuantity = new BigDecimal("10");
      BigDecimal expectedPrice = new BigDecimal("149.85"); // 150.00 × 0.999

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));
      given(tradeRepository.calculateSellableQuantity(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
        .willReturn(existingQuantity);
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));
      given(tradeRepository.save(any(Trade.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, sellQuantity, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null));

      // then
      ArgumentCaptor<Trade> tradeCaptor = ArgumentCaptor.forClass(Trade.class);
      verify(tradeRepository).save(tradeCaptor.capture());
      assertThat(tradeCaptor.getValue().getPrice()).isEqualByComparingTo(expectedPrice);
    }

    @Test
    @DisplayName("전량 매도 시 Holdings가 삭제된다")
    void sellStock_FullSell_DeletesHoldings() {
      // given
      stubTradePropertiesForHoldingsUpdate();
      BigDecimal existingQuantity = TEST_QUANTITY;
      BigDecimal avgPrice = new BigDecimal("140.00");

      Holdings existingHoldings = Holdings.builder()
        .id(1L)
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .totalQuantity(existingQuantity)
        .avgPurchasePrice(avgPrice)
        .totalInvestedAmount(existingQuantity.multiply(avgPrice))
        .build();

      BigDecimal tradeAmount = TEST_QUANTITY.multiply(TEST_PRICE);
      BigDecimal fee = new BigDecimal("1.50");
      BigDecimal totalAmount = tradeAmount.subtract(fee);

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));
      given(tradeRepository.calculateSellableQuantity(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
        .willReturn(existingQuantity);
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(fee);
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));

      Trade savedTrade = Trade.builder()
        .id(1L)
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .tradeType(TradeType.SELL)
        .quantity(TEST_QUANTITY)
        .price(TEST_PRICE)
        .totalAmount(totalAmount)
        .fee(fee)
        .tradeDate(TEST_TRADE_DATE)
        .executedAt(LocalDateTime.now())
        .build();
      given(tradeRepository.save(any(Trade.class))).willReturn(savedTrade);

      // when
      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null));

      // then
      assertThat(result).isNotNull();
      verify(holdingsRepository).delete(existingHoldings);
      verify(eventPublisher).publishEvent(any(TradeSavedEvent.class));
    }

    @Test
    @DisplayName("보유하지 않은 종목 매도 시 실패")
    void sellStock_NoHoldings_ThrowsException() {
      // given
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null)))
        .isInstanceOf(NotEnoughHoldingsException.class);

      verify(tradeRepository, never()).save(any(Trade.class));
      verify(eventPublisher, never()).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("보유량보다 많은 수량 매도 시 실패")
    void sellStock_InsufficientQuantity_ThrowsException() {
      // given
      BigDecimal existingQuantity = new BigDecimal("5");
      Holdings existingHoldings = Holdings.builder()
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .totalQuantity(existingQuantity)
        .avgPurchasePrice(new BigDecimal("140.00"))
        .build();

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));

      // when & then
      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null)))
        .isInstanceOf(NotEnoughHoldingsException.class);

      verify(tradeRepository, never()).save(any(Trade.class));
    }

    @Test
    @DisplayName("매도일과 뒤 날짜 누적 보유로 센 매도 가능 수량보다 많이 팔면 매도 실패")
    void sellStock_FifoViolation_ThrowsException() {
      // given
      BigDecimal existingQuantity = new BigDecimal("20");
      Holdings existingHoldings = Holdings.builder()
        .userId(TEST_USER_ID)
        .accountId(TEST_ACCOUNT_ID)
        .symbol(TEST_SYMBOL)
        .totalQuantity(existingQuantity)
        .avgPurchasePrice(new BigDecimal("140.00"))
        .build();

      BigDecimal sellableQuantity = new BigDecimal("5"); // 매도일과 뒤 날짜 누적 보유 가운데 가장 작은 값

      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.of(existingHoldings));
      given(tradeRepository.calculateSellableQuantity(
        TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_TRADE_DATE))
        .willReturn(sellableQuantity);

      // when & then
      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, null)))
        .isInstanceOf(TradeException.class)
        .hasMessageContaining("매도");

      verify(tradeRepository, never()).save(any(Trade.class));
    }
  }

  @Nested
  @DisplayName("거래 내역 조회 테스트")
  class GetTradesTests {

    @Test
    @DisplayName("사용자 거래 내역이 페이지네이션으로 조회된다")
    void getUserTrades_Success() {
      // given
      List<Trade> trades = new ArrayList<>();
      trades.add(createTestTrade(1L, TradeType.BUY));
      trades.add(createTestTrade(2L, TradeType.SELL));

      given(
        tradeRepository.findByUserIdOrderByExecutedAtDesc(eq(TEST_USER_ID), any(Pageable.class)))
        .willReturn(new PageImpl<>(trades));

      // when
      List<TradeResponseDto> result = tradingService.getUserTrades(TEST_USER_ID, 0, 10);

      // then
      assertThat(result).hasSize(2);
      assertThat(result.getFirst().id()).isEqualTo(1L);
      assertThat(result.get(1).id()).isEqualTo(2L);
    }

    @Test
    @DisplayName("종목별 거래 내역이 조회된다")
    void getTradesBySymbol_Success() {
      // given
      List<Trade> trades = new ArrayList<>();
      trades.add(createTestTrade(1L, TradeType.BUY));

      given(tradeRepository.findByUserIdAndSymbolOrderByExecutedAtDesc(TEST_USER_ID, TEST_SYMBOL))
        .willReturn(trades);

      // when
      List<TradeResponseDto> result = tradingService.getTradesBySymbol(TEST_USER_ID, TEST_SYMBOL);

      // then
      assertThat(result).hasSize(1);
      assertThat(result.getFirst().symbol()).isEqualTo(TEST_SYMBOL);
    }
  }

  @Nested
  @DisplayName("매수/매도 가능 수량 계산 테스트")
  class CalculateCapacityTests {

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
      stubFeeRate("0.001");

      // when
      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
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
        .willReturn(balance("100.00", null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(BigDecimal.ZERO);
      stubFeeRate("0");

      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
        TEST_USER_ID, capacityRequest(null, null));

      assertThat(result.maxShares()).isEqualByComparingTo("0");
      assertThat(result.totalValue()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("슬리피지를 더한 체결가와 수수료까지 넣어 센다")
    void calculateBuyingCapacity_SlippageAndFee_CountsTradeTotal() {
      // given
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(balance("90.00", "0.001"));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("8.97"));
      given(tradeProperties.getCalculation()).willReturn(calculationProps);
      stubFeeRate("0.0025");

      // when
      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
        TEST_USER_ID, capacityRequest(null, null));

      // then
      // 체결가 8.97 × 1.001 = 8.98, 10주는 89.80 + 수수료 0.22 = 90.02 로 잔액 초과
      assertThat(result.currentPrice()).isEqualByComparingTo("8.97");
      assertThat(result.maxShares()).isEqualByComparingTo("9");
      assertThat(result.totalValue()).isEqualByComparingTo("81.02");
    }

    @Test
    @DisplayName("가격 유형을 고르면 그 가격으로 센다")
    void calculateBuyingCapacity_PriceType_UsesThatPrice() {
      // given
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(balance("100.00", null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.HIGH, null)).willReturn(new BigDecimal("10.00"));
      stubFeeRate("0");

      // when
      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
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
        .willReturn(balance("90.00", "0.001"));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.MANUAL, manualPrice)).willReturn(manualPrice);
      stubFeeRate("0");

      // when
      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
        TEST_USER_ID, capacityRequest(PriceType.MANUAL, manualPrice));

      // then
      // 슬리피지가 더해졌으면 9.01 이라 9주
      assertThat(result.maxShares()).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("수수료 반올림까지 체결 때와 같게 센다")
    void calculateBuyingCapacity_FeeRounding_MatchesTradeTotal() {
      // given
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID))
        .willReturn(balance("100.35", null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("10.01"));
      stubFeeRate("0.0025");

      // when
      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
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
        .willReturn(balance("5.00", null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("8.97"));
      stubFeeRate("0.0025");

      // when
      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(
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

    private AccountBalanceDto balance(String balanceUsd, String slippageRate) {
      return AccountBalanceDto.builder()
        .balanceUsd(new BigDecimal(balanceUsd))
        .commissionRate(new BigDecimal("0.0025"))
        .slippageRate(slippageRate == null ? null : new BigDecimal(slippageRate))
        .build();
    }

    // 비율만 지정(수수료는 tradeAccountSupport 목이 계산)
    private void stubFeeRate(String rate) {
      given(tradeAccountSupport.calculateFee(any(), any())).willAnswer(invocation ->
        invocation.<BigDecimal>getArgument(1).multiply(new BigDecimal(rate))
          .setScale(2, RoundingMode.HALF_UP));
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
      stubFeeRate("0.001");

      // when
      TradingCapacityResponseDto result = tradingService.calculateSellingCapacity(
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
        .willReturn(balance("0.00", "0.001"));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null)).willReturn(new BigDecimal("100.00"));
      given(tradeProperties.getCalculation()).willReturn(calculationProps);
      stubFeeRate("0.0025");

      // when
      TradingCapacityResponseDto result = tradingService.calculateSellingCapacity(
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
        .willReturn(balance("0.00", null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.HIGH, null)).willReturn(new BigDecimal("10.00"));
      stubFeeRate("0");

      // when
      TradingCapacityResponseDto result = tradingService.calculateSellingCapacity(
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
        .willReturn(balance("0.00", "0.001"));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.MANUAL, manualPrice)).willReturn(manualPrice);
      stubFeeRate("0");

      // when
      TradingCapacityResponseDto result = tradingService.calculateSellingCapacity(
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
      assertThatThrownBy(() -> tradingService.calculateSellingCapacity(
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
      assertThatThrownBy(() -> tradingService.calculateBuyingCapacity(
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
      assertThatThrownBy(() -> tradingService.calculateBuyingCapacity(
        TEST_USER_ID, capacityRequest(PriceType.MANUAL, manualPrice))).isSameAs(outOfRange);
    }

    @Test
    @DisplayName("계좌가 없거나 남의 계좌면 계좌 오류를 그대로 돌려준다")
    void calculateBuyingCapacity_AccountNotFound_KeepsError() {
      // given
      TradeException notFound = new TradeException(TradeResponse.ACCOUNT_NOT_FOUND);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willThrow(notFound);

      // when & then
      assertThatThrownBy(() -> tradingService.calculateBuyingCapacity(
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
      assertThatThrownBy(() -> tradingService.calculateSellingCapacity(
        TEST_USER_ID, capacityRequest(null, null))).isSameAs(unavailable);
    }
  }

  @Nested
  @DisplayName("실패 경로")
  class FailurePathTests {

    @Test
    @DisplayName("매도 가능 수량 계산 중 보유 조회가 실패하면 시장 데이터 오류로 바꾸지 않는다")
    void calculateSellingCapacity_HoldingsLookupFails_NotMarketDataError() {
      TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
        .accountId(String.valueOf(TEST_ACCOUNT_ID)).symbol(TEST_SYMBOL).tradeDate(TEST_TRADE_DATE).build();
      IllegalStateException dbDown = new IllegalStateException("db down");
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willThrow(dbDown);

      assertThatThrownBy(() -> tradingService.calculateSellingCapacity(TEST_USER_ID, request))
        .isSameAs(dbDown);
    }

    @Test
    @DisplayName("거래 저장이 실패하면 거래 처리 오류가 나고 체결 이벤트를 내지 않는다")
    void buyStock_SaveFails_TransactionFailed() {
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
      given(tradeRepository.save(any(Trade.class))).willThrow(new IllegalStateException("db down"));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null)))
        .isInstanceOf(TradeException.class)
        .hasMessage(TradeResponse.TRANSACTION_FAILED.getMessage());
      verify(eventPublisher, never()).publishEvent(any(TradeSavedEvent.class));
    }
  }

  @Nested
  @DisplayName("같은 중복 요청 키로 다시 온 주문")
  class IdempotencyTests {

    private final IdempotencyKey key = new IdempotencyKey("3f2b8c1e-9d4a-4e6f-8a7b-1c2d3e4f5a6b");
    private final String buyFingerprint = IdempotencyKey.fingerprint("BUY", TEST_ACCOUNT_ID, TEST_SYMBOL,
      TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null);

    private void stubBuyPath() {
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, TEST_TRADE_DATE, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
    }

    @Test
    @DisplayName("같은 키로 끝난 주문이면 시세 · 잔액을 부르지 않고 그 체결을 돌려준다")
    void sameKeyDone_ReturnsFirstTradeWithoutRemoteCalls() {
      Trade first = createTestTrade(7L, TradeType.BUY);
      given(idempotencyGuard.findDone(TEST_USER_ID, key, buyFingerprint)).willReturn(Optional.of(first));

      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, key));

      assertThat(result.id()).isEqualTo(7L);
      verify(marketDataService, never()).tradePrice(any(), any(), any());
      verify(tradeAccountSupport, never()).getAccountBalance(any(), any());
      verify(tradeRepository, never()).save(any(Trade.class));
    }

    @Test
    @DisplayName("같은 키로 다시 온 매도는 보유 사전 검사보다 먼저 처음 체결을 돌려준다")
    void sameKeyDoneSell_SkipsPreTradeValidation() {
      String sellFingerprint = IdempotencyKey.fingerprint("SELL", TEST_ACCOUNT_ID, TEST_SYMBOL,
        TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null);
      given(idempotencyGuard.findDone(TEST_USER_ID, key, sellFingerprint))
        .willReturn(Optional.of(createTestTrade(8L, TradeType.SELL)));

      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, key));

      assertThat(result.id()).isEqualTo(8L);
      verify(holdingsRepository, never()).findByUserIdAndAccountIdAndSymbol(any(), any(), any());
    }

    @Test
    @DisplayName("같은 키 매도의 보유 사전 검사가 실패해도 그새 처음 주문이 끝났으면 그 체결을 돌려준다")
    void preCheckFailsAfterFirstCommitted_ReturnsFirstSell() {
      String sellFingerprint = IdempotencyKey.fingerprint("SELL", TEST_ACCOUNT_ID, TEST_SYMBOL,
        TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null);
      given(idempotencyGuard.findDone(TEST_USER_ID, key, sellFingerprint))
        .willReturn(Optional.empty(), Optional.of(createTestTrade(12L, TradeType.SELL)));
      given(holdingsRepository.findByUserIdAndAccountIdAndSymbol(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL))
        .willReturn(Optional.empty());

      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.SELL, key));

      assertThat(result.id()).isEqualTo(12L);
      verify(idempotencyGuard, never()).claim(any(), any(), any());
    }

    @Test
    @DisplayName("같은 키 매수의 잔액 검사가 실패해도 그새 처음 주문이 끝났으면 그 체결을 돌려준다")
    void balanceCheckFailsAfterFirstCommitted_ReturnsFirstBuy() {
      stubBuyPath();
      given(idempotencyGuard.findDone(TEST_USER_ID, key, buyFingerprint))
        .willReturn(Optional.empty(), Optional.of(createTestTrade(13L, TradeType.BUY)));
      willThrow(new TradeException(TradeResponse.INSUFFICIENT_BALANCE))
        .given(tradeAccountSupport).validateBuyBalance(any(), any(), any(), any());

      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, key));

      assertThat(result.id()).isEqualTo(13L);
      verify(tradeRepository, never()).save(any(Trade.class));
    }

    @Test
    @DisplayName("사전 검사가 실패하고 키 기록도 없으면 원래 오류를 그대로 낸다")
    void preCheckFailsWithoutRecord_OriginalError() {
      stubBuyPath();
      given(idempotencyGuard.findDone(TEST_USER_ID, key, buyFingerprint))
        .willReturn(Optional.empty(), Optional.empty());
      willThrow(new TradeException(TradeResponse.INSUFFICIENT_BALANCE))
        .given(tradeAccountSupport).validateBuyBalance(any(), any(), any(), any());

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, key)))
        .isInstanceOf(TradeException.class)
        .extracting("code").isEqualTo(TradeResponse.INSUFFICIENT_BALANCE);
    }

    @Test
    @DisplayName("저장한 체결 ID 를 같은 트랜잭션의 키 기록에 채운다")
    void claim_RecordGetsSavedTradeId() {
      stubBuyPath();
      IdempotencyRecord record = IdempotencyRecord.of(TEST_USER_ID, key.value(), buyFingerprint, LocalDateTime.now());
      given(idempotencyGuard.findDone(TEST_USER_ID, key, buyFingerprint)).willReturn(Optional.empty());
      given(idempotencyGuard.claim(TEST_USER_ID, key, buyFingerprint)).willReturn(record);
      given(tradeRepository.save(any(Trade.class))).willAnswer(invocation -> {
        Trade trade = invocation.getArgument(0);
        ReflectionTestUtils.setField(trade, "id", 11L);
        return trade;
      });

      tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, key));

      assertThat(record.getTradeId()).isEqualTo(11L);
    }

    @Test
    @DisplayName("트랜잭션 안 키 넣기가 부딪히면 먼저 끝난 체결을 돌려주고 새 체결을 저장하지 않는다")
    void claimConflict_ReturnsTradeOfFirstRequest() {
      stubBuyPath();
      Trade first = createTestTrade(9L, TradeType.BUY);
      given(idempotencyGuard.findDone(TEST_USER_ID, key, buyFingerprint))
        .willReturn(Optional.empty(), Optional.of(first));
      willThrow(new DataIntegrityViolationException("uk_idempotency_keys_user_key"))
        .given(idempotencyGuard).claim(TEST_USER_ID, key, buyFingerprint);

      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, key));

      assertThat(result.id()).isEqualTo(9L);
      verify(tradeRepository, never()).save(any(Trade.class));
      verify(eventPublisher, never()).publishEvent(any(TradeSavedEvent.class));
    }

    @Test
    @DisplayName("키 기록이 없는 제약 위반은 거래 처리 오류다")
    void constraintViolationWithoutRecord_TransactionFailed() {
      stubBuyPath();
      given(idempotencyGuard.findDone(TEST_USER_ID, key, buyFingerprint))
        .willReturn(Optional.empty(), Optional.empty());
      given(tradeRepository.save(any(Trade.class))).willThrow(new DataIntegrityViolationException("other"));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, key)))
        .isInstanceOf(TradeException.class)
        .extracting("code").isEqualTo(TradeResponse.TRANSACTION_FAILED);
    }

    @Test
    @DisplayName("키 없는 주문의 제약 위반도 거래 처리 오류다")
    void constraintViolationWithoutKey_TransactionFailed() {
      stubBuyPath();
      given(tradeRepository.save(any(Trade.class))).willThrow(new DataIntegrityViolationException("other"));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, TEST_TRADE_DATE, PriceType.CLOSE, null, TradeType.BUY, null)))
        .isInstanceOf(TradeException.class)
        .extracting("code").isEqualTo(TradeResponse.TRANSACTION_FAILED);
      verifyNoInteractions(idempotencyGuard);
    }
  }

  // 헬퍼 메서드
  private Trade createTestTrade(Long id, TradeType tradeType) {
    return Trade.builder()
      .id(id)
      .userId(TEST_USER_ID)
      .accountId(TEST_ACCOUNT_ID)
      .symbol(TEST_SYMBOL)
      .tradeType(tradeType)
      .quantity(TEST_QUANTITY)
      .price(TEST_PRICE)
      .totalAmount(TEST_QUANTITY.multiply(TEST_PRICE))
      .fee(BigDecimal.ONE)
      .tradeDate(TEST_TRADE_DATE)
      .executedAt(LocalDateTime.now())
      .build();
  }

  @Nested
  @DisplayName("거래일 확정")
  class TradeDateTests {

    private static final LocalDate SATURDAY = LocalDate.of(2024, 1, 13);
    private static final LocalDate FRIDAY = LocalDate.of(2024, 1, 12);

    @Test
    @DisplayName("주말 주문은 확정한 직전 거래일 가격으로 체결하고 그 날짜로 기록한다")
    void weekendOrderUsesResolvedDate() {
      given(marketDataService.quoteOn(TEST_SYMBOL, SATURDAY)).willReturn(new TradeQuote(TEST_SYMBOL, FRIDAY, null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, FRIDAY, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(new BigDecimal("1.50"));
      given(tradeRepository.save(any(Trade.class))).willAnswer(invocation -> invocation.getArgument(0));

      TradeResponseDto result = tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, SATURDAY, PriceType.CLOSE, null, TradeType.BUY, null));

      ArgumentCaptor<Trade> tradeCaptor = ArgumentCaptor.forClass(Trade.class);
      verify(tradeRepository).save(tradeCaptor.capture());
      assertThat(tradeCaptor.getValue().getTradeDate()).isEqualTo(FRIDAY);
      assertThat(result.tradeDate()).isEqualTo(FRIDAY);
    }

    @Test
    @DisplayName("매수 가능 수량은 확정한 거래일 가격으로 계산하고 그 날짜로 답한다")
    void capacityUsesResolvedDate() {
      TradingCapacityRequestDto request = TradingCapacityRequestDto.builder()
        .accountId(String.valueOf(TEST_ACCOUNT_ID))
        .symbol(TEST_SYMBOL)
        .tradeDate(SATURDAY)
        .build();
      given(tradeAccountSupport.getAccountBalance(TEST_ACCOUNT_ID, TEST_USER_ID)).willReturn(testAccountBalance);
      given(marketDataService.quoteOn(TEST_SYMBOL, SATURDAY)).willReturn(new TradeQuote(TEST_SYMBOL, FRIDAY, null));
      given(marketDataService.tradePrice(new TradeQuote(TEST_SYMBOL, FRIDAY, null), PriceType.CLOSE, null))
        .willReturn(TEST_PRICE);
      given(tradeAccountSupport.calculateFee(any(), any())).willReturn(BigDecimal.ZERO);

      TradingCapacityResponseDto result = tradingService.calculateBuyingCapacity(TEST_USER_ID, request);

      assertThat(result.tradeDate()).isEqualTo(FRIDAY);
      assertThat(result.currentPrice()).isEqualByComparingTo(TEST_PRICE);
    }

    @Test
    @DisplayName("거래일이 거절되면 가격 · 잔액을 묻지 않고 그 오류로 끝난다")
    void rejectedDateStopsOrder() {
      LocalDate future = LocalDate.of(2099, 1, 2);
      given(marketDataService.quoteOn(TEST_SYMBOL, future))
        .willThrow(new TradeException(TradeResponse.FUTURE_DATE_NOT_ALLOWED));

      assertThatThrownBy(() -> tradingService.placeOrder(new OrderCommand(TEST_USER_ID, TEST_ACCOUNT_ID, TEST_SYMBOL, TEST_QUANTITY, future, PriceType.CLOSE, null, TradeType.BUY, null)))
        .isInstanceOf(TradeException.class)
        .hasFieldOrPropertyWithValue("errorCode", "FUTURE_DATE_NOT_ALLOWED");
      verify(marketDataService, never()).tradePrice(any(), any(), any());
      verify(tradeAccountSupport, never()).getAccountBalance(any(), any());
    }
  }
}
