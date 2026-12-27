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

  private static final String ETF_TYPE = "ETF";

  // 마지막 일봉 뒤 이 일수가 지나면 일봉이 끊긴 종목
  private static final int STALE_DAYS = 30;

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

  public boolean isListed() {
    return Boolean.TRUE.equals(active);
  }

  public boolean isIndex() {
    return INDEX_TYPE.equals(assetType);
  }

  public boolean isEtf() {
    return ETF_TYPE.equals(assetType);
  }

  // 상장 목록을 따르는 종목(관리자가 손으로 넣었거나 되살린 종목은 아님)
  public boolean isFromListing() {
    return sourceName != null;
  }

  // 상장폐지(상장 여부를 끄고 폐지일을 남김)
  public void delist(LocalDate date) {
    close(date, InactiveReason.DELISTED);
  }

  // 관리자 삭제(상장폐지 탭에 남기되 08:00 되살리기 대상에서 빠짐)
  public void deleteByAdmin(LocalDate date) {
    close(date, InactiveReason.ADMIN_DELETED);
  }

  // 공급원 일봉이 끊겨 내림(상장폐지 탭에 남기되 08:00 되살리기 대상에서 빠짐)
  public void delistForNoCandles(LocalDate date) {
    close(date, InactiveReason.NO_CANDLES);
  }

  private void close(LocalDate date, InactiveReason reason) {
    this.active = false;
    this.delistedDate = date;
    this.inactiveReason = reason;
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

  // 관리자 복구(목록 이름을 지워 이름 규칙 · 목록에서 빠짐으로 다시 내리지 않음, 거른 목록에 있으면 다음 확인 때 목록 이름이 다시 채워짐)
  public void restoreByAdmin() {
    restore();
    this.sourceName = null;
  }

  // 상장 목록에 다시 나오면 되살릴 종목(폐지일 없이 꺼 둔 종목 · 관리자가 지운 종목 · 일봉이 끊긴 종목은 아님)
  public boolean isRelistable() {
    return !isListed() && delistedDate != null
      && inactiveReason != InactiveReason.ADMIN_DELETED && !isClosedForNoCandles();
  }

  // 일봉이 끊겨 내린 종목
  public boolean isClosedForNoCandles() {
    return inactiveReason == InactiveReason.NO_CANDLES;
  }

  // 마지막 일봉이 오래된 활성 종목(일봉이 없던 종목은 아님)
  public boolean hasStaleCandles(LocalDate today) {
    return isListed() && latestDate != null && isStale(latestDate, today);
  }

  // 일봉 끊김으로 내린 종목에 최근 일봉이 들어오면 되살림(되살렸으면 true)
  public boolean reviveByCandle(LocalDate candleDate, LocalDate today) {
    if (!isClosedForNoCandles() || isStale(candleDate, today)) {
      return false;
    }
    restore();
    return true;
  }

  private static boolean isStale(LocalDate candleDate, LocalDate today) {
    return candleDate.isBefore(today.minusDays(STALE_DAYS));
  }

  public void rename(String name) {
    this.name = name;
  }

  // 상장 목록의 이름이 지난번에 받은 이름과 다른지
  public boolean isRenamedInListing(String listedName) {
    return !listedName.equals(sourceName);
  }

  // 상장 목록의 이름 · 유형을 따름(관리자가 고친 이름이면 목록 이름만 적음, 이름을 바꿨으면 true)
  public boolean followListing(String listedName, String listedType) {
    boolean untouched = sourceName != null && sourceName.equals(name);
    if (untouched) {
      this.name = listedName;
      this.assetType = listedType;
    }
    this.sourceName = listedName;
    return untouched;
  }

  // 저장된 날짜보다 오래되지 않은 일봉이면 최신 종가로 둠(바꿨으면 true)
  public boolean updateLatestClose(BigDecimal close, LocalDate date) {
    if (latestDate != null && date.isBefore(latestDate)) {
      return false;
    }
    this.latestClose = close;
    this.latestDate = date;
    return true;
  }

  // 전 기간 일봉을 받은 마지막 봉 날짜
  public void markFullHistoryThrough(LocalDate date) {
    this.fullHistoryThrough = date;
  }

  public void updateMarketCap(Long marketCap) {
    this.marketCap = marketCap;
  }
}
