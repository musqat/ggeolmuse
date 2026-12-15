package com.muscat.backtest.domain.entity;

import com.muscat.backtest.common.enums.type.BacktestMode;
import com.muscat.backtest.common.enums.type.BacktestType;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "backtest_history")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BacktestHistory {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = true)
  private String userId; // 사용자 ID (null 가능 - 비로그인 사용자)

  @Column(nullable = false)
  @Enumerated(EnumType.STRING)
  private BacktestType backtestType;

  @Column(length = 30)
  @Enumerated(EnumType.STRING)
  private BacktestMode backtestMode; // 백테스트 모드(옛 이력은 null)

  @Column(columnDefinition = "TEXT")
  private String requestParams; // 요청 파라미터 (JSON 형태)

  @Column(length = 20)
  private String fxRateMode; // 환율 설정 모드: "auto" 또는 "manual"

  @Column(precision = 14, scale = 2)
  private BigDecimal totalReturnPercent; // 총 수익률(%, 옛 이력은 null)

  @Column(precision = 20, scale = 2)
  private BigDecimal finalAssetKrw; // 최종 자산(원)

  @Column(precision = 10, scale = 2)
  private BigDecimal cagr; // 연평균 수익률(%, 원화 기준)

  @Column(precision = 10, scale = 2)
  private BigDecimal mdd; // 최대 낙폭(%, 원화 기준)

  @Column(length = 20)
  private String source; // 설정을 가져온 곳(recommend 등, 직접 넣었으면 null)

  @CreationTimestamp
  @Column(nullable = false, updatable = false)
  private LocalDateTime createdAt; // 백테스팅 실행일시

}
