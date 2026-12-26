package com.muscat.trade.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.jpatest.TradePostgresJpaTest;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.TradePosition;
import com.muscat.trade.domain.entity.Trade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

@TradePostgresJpaTest
@DisplayName("체결 레포지토리 - 이벤트 발행 기록")
class TradeRepositoryTest {

  @Autowired
  private TradeRepository tradeRepository;

  @Autowired
  private TestEntityManager entityManager;

  private Trade trade(LocalDateTime eventPublishedAt) {
    return tradeRepository.save(Trade.builder()
      .userId("user-1")
      .accountId(20L)
      .symbol("AAPL")
      .tradeType(TradeType.BUY)
      .quantity(new BigDecimal("2"))
      .price(new BigDecimal("333.22"))
      .totalAmount(new BigDecimal("668.11"))
      .fee(new BigDecimal("1.67"))
      .tradeDate(LocalDate.of(2026, 10, 7))
      .executedAt(LocalDateTime.of(2026, 10, 7, 9, 30))
      .eventPublishedAt(eventPublishedAt)
      .build());
  }

  @Test
  @DisplayName("못 보낸 체결만 id 순으로 찾고 센다")
  void findUnpublished_ReturnsOnlyUnpublishedInIdOrder() {
    Trade first = trade(null);
    trade(LocalDateTime.of(2026, 10, 7, 9, 31));
    Trade third = trade(null);
    LocalDateTime cutoff = LocalDateTime.now().plusMinutes(1);

    List<Trade> found =
      tradeRepository.findTop100ByEventPublishedAtIsNullAndCreatedAtBeforeOrderByIdAsc(cutoff);

    assertThat(found).extracting(Trade::getId).containsExactly(first.getId(), third.getId());
    assertThat(tradeRepository.countByEventPublishedAtIsNullAndCreatedAtBefore(cutoff)).isEqualTo(2);
  }

  @Test
  @DisplayName("기준 시각 뒤에 만든 체결은 찾지 않는다")
  void findUnpublished_SkipsTradesCreatedAfterCutoff() {
    trade(null);

    assertThat(tradeRepository.findTop100ByEventPublishedAtIsNullAndCreatedAtBeforeOrderByIdAsc(
      LocalDateTime.now().minusMinutes(1))).isEmpty();
  }

  @Test
  @DisplayName("가격 유형을 남기고 다시 읽으며 옛 체결처럼 비워 둘 수도 있다")
  void priceType_RoundTripsAndAllowsNull() {
    Trade high = tradeRepository.save(Trade.builder()
      .userId("user-1")
      .accountId(20L)
      .symbol("AAPL")
      .tradeType(TradeType.SELL)
      .quantity(BigDecimal.ONE)
      .price(new BigDecimal("340.00"))
      .priceType(PriceType.HIGH)
      .totalAmount(new BigDecimal("340.00"))
      .tradeDate(LocalDate.of(2026, 10, 8))
      .executedAt(LocalDateTime.of(2026, 10, 8, 9, 30))
      .build());
    Trade old = trade(null);
    entityManager.flush();
    entityManager.clear();

    assertThat(tradeRepository.findById(high.getId()).orElseThrow().getPriceType()).isEqualTo(PriceType.HIGH);
    assertThat(tradeRepository.findById(old.getId()).orElseThrow().getPriceType()).isNull();
  }

  @Test
  @DisplayName("보낸 시각을 기록한다")
  void markEventPublished_SetsTimestamp() {
    Trade saved = trade(null);
    LocalDateTime publishedAt = LocalDateTime.of(2026, 10, 8, 9, 0);

    long updated = tradeRepository.markEventPublished(saved.getId(), publishedAt);
    entityManager.clear();

    assertThat(updated).isEqualTo(1);
    assertThat(tradeRepository.findById(saved.getId()).orElseThrow().getEventPublishedAt())
      .isEqualTo(publishedAt);
  }

  private Trade saveTrade(TradeType type, String quantity, TradeStatus status, LocalDateTime executedAt) {
    return tradeRepository.save(Trade.builder()
      .userId("user-1").accountId(20L).symbol("AAPL").tradeType(type)
      .quantity(new BigDecimal(quantity)).price(new BigDecimal("100.00"))
      .totalAmount(new BigDecimal(quantity).multiply(new BigDecimal("100.00")))
      .tradeDate(LocalDate.of(2026, 10, 7)).executedAt(executedAt).status(status)
      .build());
  }

  @Test
  @DisplayName("한 종목 조회는 완료된 체결만 체결 시각 순서로 준다")
  void findCompleted_InExecutionOrder() {
    Trade later = saveTrade(TradeType.BUY, "1", TradeStatus.COMPLETED, LocalDateTime.of(2026, 10, 7, 10, 0));
    saveTrade(TradeType.BUY, "2", TradeStatus.CANCELLED, LocalDateTime.of(2026, 10, 7, 9, 0));
    saveTrade(TradeType.BUY, "3", TradeStatus.PENDING, LocalDateTime.of(2026, 10, 7, 9, 30));
    Trade earlier = saveTrade(TradeType.SELL, "1", TradeStatus.COMPLETED, LocalDateTime.of(2026, 10, 7, 9, 0));

    List<Trade> found = tradeRepository.findByUserIdAndAccountIdAndSymbolAndStatusOrderByExecutedAtAscIdAsc(
      "user-1", 20L, "AAPL", TradeStatus.COMPLETED);

    assertThat(found).extracting(Trade::getId).containsExactly(earlier.getId(), later.getId());
  }

