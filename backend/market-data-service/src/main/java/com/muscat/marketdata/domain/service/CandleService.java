package com.muscat.marketdata.domain.service;

import com.muscat.marketdata.common.enums.StockSort;
import com.muscat.marketdata.domain.dto.OHLCPriceDto;
import com.muscat.marketdata.domain.dto.SplitDto;
import com.muscat.marketdata.domain.dto.StockPriceDto;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

// 캔들(OHLC) · 현재가 조회
public interface CandleService {

  OHLCPriceDto getOHLCPrice(String symbol, LocalDate date);

  // 일자별 캔들 · 배당수익률 정렬 순서 캐시를 모두 비움
  void evictCandleCaches();

  // 받은 종목 · 날짜만 일자별 캔들 캐시에서 비움(날짜가 많으면 일자별 캐시 전체)
  void evictOhlc(String symbol, Collection<LocalDate> dates);

  // 배당수익률 정렬 순서 캐시만 비움
  void evictDividendYieldOrder();

  List<OHLCPriceDto> getOHLCPriceRange(String symbol, LocalDate startDate, LocalDate endDate);

  // 시작일부터 난 분할(날짜 순)
  List<SplitDto> getSplits(String symbol, LocalDate from);

  // 최신 캔들과 전일 대비 변화율
  StockPriceDto getCurrentPrice(String symbol);

  // 여러 종목 현재가(못 받은 종목은 빠짐)
  Map<String, StockPriceDto> getCurrentPrices(List<String> symbols);

  List<OHLCPriceDto> getMultipleOHLCPrices(List<String> symbols, LocalDate startDate,
                                           LocalDate endDate);

  // 시가총액 · 배당수익률 순 페이지(assetType 은 null · ALL · EQUITY · ETF)
  Page<StockPriceDto> getAllStocksWithPrices(
    Pageable pageable,
    String direction,
    String assetType,
    StockSort sort);
}
