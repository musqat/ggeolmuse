package com.muscat.trade.domain.entity;

import com.muscat.trade.common.constants.TradeScales;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.OrderCommand;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "trades")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Trade {

  // 정산됨 이벤트를 받은 결과(대기 매수 완료 · 이미 반영한 매도의 확인 · 해당 없음)
  public enum Settlement {
    BUY_COMPLETED, SELL_ACKNOWLEDGED, IGNORED
  }

  // 취소 결과(보유에 들어가기 전 · 보유에 들어간 뒤 · 이미 취소됨)
  public enum Cancellation {
    WAS_PENDING, WAS_COUNTED, ALREADY_CANCELLED
  }

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id; // PK

  @Column(nullable = false)
  private String userId; // 사용자 ID (Keycloak UUID)

  @Column(nullable = false)
  private Long accountId; // 계좌 ID (수수료 정보 참조)

  @Column(nullable = false, length = 16)
  private String symbol; // 주식 심볼 (AAPL, MSFT)

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private TradeType tradeType; // BUY, SELL

  @Column(nullable = false, precision = 15, scale = TradeScales.QUANTITY)
  private BigDecimal quantity; // 거래 수량

  @Column(nullable = false, precision = 19, scale = TradeScales.PRICE)
  private BigDecimal price; // 체결가 (USD)

  @Enumerated(EnumType.STRING)
  @Column(length = 10)
  private PriceType priceType; // 체결가를 정한 방식(옛 체결은 null)

  @Column(nullable = false, precision = 15, scale = 2)
  private BigDecimal totalAmount; // 총 거래금액 (수수료 포함)

  @Column(nullable = false, precision = 10, scale = 2)
  @Builder.Default
  private BigDecimal fee = BigDecimal.ZERO; // 수수료

  @Column(nullable = false)
  private LocalDate tradeDate; // 거래일 (과거 거래 지원)

  @Column(nullable = false)
  private LocalDateTime executedAt; // 거래 실행 시각

  @CreationTimestamp
  @Column(nullable = false, updatable = false)
  private LocalDateTime createdAt; // 레코드 생성일시

  private LocalDateTime eventPublishedAt; // 체결 이벤트 발행 시각(비어 있으면 다시 발행 대상)

  private LocalDateTime settledAt; // 정산 확인 시각

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  @Builder.Default
  private TradeStatus status = TradeStatus.COMPLETED; // 체결 상태

  @Column(length = 50)
  private String cancelReason; // 취소 사유 (AccountResponse 이름)

  private LocalDateTime cancelledAt; // 취소 시각

  @Column(precision = 19, scale = TradeScales.SPLIT_RATIO)
  private BigDecimal splitRatio; // 분할로 맞춘 비율 누적(분할 뒤 주식 수 ÷ 처음 주식 수)

  @Column(precision = 15, scale = TradeScales.QUANTITY)
  private BigDecimal preSplitQuantity; // 분할로 맞추기 전 처음 수량

  @Column(precision = 19, scale = TradeScales.PRICE)
  private BigDecimal preSplitPrice; // 분할로 맞추기 전 처음 체결가

  private LocalDateTime splitAppliedAt; // 마지막으로 분할을 반영한 시각

  // 새 체결(매수는 정산을 기다리는 대기, 매도는 바로 완료)
  public static Trade place(OrderCommand order, LocalDate tradeDate, BigDecimal price, BigDecimal fee,
                            BigDecimal totalAmount, LocalDateTime at) {
    return Trade.builder()
      .userId(order.userId())
      .accountId(order.accountId())
      .symbol(order.symbol())
      .tradeType(order.tradeType())
      .quantity(order.quantity())
      .price(price)
      .priceType(order.priceType())
      .totalAmount(totalAmount)
      .fee(fee)
      .tradeDate(tradeDate)
      .executedAt(at)
      .status(order.tradeType() == TradeType.BUY ? TradeStatus.PENDING : TradeStatus.COMPLETED)
      .build();
  }

  // 보유 · 수익 계산에 들어가는 체결인지(완료된 것만)
  public boolean countsInHoldings() {
    return this.status == TradeStatus.COMPLETED;
  }

  // 정산됨 반영(대기 매수는 완료, 완료된 매도는 처음 받은 정산 시각만 남김)
  public Settlement settle(LocalDateTime at) {
    if (this.status == TradeStatus.PENDING) {
      this.status = TradeStatus.COMPLETED;
      markSettled(at);
      return Settlement.BUY_COMPLETED;
    }
    if (this.tradeType == TradeType.SELL && this.status == TradeStatus.COMPLETED) {
      markSettled(at);
      return Settlement.SELL_ACKNOWLEDGED;
    }
    return Settlement.IGNORED;
  }

  private void markSettled(LocalDateTime at) {
    if (this.settledAt == null) {
      this.settledAt = at;
    }
  }

  // 잔액 반영 실패로 취소(이미 취소됐으면 처음 사유 · 시각 그대로)
  public Cancellation cancel(String reason, LocalDateTime at) {
    if (this.status == TradeStatus.CANCELLED) {
      return Cancellation.ALREADY_CANCELLED;
    }
    Cancellation result = countsInHoldings() ? Cancellation.WAS_COUNTED : Cancellation.WAS_PENDING;
    this.status = TradeStatus.CANCELLED;
    this.cancelReason = reason;
    this.cancelledAt = at;
    return result;
  }

  // 수량을 분할 뒤 수량으로, 체결가를 분할 비율로 나눈 값으로 바꿈(처음 수량 · 체결가는 첫 분할 때 한 번, 총액 · 수수료는 그대로)
  public void applySplit(BigDecimal ratio, BigDecimal splitQuantity, LocalDateTime at) {
    if (this.preSplitQuantity == null) {
      this.preSplitQuantity = this.quantity;
      this.preSplitPrice = this.price;
    }
    this.quantity = splitQuantity;
    this.splitAppliedAt = at;
    this.price = this.price.divide(ratio, TradeScales.PRICE, RoundingMode.HALF_UP);
    this.splitRatio = (this.splitRatio == null ? BigDecimal.ONE : this.splitRatio).multiply(ratio)
      .setScale(TradeScales.SPLIT_RATIO, RoundingMode.HALF_UP);
  }
}
