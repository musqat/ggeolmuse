package com.muscat.user.domain.account.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.user.domain.account.entity.Account;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("계좌 응답 변환")
class AccountResponseDtoTest {

  @Test
  @DisplayName("계좌 요약 · 상세는 잔액과 수수료율을 그대로 옮긴다")
  void summaryAndDetail() {
    LocalDateTime createdAt = LocalDateTime.of(2026, 10, 1, 9, 0);
    Account account = Account.builder().id(3L).accountName("연습").accountNumber("ACC0000000000001")
      .balanceKrw(new BigDecimal("150000")).balanceUsd(new BigDecimal("12.50"))
      .avgExchangeRate(new BigDecimal("1300")).totalExchangedKrw(new BigDecimal("16250"))
      .commissionRate(new BigDecimal("0.001")).slippageRate(new BigDecimal("0.002")).build();
    ReflectionTestUtils.setField(account, "createdAt", createdAt);

    assertThat(AccountSummaryDto.from(account)).isEqualTo(new AccountSummaryDto(3L, "연습", "ACC0000000000001",
      new BigDecimal("0.001"), new BigDecimal("0.002"), new BigDecimal("12.50"), new BigDecimal("150000"), createdAt));
    assertThat(AccountResponseDto.from(account)).isEqualTo(new AccountResponseDto(3L, "연습", "ACC0000000000001", createdAt,
      new BigDecimal("150000"), new BigDecimal("12.50"), new BigDecimal("1300"), new BigDecimal("16250"),
      new BigDecimal("0.001"), new BigDecimal("0.002")));
  }
}
