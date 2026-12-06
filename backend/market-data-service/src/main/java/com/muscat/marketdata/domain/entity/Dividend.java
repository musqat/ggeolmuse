package com.muscat.marketdata.domain.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.*;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "dividend",
  uniqueConstraints = @UniqueConstraint(columnNames = {"symbol", "ex_date"}),
  indexes = {
    @Index(name = "idx_dividend_ex_date", columnList = "ex_date")
  })
public class Dividend {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "symbol", nullable = false, length = 16)
  private String symbol;

  @Column(name = "ex_date", nullable = false)
  private LocalDate exDate;

  // 주당 배당금액
  @Column(name = "amount", precision = 24, scale = 8, nullable = false)
  private BigDecimal amount;

  // 배당 통화 (기본값: USD)
  @Column(name = "currency", length = 3, nullable = false)
  @Builder.Default
  private String currency = "USD";

  // 공급원이 고친 주당 배당금액으로 바꿈
  public void correctAmount(BigDecimal amount) {
    this.amount = amount;
  }
}
