package com.muscat.backtest.domain.dto.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// market-data 배당 이력 고정 파일(backend/contracts/market-internal/dividend.json)을 이 서비스의 DividendDto 로 읽음
@DisplayName("market-data 배당 이력 계약(backtest)")
class DividendContractTest {

  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("배당락일 · 주당 배당금을 읽는다")
  void readsDividend() throws Exception {
    List<DividendDto> rows = mapper.readValue(
      Files.readString(Path.of("..", "contracts", "market-internal", "dividend.json")), new TypeReference<>() {
      });

    assertThat(rows).hasSize(1);
    DividendDto row = rows.getFirst();
    assertThat(row.symbol()).isEqualTo("AAPL");
    assertThat(row.exDate()).isEqualTo(java.time.LocalDate.of(2026, 11, 10));
    assertThat(row.paymentDate()).isEqualTo(java.time.LocalDate.of(2026, 11, 13));
    assertThat(row.recordDate()).isEqualTo(java.time.LocalDate.of(2026, 11, 10));
    assertThat(row.amount()).isEqualByComparingTo("0.26");
    assertThat(row.currency()).isEqualTo("USD");
  }
}
