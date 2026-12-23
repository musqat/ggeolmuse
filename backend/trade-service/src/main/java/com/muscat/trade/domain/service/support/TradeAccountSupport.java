package com.muscat.trade.domain.service.support;

import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.common.logging.TradeLogger;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.port.AccountPort;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 주문의 계좌 잔액 조회 · 매수 잔액 검증
@Component
@RequiredArgsConstructor
public class TradeAccountSupport {

  private final AccountPort accountPort;
  private final TradeLogger tradeLogger;

  // 그 사용자의 계좌 잔액(빈 응답은 계좌 없음)
  public AccountBalanceDto getAccountBalance(Long accountId, String userId) {
    AccountBalanceDto response = accountPort.getAccountBalance(accountId, userId);
    if (response == null) {
      throw new TradeException(TradeResponse.ACCOUNT_NOT_FOUND);
    }
    return response;
  }

  // 매수 잔액 검증
  public void validateBuyBalance(String userId, String accountId,
                                 BigDecimal totalAmount, AccountBalanceDto accountBalance) {
    if (accountBalance.getBalanceUsd().compareTo(totalAmount) < 0) {
      tradeLogger.logBalanceCheck(userId, accountId, totalAmount,
        accountBalance.getBalanceUsd(), false);
      throw new TradeException(TradeResponse.INSUFFICIENT_BALANCE);
    }
    tradeLogger.logBalanceCheck(userId, accountId, totalAmount,
      accountBalance.getBalanceUsd(), true);
  }
}
