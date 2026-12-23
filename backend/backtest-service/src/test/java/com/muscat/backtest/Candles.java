package com.muscat.backtest;

import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;

// 테스트용 일봉: 시가 · 고가 · 저가 · 수정 종가를 종가에 맞춘 일봉과 값을 따로 주는 일봉
public final class Candles {

  private Candles() {}

  // 종목을 보지 않는 테스트의 하루 종가
  public static OHLCPriceDto candle(LocalDate date, String close) {
    return candle("AAPL", date, close);
  }

  public static OHLCPriceDto candle(String symbol, LocalDate date, String close) {
    return adjusted(symbol, date, close, close);
  }

  // 시세를 못 받은 날까지 고르는 하루 종가
  public static OHLCPriceDto candle(String symbol, LocalDate date, String close, boolean available) {
    BigDecimal price = new BigDecimal(close);
    return new OHLCPriceDto(symbol, date, price, price, price, price, price, 1_000L, "USD", available);
  }

  // 종가와 수정 종가가 다른 일봉(수정 종가가 null 이면 그 칸 없음)
  public static OHLCPriceDto adjusted(String symbol, LocalDate date, String close, String adjustedClose) {
    BigDecimal price = new BigDecimal(close);
    return new OHLCPriceDto(symbol, date, price, price, price, price, number(adjustedClose), 1_000L, "USD", true);
  }

  // 시가 · 종가만 정하고 고가 · 저가를 둘에 맞춘 일봉
  public static OHLCPriceDto openClose(String symbol, LocalDate date, String open, String close) {
    BigDecimal o = new BigDecimal(open);
    BigDecimal c = new BigDecimal(close);
    return new OHLCPriceDto(symbol, date, o, o.max(c), o.min(c), c, c, 1_000L, "USD", true);
  }

  // 시가 · 고가 · 저가 · 종가를 다 정한 일봉(null 이면 그 칸 없음, 수정 종가는 종가)
  public static OHLCPriceDto bar(String symbol, LocalDate date, String open, String high, String low, String close) {
    return new OHLCPriceDto(symbol, date, number(open), number(high), number(low), number(close), number(close), 1_000L,
      "USD", true);
  }

  private static BigDecimal number(String value) {
    return value == null ? null : new BigDecimal(value);
  }
}
