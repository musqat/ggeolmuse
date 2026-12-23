package com.muscat.trade.domain.entity;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.OrderCommand;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Trade Entity 테스트")
class TradeTest {

  private static final LocalDateTime AT = LocalDateTime.of(2026, 10, 19, 9, 0);

  @Test
  @DisplayName("Builder로 Trade 객체 생성")
  void createTrade_WithBuilder_Success() {
    // Given & When
    Trade trade = Trade.builder()
      .id(1L)
      .userId("user-123")
      .accountId(1L)
      .symbol("AAPL")
      .tradeType(TradeType.BUY)
      .quantity(new BigDecimal("10.5"))
      .price(new BigDecimal("150.00"))
      .totalAmount(new BigDecimal("1575.00"))
      .fee(new BigDecimal("1.50"))
      .tradeDate(LocalDate.of(2024, 1, 15))
      .executedAt(LocalDateTime.of(2024, 1, 15, 10, 30))
      .build();

    // Then
    assertThat(trade.getId()).isEqualTo(1L);
    assertThat(trade.getUserId()).isEqualTo("user-123");
    assertThat(trade.getAccountId()).isEqualTo(1L);
    assertThat(trade.getSymbol()).isEqualTo("AAPL");
    assertThat(trade.getTradeType()).isEqualTo(TradeType.BUY);
    assertThat(trade.getQuantity()).isEqualByComparingTo(new BigDecimal("10.5"));
    assertThat(trade.getPrice()).isEqualByComparingTo(new BigDecimal("150.00"));
    assertThat(trade.getTotalAmount()).isEqualByComparingTo(new BigDecimal("1575.00"));
    assertThat(trade.getFee()).isEqualByComparingTo(new BigDecimal("1.50"));
    assertThat(trade.getTradeDate()).isEqualTo(LocalDate.of(2024, 1, 15));
    assertThat(trade.getExecutedAt()).isEqualTo(LocalDateTime.of(2024, 1, 15, 10, 30));
  }

  @Test
  @DisplayName("기본 생성자로 Trade 객체 생성")
  void createTrade_WithNoArgsConstructor_Success() {
    // When
    Trade trade = new Trade();

    // Then
    assertThat(trade).isNotNull();
  }

  @Test
  @DisplayName("AllArgsConstructor로 Trade 객체 생성")
  void createTrade_WithAllArgsConstructor_Success() {
    // When
    Trade trade = new Trade(
      2L,
      "user-456",
      2L,
      "MSFT",
      TradeType.SELL,
      new BigDecimal("5"),
      new BigDecimal("300.00"),
      null,
      new BigDecimal("1500.00"),
      new BigDecimal("1.00"),
      LocalDate.of(2024, 1, 16),
      LocalDateTime.of(2024, 1, 16, 14, 20),
      LocalDateTime.now(),
      null,
      null,
      TradeStatus.COMPLETED,
      null,
      null,
      null,
      null,
      null,
      null
    );

    // Then
    assertThat(trade.getId()).isEqualTo(2L);
    assertThat(trade.getSymbol()).isEqualTo("MSFT");
    assertThat(trade.getTradeType()).isEqualTo(TradeType.SELL);
  }

  @Test
  @DisplayName("수량을 분할 뒤 수량으로, 체결가를 분할 비율로 나눈 값으로 바꾸고 처음 수량 · 체결가는 첫 분할 때만 남김")
  void applySplit_ScalesQuantityAndPrice() {
    Trade trade = Trade.builder().quantity(new BigDecimal("10")).price(new BigDecimal("401.23"))
      .totalAmount(new BigDecimal("4012.30")).build();
    LocalDateTime first = LocalDateTime.of(2024, 6, 10, 9, 0);
    LocalDateTime second = LocalDateTime.of(2024, 9, 2, 9, 0);

    trade.applySplit(new BigDecimal("3"), new BigDecimal("30"), first);
    assertThat(trade.getQuantity()).isEqualByComparingTo("30");
    assertThat(trade.getPrice()).isEqualByComparingTo("133.743333");
    assertThat(trade.getSplitRatio()).isEqualByComparingTo("3");
    assertThat(trade.getSplitAppliedAt()).isEqualTo(first);

    trade.applySplit(new BigDecimal("0.5"), new BigDecimal("15"), second);
    assertThat(trade.getQuantity()).isEqualByComparingTo("15");
    assertThat(trade.getPrice()).isEqualByComparingTo("267.486666");
    assertThat(trade.getSplitRatio()).isEqualByComparingTo("1.5");
    assertThat(trade.getSplitAppliedAt()).isEqualTo(second);
    assertThat(trade.getPreSplitQuantity()).isEqualByComparingTo("10");
    assertThat(trade.getPreSplitPrice()).isEqualByComparingTo("401.23");
    assertThat(trade.getTotalAmount()).isEqualByComparingTo("4012.30");
  }

  @Test
  @DisplayName("Fee 기본값은 ZERO")
  void defaultFee_IsZero() {
    // When
    Trade trade = Trade.builder()
      .id(4L)
      .userId("user-999")
      .accountId(1L)
      .symbol("TSLA")
      .tradeType(TradeType.BUY)
      .quantity(new BigDecimal("1"))
      .price(new BigDecimal("200.00"))
      .totalAmount(new BigDecimal("200.00"))
      .tradeDate(LocalDate.now())
      .executedAt(LocalDateTime.now())
      .build();

    // Then
    assertThat(trade.getFee()).isEqualByComparingTo(BigDecimal.ZERO);
  }

