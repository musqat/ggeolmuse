package com.muscat.backtest.domain.dto.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// market-data 환율 고정 파일(backend/contracts/market-internal)을 MarketDataClient 의 반환 타입으로 읽음
@DisplayName("market-data 환율 계약(backtest)")
class FxRateContractTest {

  private static final Path CONTRACTS = Path.of("..", "contracts", "market-internal");
  // 모르는 칸은 넘기고 응답에 없는 기본형 칸은 기본값으로 두는 이 서비스의 JSON 설정과 같게
  private final ObjectMapper mapper = JsonMapper.builder()
    .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
    .build();

  @Test
  @DisplayName("환율은 날짜 · 환율을 읽고 기본 환율로 채운 값이 아니다")
  void fx() throws Exception {
    FxRateDto rate = mapper.readValue(Files.readString(CONTRACTS.resolve("fx.json")), FxRateDto.class);

    assertThat(rate.date()).isEqualTo(LocalDate.of(2026, 11, 30));
    assertThat(rate.rate()).isEqualByComparingTo("1468.5");
    assertThat(rate.defaulted()).isFalse();
  }

  @Test
  @DisplayName("날짜별 환율은 날짜 문자열마다 환율을 읽는다")
  void fxBulk() throws Exception {
    Map<String, BigDecimal> rates = mapper.readValue(Files.readString(CONTRACTS.resolve("fx-bulk.json")),
      new TypeReference<>() {
      });

    assertThat(rates).containsOnlyKeys("2026-11-27", "2026-11-30");
    assertThat(rates.get("2026-11-27")).isEqualByComparingTo("1465.2");
  }
}
