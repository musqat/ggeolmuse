package com.muscat.backtest.domain.service.support;

import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * 실행 하나 동안 받은 시세 · 환율 · 배당을 다시 묻지 않는 시세 포트(일봉 구간은 받아 둔 넓은 구간에서 잘라 줌)
 */
public final class RunMarketData implements MarketDataPort {

  // 종목마다 받아 둔 가장 넓은 일봉 구간
  private record Range(LocalDate from, LocalDate to, List<OHLCPriceDto> prices) {
  }

  private final MarketDataPort source;
  private final Map<String, Range> ranges = new HashMap<>();
  private final Map<String, Optional<Object>> answers = new HashMap<>();

  public RunMarketData(MarketDataPort source) {
    this.source = source;
  }

  // 받아 둔 구간이 요청 구간을 덮으면 그 안의 날만, 아니면 새로 받아 더 넓으면 바꿔 둠
  @Override
  public List<OHLCPriceDto> getOHLCPriceRange(String symbol, String startDate, String endDate) {
    LocalDate from = LocalDate.parse(startDate);
    LocalDate to = LocalDate.parse(endDate);
    Range cached = ranges.get(symbol);
    if (cached != null && !cached.from().isAfter(from) && !cached.to().isBefore(to)) {
      return cached.prices().stream().filter(p -> !p.date().isBefore(from) && !p.date().isAfter(to)).toList();
    }
    List<OHLCPriceDto> prices = source.getOHLCPriceRange(symbol, from.toString(), to.toString());
    if (cached == null || (!from.isAfter(cached.from()) && !to.isBefore(cached.to()))) {
      ranges.put(symbol, new Range(from, to, prices));
    }

    return prices;
  }

  @Override
  public BigDecimal defaultFxRate() {
    return Objects.requireNonNull(once("defaultFxRate", source::defaultFxRate));
  }

  @Override
  public @Nullable OHLCPriceDto getOHLCPrice(String symbol, String date) {
    return once("price:" + symbol + ":" + date, () -> source.getOHLCPrice(symbol, date));
  }

  @Override
  public @Nullable StockPriceDto getCurrentPrice(String symbol) {
    return once("current:" + symbol, () -> source.getCurrentPrice(symbol));
  }

  @Override
  public @Nullable List<DividendDto> getDividendHistory(String symbol, String startDate, String endDate) {
    return once("dividends:" + symbol + ":" + startDate + ":" + endDate,
      () -> source.getDividendHistory(symbol, startDate, endDate));
  }

  @Override
  public @Nullable FxRateDto getFxRate(String date) {
    return once("fx:" + date, () -> source.getFxRate(date));
  }

  @Override
  public Map<String, BigDecimal> getBulkFxRates(List<String> dates) {
    return Objects.requireNonNull(once("bulkFx:" + String.join(",", dates), () -> source.getBulkFxRates(dates)));
  }

  @Override
  public @Nullable FxRateDto getLatestFxRate() {
    return once("latestFx", source::getLatestFxRate);
  }

  // 같은 물음은 처음 답(없음도)을 다시 줌, 실패는 남기지 않음
  @SuppressWarnings("unchecked")
  private <T> @Nullable T once(String key, Supplier<@Nullable T> call) {
    Optional<Object> answer = answers.get(key);
    if (answer == null) {
      answer = Optional.ofNullable(call.get());
      answers.put(key, answer);
    }
    return (T) answer.orElse(null);
  }
}
