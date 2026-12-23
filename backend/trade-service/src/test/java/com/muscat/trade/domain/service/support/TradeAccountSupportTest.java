package com.muscat.trade.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.common.logging.TradeLogger;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.port.AccountPort;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("주문의 계좌 잔액 조회 · 검증")
class TradeAccountSupportTest {

  private final AccountPort accountPort = mock(AccountPort.class);
  private final TradeLogger tradeLogger = mock(TradeLogger.class);
  private final TradeAccountSupport tradeAccountSupport = new TradeAccountSupport(accountPort, tradeLogger);

  @Nested
  @DisplayName("계좌 잔액 조회")
  class AccountBalance {

    @Test
    @DisplayName("사용자 서비스가 준 잔액을 돌려준다")
    void returnsBalance() {
      AccountBalanceDto balance = AccountBalanceDto.builder().balanceUsd(new BigDecimal("12.50")).build();
      given(accountPort.getAccountBalance(20L, "user-1")).willReturn(balance);

      assertThat(tradeAccountSupport.getAccountBalance(20L, "user-1")).isSameAs(balance);
    }

    @Test
    @DisplayName("응답이 비면 계좌 없음(404)이다")
    void nullResponse_AccountNotFound() {
      given(accountPort.getAccountBalance(20L, "user-1")).willReturn(null);

      assertThatThrownBy(() -> tradeAccountSupport.getAccountBalance(20L, "user-1"))
        .isInstanceOf(TradeException.class)
        .hasMessage(TradeResponse.ACCOUNT_NOT_FOUND.getMessage());
    }

    @Test
    @DisplayName("잔액 조회가 낸 오류 코드 예외는 그대로 난다")
    void codedError_PassedThrough() {
      TradeException coded = new TradeException(TradeResponse.USER_SERVICE_ERROR, new RuntimeException("down"));
      given(accountPort.getAccountBalance(20L, "user-1")).willThrow(coded);

      assertThatThrownBy(() -> tradeAccountSupport.getAccountBalance(20L, "user-1")).isSameAs(coded);
    }
  }

  @Nested
  @DisplayName("매수 잔액 검증")
  class BuyBalance {

    private final AccountBalanceDto balance = AccountBalanceDto.builder().balanceUsd(new BigDecimal("100")).build();

    @Test
    @DisplayName("잔액이 모자라면 부족으로 기록하고 막는다")
    void insufficient_LogsAndThrows() {
      assertThatThrownBy(() -> tradeAccountSupport.validateBuyBalance("user-1", "20", new BigDecimal("100.01"), balance))
        .isInstanceOf(TradeException.class)
        .hasMessage(TradeResponse.INSUFFICIENT_BALANCE.getMessage());
      verify(tradeLogger).logBalanceCheck("user-1", "20", new BigDecimal("100.01"), new BigDecimal("100"), false);
    }

    @Test
    @DisplayName("잔액이 딱 맞거나 남으면 충분으로 기록하고 통과한다")
    void sufficient_LogsAndPasses() {
      assertThatCode(() -> tradeAccountSupport.validateBuyBalance("user-1", "20", new BigDecimal("100"), balance))
        .doesNotThrowAnyException();
      verify(tradeLogger).logBalanceCheck("user-1", "20", new BigDecimal("100"), new BigDecimal("100"), true);
      verify(tradeLogger, never()).logBalanceCheck(anyString(), anyString(), any(), any(), eq(false));
    }
  }
}
