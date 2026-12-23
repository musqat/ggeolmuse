package com.muscat.trade.domain.dto.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// user 배당 정산 고정 파일(backend/contracts/user-internal/dividend-settlements.json)을 이 서비스의 DividendSettlementPageDto 로 읽음
@DisplayName("user 배당 정산 계약(trade)")
class DividendSettlementContractTest {

  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("계좌 · 종목 · 배당락일 · 넣은 금액과 마지막 쪽인지를 읽는다")
  void readsSettlements() throws Exception {
    DividendSettlementPageDto page = mapper.readValue(
      Files.readString(Path.of("..", "contracts", "user-internal", "dividend-settlements.json")),
      DividendSettlementPageDto.class);

    assertThat(page.last()).isTrue();
    assertThat(page.content()).hasSize(1);
    DividendSettlementDto row = page.content().getFirst();
    assertThat(row.accountId()).isEqualTo(20L);
    assertThat(row.symbol()).isEqualTo("AAPL");
    assertThat(row.exDate()).isEqualTo(LocalDate.of(2024, 2, 9));
    assertThat(row.amount()).isEqualByComparingTo("2.03");
  }
}
