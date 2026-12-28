package com.muscat.backtest;

import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

// 테스트용 시세: 종목 하나만 다른 시세 포트에서 받고 나머지 종목 · 환율은 기본 시세 포트에서 받음
public record SymbolMarket(MarketDataPort others, String symbol, MarketDataPort own) implements MarketDataPort {

  private MarketDataPort of(String asked) {
    return symbol.equals(asked) ? own : others;
  }

  @Override
  public BigDecimal defaultFxRate() {
    return others.defaultFxRate();
  }

  @Override
  public @Nullable OHLCPriceDto getOHLCPrice(String asked, String date) {
    return of(asked).getOHLCPrice(asked, date);
  }

  @Override
  public List<OHLCPriceDto> getOHLCPriceRange(String asked, String startDate, String endDate) {
    return of(asked).getOHLCPriceRange(asked, startDate, endDate);
  }

  @Override
  public @Nullable StockPriceDto getCurrentPrice(String asked) {
    return of(asked).getCurrentPrice(asked);
  }

  @Override
  public @Nullable List<DividendDto> getDividendHistory(String asked, String startDate, String endDate) {
    return of(asked).getDividendHistory(asked, startDate, endDate);
  }

  @Override
  public @Nullable FxRateDto getFxRate(String date) {
    return others.getFxRate(date);
  }

  @Override
  public Map<String, BigDecimal> getBulkFxRates(List<String> dates) {
    return others.getBulkFxRates(dates);
  }

  @Override
  public @Nullable FxRateDto getLatestFxRate() {
    return others.getLatestFxRate();
  }
}
