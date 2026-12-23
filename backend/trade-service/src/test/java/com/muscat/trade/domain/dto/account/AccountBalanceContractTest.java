package com.muscat.trade.domain.dto.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// user 주문용 잔액 고정 파일(backend/contracts/user-internal/balance.json)을 이 서비스의 AccountBalanceDto 로 읽음
@DisplayName("user 주문용 잔액 계약(trade)")
class AccountBalanceContractTest {

  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("USD 잔액 · 수수료율 · 슬리피지율을 읽는다")
  void readsBalance() throws Exception {
    AccountBalanceDto balance = mapper.readValue(
      Files.readString(Path.of("..", "contracts", "user-internal", "balance.json")), AccountBalanceDto.class);

    assertThat(balance.getBalanceUsd()).isEqualByComparingTo("1234.56");
    assertThat(balance.getCommissionRate()).isEqualByComparingTo("0.001");
    assertThat(balance.getSlippageRate()).isEqualByComparingTo("0.0005");
  }
}
