package com.muscat.trade.domain.port;

import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import com.muscat.trade.domain.dto.market.DividendDto;
import com.muscat.trade.domain.dto.market.SplitDto;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

// 주문 · 보유 · 배당 · 분할 처리의 시세 · 환율 · 배당 · 분할 조회 포트
public interface MarketDataPort {

  // 종목마다 현재가(못 받으면 빈 맵)
  Map<String, StockPriceDto> getCurrentPrices(List<String> symbols);

  StockPriceDto getOHLCPrice(String symbol, String date);

  List<DividendDto> getDividends(String symbol, String startDate, String endDate);

  List<OHLCPriceDto> getOHLCPriceRange(String symbol, String startDate, String endDate);

  List<SplitDto> getSplits(String symbol, String startDate);

  // 날짜마다 환율(환율이 있는 날짜만)
  Map<String, BigDecimal> getBulkFxRates(List<String> dates);
}
