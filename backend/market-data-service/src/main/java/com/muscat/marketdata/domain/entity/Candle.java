package com.muscat.marketdata.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "candle",
  uniqueConstraints = @UniqueConstraint(columnNames = {"symbol", "date", "currency"}),
  indexes = {
    @Index(name = "idx_candle_symbol_date_desc", columnList = "symbol,date DESC")
  })
public class Candle {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "symbol", nullable = false, length = 16)
  private String symbol;

  @Column(name = "date", nullable = false)
  private LocalDate date;

  @Column(name = "currency", nullable = false, length = 3)
  private String currency;

  // ===== OHLCV 데이터 (시가, 고가, 저가, 종가, 거래량) =====

  // 역분할이 쌓인 종목은 조정된 과거가가 10^11 을 넘어 가격 다섯은 24자리로 둔다(V6)
  @Column(name = "open", precision = 24, scale = 8)
  private BigDecimal open;

  @Column(name = "high", precision = 24, scale = 8)
  private BigDecimal high;

  @Column(name = "low", precision = 24, scale = 8)
  private BigDecimal low;

  @Column(name = "close", precision = 24, scale = 8)
  private BigDecimal close;

  @Column(name = "volume")
  private Long volume;

  // ===== 백테스트용 보정 필드들 =====

  @Column(name = "adjusted_close", precision = 24, scale = 8, nullable = false)
  private BigDecimal adjustedClose;

  @Column(name = "dividend_amount", precision = 19, scale = 8, nullable = false)
  @Builder.Default
  private BigDecimal dividendAmount = BigDecimal.ZERO;

  @Column(name = "split_coefficient", precision = 19, scale = 8, nullable = false)
  @Builder.Default
  private BigDecimal splitCoefficient = BigDecimal.ONE;

  // 수정 종가가 비면 종가로 채움
  public void fillAdjustedCloseFromClose() {
    if (adjustedClose == null && close != null) {
      adjustedClose = close;
    }
  }

  // 같은 날 새로 받은 봉의 값으로 덮어씀(종목 · 날짜 · 통화는 그대로)
  public void overwriteValues(Candle source) {
    this.open = source.open;
    this.high = source.high;
    this.low = source.low;
    this.close = source.close;
    this.volume = source.volume;
    this.adjustedClose = source.adjustedClose;
    this.dividendAmount = source.dividendAmount;
    this.splitCoefficient = source.splitCoefficient;
  }
}