  @Test
  @DisplayName("상태 기본값은 COMPLETED")
  void status_DefaultsToCompleted() {
    assertThat(new Trade().getStatus()).isEqualTo(TradeStatus.COMPLETED);
    assertThat(Trade.builder().build().getStatus()).isEqualTo(TradeStatus.COMPLETED);
  }

  @Test
  @DisplayName("취소하면 상태 · 사유 · 시각이 바뀐다")
  void cancel_SetsStatusReasonAndTime() {
    Trade trade = Trade.builder().id(7L).build();
    LocalDateTime at = LocalDateTime.of(2026, 10, 8, 9, 0);

    trade.cancel("INSUFFICIENT_USD_BALANCE", at);

    assertThat(trade.getStatus()).isEqualTo(TradeStatus.CANCELLED);
    assertThat(trade.getCancelReason()).isEqualTo("INSUFFICIENT_USD_BALANCE");
    assertThat(trade.getCancelledAt()).isEqualTo(at);
  }

  @Test
  @DisplayName("다시 취소하면 처음 사유와 시각을 그대로 둔다")
  void cancel_Twice_KeepsFirst() {
    Trade trade = Trade.builder().build();
    trade.cancel("INSUFFICIENT_USD_BALANCE", AT);

    assertThat(trade.cancel("ACCOUNT_NOT_FOUND", AT.plusHours(1))).isEqualTo(Trade.Cancellation.ALREADY_CANCELLED);
    assertThat(trade.getCancelReason()).isEqualTo("INSUFFICIENT_USD_BALANCE");
    assertThat(trade.getCancelledAt()).isEqualTo(AT);
  }

  @Test
  @DisplayName("취소 결과는 보유에 들어갔던 체결인지로 갈린다")
  void cancel_TellsWhetherCounted() {
    assertThat(Trade.builder().status(TradeStatus.PENDING).build().cancel("X", AT))
      .isEqualTo(Trade.Cancellation.WAS_PENDING);
    assertThat(Trade.builder().status(TradeStatus.COMPLETED).build().cancel("X", AT))
      .isEqualTo(Trade.Cancellation.WAS_COUNTED);
  }

  @ParameterizedTest(name = "{0} · {1} → {2}")
  @DisplayName("정산됨은 대기 매수를 완료하고, 완료된 매도는 확인 시각만 남기고, 나머지는 바꾸지 않는다")
  @CsvSource({
    "BUY, PENDING, BUY_COMPLETED, COMPLETED, true",
    "SELL, COMPLETED, SELL_ACKNOWLEDGED, COMPLETED, true",
    "BUY, COMPLETED, IGNORED, COMPLETED, false",
    "BUY, CANCELLED, IGNORED, CANCELLED, false",
    "SELL, CANCELLED, IGNORED, CANCELLED, false"})
  void settle_ByTypeAndStatus(TradeType type, TradeStatus before, Trade.Settlement expected, TradeStatus after,
                              boolean stamped) {
    Trade trade = Trade.builder().tradeType(type).status(before).build();

    assertThat(trade.settle(AT)).isEqualTo(expected);
    assertThat(trade.getStatus()).isEqualTo(after);
    assertThat(trade.getSettledAt()).isEqualTo(stamped ? AT : null);
  }

  @Test
  @DisplayName("매도의 정산됨이 다시 와도 처음 받은 시각을 그대로 둔다")
  void settle_SellTwice_KeepsFirstTime() {
    Trade trade = Trade.builder().tradeType(TradeType.SELL).build();
    trade.settle(AT);
    trade.settle(AT.plusHours(1));

    assertThat(trade.getSettledAt()).isEqualTo(AT);
  }

  @ParameterizedTest(name = "{0} → {1}")
  @DisplayName("새 매수는 대기, 새 매도는 완료로 시작하고 완료만 보유에 들어간다")
  @CsvSource({"BUY, PENDING, false", "SELL, COMPLETED, true"})
  void place_StartsByType(TradeType type, TradeStatus status, boolean counted) {
    OrderCommand order = new OrderCommand("user-1", 20L, "AAPL", new BigDecimal("3"), LocalDate.of(2026, 10, 18),
      PriceType.CLOSE, null, type, null);

    Trade trade = Trade.place(order, LocalDate.of(2026, 10, 16), new BigDecimal("150.15"), new BigDecimal("1.13"),
      new BigDecimal("451.58"), AT);

    assertThat(trade.getStatus()).isEqualTo(status);
    assertThat(trade.countsInHoldings()).isEqualTo(counted);
    assertThat(trade).extracting(Trade::getUserId, Trade::getAccountId, Trade::getSymbol, Trade::getTradeType,
        Trade::getPriceType, Trade::getTradeDate, Trade::getExecutedAt)
      .containsExactly("user-1", 20L, "AAPL", type, PriceType.CLOSE, LocalDate.of(2026, 10, 16), AT);
    assertThat(trade).extracting(Trade::getQuantity, Trade::getPrice, Trade::getFee, Trade::getTotalAmount)
      .containsExactly(new BigDecimal("3"), new BigDecimal("150.15"), new BigDecimal("1.13"), new BigDecimal("451.58"));
  }
}
