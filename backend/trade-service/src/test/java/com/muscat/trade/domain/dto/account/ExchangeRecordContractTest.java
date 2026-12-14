package com.muscat.trade.domain.dto.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// user 환전 기록 고정 파일(backend/contracts/user-internal/exchanges.json)을 이 서비스의 ExchangeRecordDto 로 읽음
@DisplayName("user 환전 기록 계약(trade)")
class ExchangeRecordContractTest {

  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("환전 한 건의 계좌 · 시각 · 통화 · 금액 · 환율을 읽는다")
  void readsExchange() throws Exception {
    List<ExchangeRecordDto> rows = mapper.readValue(
      Files.readString(Path.of("..", "contracts", "user-internal", "exchanges.json")), new TypeReference<>() {
      });

    assertThat(rows).hasSize(1);
    ExchangeRecordDto row = rows.getFirst();
    assertThat(row.accountId()).isEqualTo(3L);
    assertThat(row.exchangedAt()).isEqualTo(LocalDateTime.of(2024, 9, 2, 10, 15, 30));
    assertThat(row.fromCurrency()).isEqualTo("KRW");
    assertThat(row.toCurrency()).isEqualTo("USD");
    assertThat(row.originalAmount()).isEqualByComparingTo("1300000.00");
    assertThat(row.exchangedAmount()).isEqualByComparingTo("1000.00");
    assertThat(row.exchangeRate()).isEqualByComparingTo("1300");
  }
}
