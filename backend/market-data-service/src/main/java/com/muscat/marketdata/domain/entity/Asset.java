package com.muscat.marketdata.domain.entity;

import com.muscat.marketdata.common.enums.InactiveReason;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.*;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "asset")
public class Asset {

  // 지수 자산 유형(공개 목록 · 상장 폐지 · 시가총액 · 배당 수집 대상 아님)
  public static final String INDEX_TYPE = "INDEX";

  @Id
  @Column(name = "symbol", nullable = false, length = 16)
  private String symbol;

  @Column(name = "name", nullable = false, length = 256)
  private String name;

  @Column(name = "country", nullable = false, length = 3)
  private String country;  // 국가 코드: KR, US

  @Column(name = "currency", nullable = false, length = 3)
  private String currency; // 통화 코드: KRW, USD

  @Column(name = "asset_type", nullable = false, length = 16)
  private String assetType; // 자산 유형: EQUITY, ETF, INDEX

  @Column(name = "market_cap")
  private Long marketCap; // 시가총액 (BIGINT, no decimal precision needed)

  @Column(name = "active", nullable = false)
  @Builder.Default
  private Boolean active = true; // 상장 여부 (true: 상장, false: 상장폐지)

  @Column(name = "delisted_date")
  private LocalDate delistedDate; // 상장폐지일

  // ===== 최신 캔들 비정규화 (요약 조회 성능용) =====
  // 캔들 저장 때 최신가를 여기에 두어 summary 는 asset 테이블만 조회(candle 2967만 행에서 매번 찾으면 느림)

  @Column(name = "latest_close", precision = 19, scale = 8)
  private BigDecimal latestClose; // 최신 종가

  @Column(name = "latest_date")
  private LocalDate latestDate; // 최신 캔들 날짜

  // 1970 부터 전 기간을 받았을 때 받은 봉 중 가장 최근 날짜(V8, 분할 찾기가 이 날짜 뒤의 분할만 봄)
  @Column(name = "full_history_through")
  private LocalDate fullHistoryThrough;

  // 상장 목록이 준 이름(V12, 손으로 고친 이름과 구분)
  @Column(name = "source_name", length = 256)
  private String sourceName;

  // 비활성 까닭(V22, 활성이면 null)
  @Enumerated(EnumType.STRING)
  @Column(name = "inactive_reason", length = 16)
  private InactiveReason inactiveReason;

  // 상장폐지(상장 여부를 끄고 폐지일을 남김)
  public void delist(LocalDate date) {
    this.active = false;
    this.delistedDate = date;
    this.inactiveReason = InactiveReason.DELISTED;
  }

  // 관리자 삭제(상장폐지 탭에 남기되 08:00 되살리기 대상에서 빠짐)
  public void deleteByAdmin(LocalDate date) {
    this.active = false;
    this.delistedDate = date;
    this.inactiveReason = InactiveReason.ADMIN_DELETED;
  }

  // 공급원 일봉이 끊겨 내림(상장폐지 탭에 남기되 08:00 되살리기 대상에서 빠짐)
  public void delistForNoCandles(LocalDate date) {
    this.active = false;
    this.delistedDate = date;
    this.inactiveReason = InactiveReason.NO_CANDLES;
  }

  // 이름 규칙 · 거래량 기준 등으로 비활성(폐지일은 그대로)
  public void deactivate(InactiveReason reason) {
    this.active = false;
    this.inactiveReason = reason;
  }

  // 다시 상장(폐지일 · 비활성 까닭을 지움)
  public void restore() {
    this.active = true;
    this.delistedDate = null;
    this.inactiveReason = null;
  }

  public void rename(String name) {
    this.name = name;
  }

  // 공급원 목록의 이름 · 종류를 따름
  public void followListing(String name, String assetType) {
    this.name = name;
    this.assetType = assetType;
  }

  // 공급원이 준 이름(관리자가 바꾼 이름과 가르는 기준)
  public void recordSourceName(String sourceName) {
    this.sourceName = sourceName;
  }

  public void updateLatestClose(BigDecimal close, LocalDate date) {
    this.latestClose = close;
    this.latestDate = date;
  }

  // 전 기간 일봉을 받은 마지막 봉 날짜
  public void markFullHistoryThrough(LocalDate date) {
    this.fullHistoryThrough = date;
  }

  public void updateMarketCap(Long marketCap) {
    this.marketCap = marketCap;
  }
}
