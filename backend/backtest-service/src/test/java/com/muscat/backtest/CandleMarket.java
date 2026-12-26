package com.muscat.backtest;

import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

// 테스트용 시세: 종목을 보지 않고 정한 일봉 · 배당 · 날짜별 환율을 주는 시세 포트(현재가 · 최신 환율 없음)
public final class CandleMarket implements MarketDataPort {

  private final NavigableMap<LocalDate, OHLCPriceDto> candles = new TreeMap<>();
  private final List<DividendDto> dividends;
  private final Function<LocalDate, BigDecimal> fxRate;

  public CandleMarket(Collection<OHLCPriceDto> candles, List<DividendDto> dividends,
                      Function<LocalDate, BigDecimal> fxRate) {
    candles.forEach(candle -> this.candles.put(candle.date(), candle));
    this.dividends = dividends;
    this.fxRate = fxRate;
  }

  @Override
  public BigDecimal defaultFxRate() {
    return new BigDecimal("1350");
  }

  @Override
  public @Nullable OHLCPriceDto getOHLCPrice(String symbol, String date) {
    return candles.get(LocalDate.parse(date));
  }

  @Override
  public List<OHLCPriceDto> getOHLCPriceRange(String symbol, String startDate, String endDate) {
    return List.copyOf(candles.subMap(LocalDate.parse(startDate), true, LocalDate.parse(endDate), true).values());
  }

  @Override
  public @Nullable StockPriceDto getCurrentPrice(String symbol) {
    return null;
  }

  @Override
  public List<DividendDto> getDividendHistory(String symbol, String startDate, String endDate) {
    return dividends.stream().filter(paid -> !paid.exDate().isBefore(LocalDate.parse(startDate))
      && !paid.exDate().isAfter(LocalDate.parse(endDate))).toList();
  }

  @Override
  public FxRateDto getFxRate(String date) {
    LocalDate day = LocalDate.parse(date);
    return new FxRateDto(day, fxRate.apply(day));
  }

  @Override
  public Map<String, BigDecimal> getBulkFxRates(List<String> dates) {
    return dates.stream().distinct().collect(Collectors.toMap(date -> date, date -> getFxRate(date).rate()));
  }

  @Override
  public @Nullable FxRateDto getLatestFxRate() {
    return null;
  }
}
