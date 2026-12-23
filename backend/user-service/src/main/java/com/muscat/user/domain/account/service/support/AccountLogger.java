package com.muscat.user.domain.account.service.support;

import com.muscat.commonlib.util.Amounts;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.entity.ExchangeDirection;
import java.math.BigDecimal;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class AccountLogger {

  private static final org.slf4j.Logger USER_TX_LOG = LoggerFactory.getLogger("USER_TRANSACTION");
  private static final org.slf4j.Logger USER_AUDIT_LOG = LoggerFactory.getLogger("USER_AUDIT");

  // MDC 키 상수
  private static final String TX_TYPE = "txType";
  private static final String ACCOUNT_ID = "accountId";
  private static final String TX_ID = "txId";
  private static final String TX_STATUS = "txStatus";

  // 거래 상태 상수
  private static final String SUCCESS = "SUCCESS";
  private static final String STARTED = "STARTED";
  private static final String REJECTED = "REJECTED";
  private static final String WARNING = "WARNING";

  // 계좌 생성 로그
  public void logAccountCreation(Long userId, Long accountId, String accountNumber, BigDecimal initialAmount) {
    executeWithMDC("ACCOUNT_CREATE", accountId, SUCCESS, null,
      () -> USER_AUDIT_LOG.info("계좌 생성: 사용자={}, 계좌={}, 번호={}, 초기금액={}원",
        userId, accountId, accountNumber, initialAmount));
  }

  // KRW 입금 로그
  public void logKrwDeposit(Long accountId, BigDecimal amount, String referenceId) {
    executeWithMDC("KRW_DEPOSIT", accountId, SUCCESS, referenceId,
      () -> USER_TX_LOG.info("KRW 입금: 계좌={}, 금액={}원, 참조ID={}",
        accountId, amount, referenceId));
  }

  // 환전 시작 로그
  public void logExchangeStart(Long accountId, ExchangeDirection direction, BigDecimal amount, BigDecimal exchangeRate) {
    // MDC 는 남긴 뒤 바로 지움(시작에서 남겨 두면 환전이 중간에 실패할 때 다음 요청 로그에 묻음)
    executeWithMDC(direction.name(), accountId, STARTED, null,
      () -> USER_TX_LOG.info("환전 시작: 계좌={}, {} {}→{}, 환율={}",
        accountId, amount, direction.getFrom(), direction.getTo(), exchangeRate));
  }

  // 환전 완료 로그
  public void logExchangeComplete(ExchangeDirection direction, AccountHistory row) {
    Account account = row.getAccount();
    Long accountId = account.getId();

    executeWithMDC(direction.name(), accountId, SUCCESS, row.getReferenceId(), () -> {
      USER_TX_LOG.info("환전 완료 - 계좌: {}, 환전: {} {} → {} {} | 환율: {} | 수수료: 0원 KRW (0.000%), 참조ID: {}",
        accountId,
        Amounts.formatAmount(row.getOriginalAmount(), row.getFromCurrency()), row.getFromCurrency(),
        Amounts.formatAmount(row.getAmount(), row.getToCurrency()), row.getToCurrency(),
        row.getExchangeRate(), row.getReferenceId());

      USER_TX_LOG.info("환전 후 잔액 - 계좌: {}, KRW: {}원, USD: ${}",
        accountId, account.getBalanceKrw(), account.getBalanceUsd());

      if (hasUsdPosition(account)) {
        USER_TX_LOG.info("포지션 정보 - 계좌: {}, 평균환율: {}, 누적환전: {}원",
          accountId, account.getAvgExchangeRate(), account.getTotalExchangedKrw());
      }
    });
  }

  // 잔액 부족 로그
  public void logInsufficientBalance(Long accountId, String currency,
                                     BigDecimal requested, BigDecimal available) {
    executeWithMDC("INSUFFICIENT_BALANCE", accountId, REJECTED, null,
      () -> USER_AUDIT_LOG.warn("잔액 부족 시도 - 계좌: {}, 통화: {}, 요청: {}, 가용: {}",
        accountId, currency, requested, available));
  }

  // 비정상 환율 감지 로그
  public void logAbnormalExchangeRate(BigDecimal exchangeRate, String context) {
    executeWithMDC("ABNORMAL_RATE", null, WARNING, null,
      () -> USER_AUDIT_LOG.warn("비정상 환율 감지 - 환율: {}, 컨텍스트: {}", exchangeRate, context));
  }

  // 대용량 거래 로그
  public void logLargeTransaction(Long accountId, String txType, BigDecimal amount,
                                  String currency) {
    executeWithMDC("LARGE_TRANSACTION", accountId, "MONITORED", null,
      () -> USER_AUDIT_LOG.info("대용량 거래 - 계좌: {}, 타입: {}, 금액: {} {}",
        accountId, txType, amount, currency));
  }

  // 환율 조회 fallback 로그
  public void logExchangeRateFallback(BigDecimal fallbackRate, String reason) {
    executeWithMDC("RATE_FALLBACK", null, WARNING, null,
      () -> USER_AUDIT_LOG.warn("환율 Fallback 사용 - 환율: {}, 사유: {}", fallbackRate, reason));
  }


  // MDC 설정
  private void setupMDC(String txType, @Nullable Long accountId, String status, @Nullable String txId) {
    MDC.put(TX_TYPE, txType);
    if (accountId != null) {
      MDC.put(ACCOUNT_ID, String.valueOf(accountId));
    }
    MDC.put(TX_STATUS, status);
    if (txId != null) {
      MDC.put(TX_ID, txId);
    }
  }

  // MDC로 래핑된 로깅 실행
  private void executeWithMDC(String txType, @Nullable Long accountId, String status, @Nullable String txId,
                              Runnable logAction) {
    try {
      setupMDC(txType, accountId, status, txId);
      logAction.run();
    } finally {
      cleanupTransactionMDC();
    }
  }

  // USD 포지션 존재 확인
  private boolean hasUsdPosition(Account account) {
    return account.getBalanceUsd().compareTo(BigDecimal.ZERO) > 0 &&

      account.getAvgExchangeRate().compareTo(BigDecimal.ZERO) > 0;
  }

  // MDC 정리
  private void cleanupTransactionMDC() {
    MDC.remove(TX_TYPE);
    MDC.remove(ACCOUNT_ID);
    MDC.remove(TX_ID);
    MDC.remove(TX_STATUS);
  }

}
