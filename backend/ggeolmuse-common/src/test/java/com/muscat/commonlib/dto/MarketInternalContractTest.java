package com.muscat.commonlib.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// market-data 내부 API 고정 파일(backend/contracts/market-internal)을 trade · backtest · user 가 쓰는 공용 DTO 로 읽음
@DisplayName("market-data 내부 API 계약(공용 DTO)")
class MarketInternalContractTest {

  private static final Path CONTRACTS = Path.of("..", "contracts", "market-internal");
  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("현재가는 종목 · 이름 · 가격 · 날짜 · 통화 · 사용 가능 · 자산 종류를 읽는다")
  void price() throws Exception {
    StockPriceDto price = mapper.readValue(Files.readString(CONTRACTS.resolve("price.json")), StockPriceDto.class);

    assertThat(price.symbol()).isEqualTo("AAPL");
    assertThat(price.name()).isEqualTo("Apple Inc.");
    assertThat(price.currentPrice()).isEqualByComparingTo("230.12");
    assertThat(price.previousClose()).isEqualByComparingTo("228.47");
    assertThat(price.date()).isEqualTo(LocalDate.of(2026, 11, 30));
    assertThat(price.currency()).isEqualTo("USD");
    assertThat(price.available()).isTrue();
    assertThat(price.assetType()).isEqualTo("STOCK");
  }

  @Test
  @DisplayName("기간 캔들은 날짜 · 시가 · 고가 · 저가 · 종가 · 수정 종가 · 거래량 · 통화를 읽는다")
  void ohlcRange() throws Exception {
    List<OHLCPriceDto> candles = mapper.readValue(Files.readString(CONTRACTS.resolve("ohlc-range.json")),
      new TypeReference<>() {
      });

    assertThat(candles).hasSize(2);
    OHLCPriceDto first = candles.getFirst();
    assertThat(first.date()).isEqualTo(LocalDate.of(2026, 11, 27));
    assertThat(List.of(first.openPrice(), first.highPrice(), first.lowPrice(), first.closePrice(), first.adjustedClose()))
      .usingElementComparator(BigDecimal::compareTo)
      .containsExactly(new BigDecimal("227.13"), new BigDecimal("231.05"), new BigDecimal("226.41"), new BigDecimal("230.12"),
        new BigDecimal("230.12"));
    assertThat(first.volume()).isEqualTo(51234000L);
    assertThat(first.currency()).isEqualTo("USD");
  }

  @Test
  @DisplayName("하루 캔들은 날짜 · 시가 · 고가 · 저가 · 종가 · 수정 종가를 읽는다")
  void ohlc() throws Exception {
    OHLCPriceDto candle = mapper.readValue(Files.readString(CONTRACTS.resolve("ohlc.json")), OHLCPriceDto.class);

    assertThat(candle.date()).isEqualTo(LocalDate.of(2026, 11, 27));
    assertThat(candle.openPrice()).isEqualByComparingTo("227.13");
    assertThat(candle.highPrice()).isEqualByComparingTo("231.05");
    assertThat(candle.lowPrice()).isEqualByComparingTo("226.41");
    assertThat(candle.closePrice()).isEqualByComparingTo("230.12");
    assertThat(candle.adjustedClose()).isEqualByComparingTo("229.87");
    assertThat(candle.available()).isTrue();
  }

  @Test
  @DisplayName("환율은 날짜 · 환율을 읽는다")
  void fx() throws Exception {
    FxRateDto rate = mapper.readValue(Files.readString(CONTRACTS.resolve("fx.json")), FxRateDto.class);

    assertThat(rate.date()).isEqualTo(LocalDate.of(2026, 11, 30));
    assertThat(rate.rate()).isEqualByComparingTo("1468.5");
  }

  @Test
  @DisplayName("환율 최저 · 최고는 값과 날짜를 읽는다")
  void fxRange() throws Exception {
    FxRateRangeDto range = mapper.readValue(Files.readString(CONTRACTS.resolve("fx-range.json")), FxRateRangeDto.class);

    assertThat(range.min()).isEqualByComparingTo("1053.37");
    assertThat(range.minDate()).isEqualTo(LocalDate.of(2018, 4, 3));
    assertThat(range.max()).isEqualByComparingTo("1554.4");
    assertThat(range.maxDate()).isEqualTo(LocalDate.of(2026, 7, 2));
  }
}
