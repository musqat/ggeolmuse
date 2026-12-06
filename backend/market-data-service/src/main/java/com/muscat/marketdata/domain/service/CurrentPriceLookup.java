package com.muscat.marketdata.domain.service;

import com.muscat.marketdata.domain.dto.StockPriceDto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 여러 종목 현재가(종목마다 캐시를 거치고, 못 받은 종목은 빠짐)
@Slf4j
@Component
@RequiredArgsConstructor
public class CurrentPriceLookup {

  private final CandleService candleService;

  public Map<String, StockPriceDto> findAll(List<String> symbols) {
    Map<String, StockPriceDto> results = new HashMap<>();
    for (String symbol : symbols) {
      String key = symbol.toUpperCase();
      try {
        results.put(key, candleService.getCurrentPrice(key));
      } catch (Exception e) {
        log.warn("현재가 조회 실패: symbol={}, error={}", symbol, e.getMessage());
      }
    }
    return results;
  }
}
