package com.muscat.trade.domain.dto.market;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// market-data 시세 고정 파일(backend/contracts/market-internal)을 MarketServiceClient 의 반환 타입으로 읽음
@DisplayName("market-data 시세 · 분할 · 환율 계약(trade)")
class MarketQuoteContractTest {

  private static final Path CONTRACTS = Path.of("..", "contracts", "market-internal");
  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("주문 체결가가 쓰는 하루 캔들은 날짜 · 시가 · 고가 · 저가 · 종가를 읽는다")
  void ohlc() throws Exception {
    StockPriceDto candle = mapper.readValue(Files.readString(CONTRACTS.resolve("ohlc.json")), StockPriceDto.class);

    assertThat(candle.date()).isEqualTo(LocalDate.of(2026, 11, 27));
    assertThat(candle.openPrice()).isEqualByComparingTo("227.13");
    assertThat(candle.highPrice()).isEqualByComparingTo("231.05");
    assertThat(candle.lowPrice()).isEqualByComparingTo("226.41");
    assertThat(candle.closePrice()).isEqualByComparingTo("230.12");
    assertThat(candle.available()).isTrue();
  }

  @Test
  @DisplayName("여러 종목 현재가는 종목 코드마다 가격 · 전일 종가 · 날짜 · 사용 가능을 읽는다")
  void prices() throws Exception {
    Map<String, StockPriceDto> prices = mapper.readValue(Files.readString(CONTRACTS.resolve("prices.json")),
      new TypeReference<>() {
      });

    assertThat(prices).containsOnlyKeys("AAPL");
    StockPriceDto price = prices.get("AAPL");
    assertThat(price.currentPrice()).isEqualByComparingTo("230.12");
    assertThat(price.previousClose()).isEqualByComparingTo("228.47");
    assertThat(price.date()).isEqualTo(LocalDate.of(2026, 11, 30));
    assertThat(price.available()).isTrue();
  }

  @Test
  @DisplayName("분할은 날짜 · 비율을 읽는다")
  void splits() throws Exception {
    List<SplitDto> splits = mapper.readValue(Files.readString(CONTRACTS.resolve("splits.json")), new TypeReference<>() {
    });

    assertThat(splits).hasSize(1);
    assertThat(splits.getFirst().date()).isEqualTo("2024-06-10");
    assertThat(splits.getFirst().ratio()).isEqualByComparingTo("10");
  }

  @Test
  @DisplayName("날짜별 환율은 날짜 문자열마다 환율을 읽는다")
  void fxBulk() throws Exception {
    Map<String, BigDecimal> rates = mapper.readValue(Files.readString(CONTRACTS.resolve("fx-bulk.json")),
      new TypeReference<>() {
      });

    assertThat(rates).containsOnlyKeys("2026-11-27", "2026-11-30");
    assertThat(rates.get("2026-11-30")).isEqualByComparingTo("1468.5");
  }
}
