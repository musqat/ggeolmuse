package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 데이터 공급원 이름과 공급원별 소스 인터페이스
public final class MarketDataProvider {

  private MarketDataProvider() {
  }

  /**
   * 일봉 소스
   */
  public interface CandleSource {

    // 공급원에 종목이 없으면 SymbolNotFoundException
    List<Candle> fetchDailyAdjusted(String symbol, LocalDate from, LocalDate to);

    // 지수 표기(^GSPC 등)도 받는지
    default boolean coversIndexes() {
      return true;
    }
  }

  /**
   * 배당 소스
   */
  public interface DividendSource {

    List<DividendDto> fetchDividends(String symbol, LocalDate from, LocalDate to);
  }

  // 상장 종목 목록(isCapped 는 상한으로 목록 앞부분만 받는지)
  public interface ListingSource {

    List<Asset> fetch();

    boolean isCapped();
  }

  // 종목 하나의 상세(미리보기 · 등록, AlphaVantage 는 OVERVIEW, Yahoo 는 chart meta)
  public interface AssetInfoSource {
    Asset getAsset(String symbol);
  }

  // 종목별 시가총액(찾은 종목만, AlphaVantage 는 종목마다 OVERVIEW, Yahoo 는 SEC 주식 수 × 최근 종가)
  public interface MarketCapSource {
    MarketCaps fetchMarketCaps(List<Asset> assets);
  }

  // 찾은 시가총액 · 시가총액이 없는 종목(발행사 값을 붙일 수 없는 회사채 · 우선주 · 지수증권) · 공시 주식 수로 계산한 종목의 주식 수 기준일
  public record MarketCaps(Map<String, Long> found, Set<String> none, Map<String, LocalDate> sharesAsOf) {

    public static MarketCaps of(Map<String, Long> found) {
      return new MarketCaps(found, Set.of(), Map.of());
    }
  }

  /**
   * 환율 소스
   */
  public interface FxSource {

    Optional<BigDecimal> fetchFx(LocalDate date);

    // 전 기간을 한 번에 받을 수 있는 공급원만 채움(비면 날짜마다 받음)
    default Map<LocalDate, BigDecimal> fetchAll() {
      return Map.of();
    }
  }

}
