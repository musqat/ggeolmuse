package com.muscat.user.domain.account.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.entity.BalanceChange;
import com.muscat.user.domain.account.entity.ExchangeDirection;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

// 거래 로그의 MDC 값이 다음 요청 로그에 안 묻는지(요청 스레드는 재사용)
@DisplayName("거래 · 감사 로그의 MDC 정리")
class AccountLoggerTest {

  private static final List<String> TX_KEYS = List.of("txType", "accountId", "txId", "txStatus");

  private final AccountLogger accountLogger = new AccountLogger();

  @AfterEach
  void clear() {
    MDC.clear();
  }

  private static void assertTxKeysCleared() {
    TX_KEYS.forEach(key -> assertThat(MDC.get(key)).as(key).isNull());
  }

  @Test
  @DisplayName("모든 로그 메서드가 로그를 남긴 뒤 거래 MDC 값을 지우고, 원래 있던 값(traceId)은 남긴다")
  void everyMethod_CleansTransactionMdc() {
    MDC.put("traceId", "trace-1");
    Account account = Account.builder().id(3L).balanceKrw(new BigDecimal("150000"))
      .balanceUsd(new BigDecimal("12.50")).build();
    AccountHistory row = AccountHistory.exchange(account, ExchangeDirection.KRW_TO_USD,
      new BalanceChange(new BigDecimal("-13000"), new BigDecimal("10.00")), new BigDecimal("1300"), "ref-2");

    List<Runnable> calls = List.of(
      () -> accountLogger.logAccountCreation(7L, 3L, "100-1", BigDecimal.ZERO),
      () -> accountLogger.logKrwDeposit(3L, new BigDecimal("50000"), "ref-1"),
      () -> accountLogger.logExchangeStart(3L, ExchangeDirection.KRW_TO_USD, new BigDecimal("13000"), new BigDecimal("1300")),
      () -> accountLogger.logExchangeComplete(ExchangeDirection.KRW_TO_USD, row),
      () -> accountLogger.logInsufficientBalance(3L, "KRW", new BigDecimal("200000"), new BigDecimal("150000")),
      () -> accountLogger.logAbnormalExchangeRate(new BigDecimal("1"), "환전"),
      () -> accountLogger.logLargeTransaction(3L, "KRW_DEPOSIT", new BigDecimal("100000000"), "KRW"),
      () -> accountLogger.logExchangeRateFallback(new BigDecimal("1300"), "시세 서비스 응답 없음"));

    for (Runnable call : calls) {
      call.run();
      assertTxKeysCleared();
      assertThat(MDC.get("traceId")).isEqualTo("trace-1");
    }
  }

  @Test
  @DisplayName("환전이 시작 로그 뒤에 실패해도(완료 로그 없음) 거래 MDC 가 남지 않는다")
  void exchangeStartThenFailure_LeavesNoMdc() {
    accountLogger.logExchangeStart(3L, ExchangeDirection.KRW_TO_USD, new BigDecimal("13000"), new BigDecimal("1300"));

    // 잔액 부족 등으로 완료 로그 없이 끝난 요청(같은 스레드의 다음 요청에 값이 안 묻는지)
    assertTxKeysCleared();
  }
}