  @Test
  @DisplayName("매도 가능 수량에서 취소된 체결과 정산 전 매수를 뺀다")
  void calculateSellableQuantity_ExcludesCancelledAndPending() {
    saveTrade(TradeType.BUY, "10", TradeStatus.COMPLETED, LocalDateTime.of(2026, 10, 7, 9, 0));
    saveTrade(TradeType.BUY, "5", TradeStatus.CANCELLED, LocalDateTime.of(2026, 10, 7, 9, 1));
    saveTrade(TradeType.BUY, "4", TradeStatus.PENDING, LocalDateTime.of(2026, 10, 7, 9, 1));
    saveTrade(TradeType.SELL, "3", TradeStatus.COMPLETED, LocalDateTime.of(2026, 10, 7, 9, 2));

    assertThat(tradeRepository.calculateSellableQuantity("user-1", 20L, "AAPL", LocalDate.of(2026, 10, 7)))
      .isEqualByComparingTo("7");
  }

  @Test
  @DisplayName("체결을 잠가서 읽는다")
  void findByIdForUpdate_ReturnsTrade() {
    Trade saved = saveTrade(TradeType.BUY, "1", TradeStatus.COMPLETED, LocalDateTime.of(2026, 10, 7, 9, 0));

    assertThat(tradeRepository.findByIdForUpdate(saved.getId())).isPresent();
  }

  private Trade saveDated(String symbol, String quantity, TradeStatus status, LocalDate tradeDate) {
    return tradeRepository.save(Trade.builder()
      .userId("user-1").accountId(20L).symbol(symbol).tradeType(TradeType.BUY)
      .quantity(new BigDecimal(quantity)).price(new BigDecimal("100.00"))
      .totalAmount(new BigDecimal(quantity).multiply(new BigDecimal("100.00")))
      .tradeDate(tradeDate).executedAt(tradeDate.atTime(9, 0)).status(status)
      .build());
  }

  @Test
  @DisplayName("정산을 기다리는 매수 수량의 합은 그 자리의 대기 매수만 더하고 없으면 빈 값")
  void sumPendingBuyQuantity() {
    LocalDate day = LocalDate.of(2024, 9, 16);
    saveDated("AAPL", "2", TradeStatus.PENDING, day);
    saveDated("AAPL", "1.5", TradeStatus.PENDING, day);
    saveDated("AAPL", "7", TradeStatus.COMPLETED, day);
    saveDated("AAPL", "8", TradeStatus.CANCELLED, day);
    saveDated("MSFT", "4", TradeStatus.COMPLETED, day);

    assertThat(tradeRepository.sumPendingBuyQuantity("user-1", 20L, "AAPL"))
      .hasValueSatisfying(sum -> assertThat(sum).isEqualByComparingTo("3.5"));
    assertThat(tradeRepository.sumPendingBuyQuantity("user-1", 20L, "MSFT")).isEmpty();
    assertThat(tradeRepository.sumPendingBuyQuantity("user-1", 21L, "AAPL")).isEmpty();
  }

  @Test
  @DisplayName("사용자의 체결이 있는 계좌를 상태와 상관없이 한 번씩 계좌 순으로 준다")
  void findAccountIds() {
    LocalDate day = LocalDate.of(2024, 9, 16);
    saveDated("AAPL", "1", TradeStatus.COMPLETED, day);
    saveDated("MSFT", "1", TradeStatus.COMPLETED, day);
    for (long accountId : new long[]{19L, 21L}) {
      tradeRepository.save(Trade.builder()
        .userId(accountId == 19L ? "user-1" : "user-2").accountId(accountId).symbol("AAPL").tradeType(TradeType.BUY)
        .quantity(BigDecimal.ONE).price(new BigDecimal("100.00")).totalAmount(new BigDecimal("100.00"))
        .tradeDate(day).executedAt(day.atTime(9, 0)).status(TradeStatus.CANCELLED)
        .build());
    }

    assertThat(tradeRepository.findAccountIds("user-1")).containsExactly(19L, 20L);
  }

  @Test
  @DisplayName("배당용 조회는 그 종목을 배당락일 전에 체결한 사용자 · 계좌 쌍을 한 번씩 계좌 순으로 준다")
  void findPositionsTradedBefore_ForDividend() {
    LocalDate exDate = LocalDate.of(2024, 9, 16);
    saveDated("AAPL", "2", TradeStatus.COMPLETED, exDate.minusDays(1));
    saveDated("AAPL", "1", TradeStatus.COMPLETED, exDate.minusDays(5));
    saveDated("AAPL", "3", TradeStatus.COMPLETED, exDate);
    saveDated("AAPL", "4", TradeStatus.CANCELLED, exDate.minusDays(2));
    saveDated("MSFT", "5", TradeStatus.COMPLETED, exDate.minusDays(2));
    tradeRepository.save(Trade.builder()
      .userId("user-2").accountId(19L).symbol("AAPL").tradeType(TradeType.BUY)
      .quantity(BigDecimal.ONE).price(new BigDecimal("100.00")).totalAmount(new BigDecimal("100.00"))
      .tradeDate(exDate.minusDays(3)).executedAt(exDate.minusDays(3).atTime(9, 0)).status(TradeStatus.COMPLETED)
      .build());

    assertThat(tradeRepository.findPositionsTradedBefore("AAPL", TradeStatus.COMPLETED, exDate))
      .containsExactly(new TradePosition("user-2", 19L, "AAPL"), new TradePosition("user-1", 20L, "AAPL"));
  }
}
