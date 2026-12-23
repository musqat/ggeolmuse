package com.muscat.user.domain.account.service.impl;

import com.muscat.commonlib.util.Amounts;
import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.entity.BalanceChange;
import com.muscat.user.domain.account.entity.DividendSettlement;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.DividendSettlementRepository;
import com.muscat.user.domain.account.service.AccountLedgerService;
import com.muscat.user.domain.account.service.support.LedgerReferences;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 체결 정산 · 배당의 달러 잔액 변경과 원장 기록
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountLedgerServiceImpl implements AccountLedgerService {

  private final AccountRepository accountRepository;
  private final AccountHistoryRepository accountHistoryRepository;
  private final UserRepository userRepository;
  private final DividendSettlementRepository dividendSettlementRepository;
  private final Clock clock;

  // 거래 완료 이벤트의 체결 금액만큼 계좌 USD 잔액 반영
  @Override
  @Transactional
  public void processTradeEvent(TradeCompletedEvent event) {
    log.info("처리 시작: TradeCompletedEvent - tradeId={}, userId={}, tradeType={}, totalAmount={}",
      event.getTradeId(), event.getUserId(), event.getTradeType(), event.getTotalAmount());

    Long userId = resolveUserId(event.getUserId());

    Long accountId = event.getAccountId();
    if (accountId == null) {
      log.error("계좌 ID 가 없는 거래 이벤트: tradeId={}, userId={}", event.getTradeId(), userId);
      throw new AccountException(AccountResponse.ACCOUNT_NOT_FOUND);
    }

    // 매수는 USD 잔액 감소(음수), 매도는 증가(양수)
    BigDecimal balanceChange;
    TransactionType type;
    String description;

    if (event.getTradeType() == TradeCompletedEvent.TradeType.BUY) {
      balanceChange = event.getTotalAmount().negate();
      type = TransactionType.TRADE_BUY;
      description = String.format("주식 매수: %s %s주 @ $%s (거래ID: %s)",
        event.getSymbol(), event.getQuantity(), event.getPrice(), event.getTradeId());
    } else if (event.getTradeType() == TradeCompletedEvent.TradeType.SELL) {
      balanceChange = event.getTotalAmount();
      type = TransactionType.TRADE_SELL;
      description = String.format("주식 매도: %s %s주 @ $%s (거래ID: %s)",
        event.getSymbol(), event.getQuantity(), event.getPrice(), event.getTradeId());
    } else {
      log.error("알 수 없는 거래 타입: {}", event.getTradeType());
      throw new AccountException(AccountResponse.INVALID_TRANSACTION_TYPE);
    }

    log.debug("잔액 변경 계산: tradeType={}, balanceChange={}", event.getTradeType(), balanceChange);

    Account account = validateAccountAccess(accountId, userId);
    record(account, account.adjustUsdBalance(validateUsdAmount(balanceChange)), type, description,
      String.valueOf(event.getTradeId()));
    log.info("거래 이벤트 처리 완료: tradeId={}, userId={}, accountId={}, balanceChange={}",
      event.getTradeId(), userId, accountId, balanceChange);
  }

  @Override
  @Transactional
  public void applyDividendPayout(DividendPayoutEvent event) {
    // 계좌를 지운 뒤 도착한 몫은 넣을 곳이 없어 건너뜀
    if (!accountRepository.existsById(event.getAccountId())) {
      log.warn("지운 계좌로 온 배당 몫 건너뜀: accountId={}, symbol={}, exDate={}",
        event.getAccountId(), event.getSymbol(), event.getExDate());
      return;
    }
    Long userId = resolveUserId(event.getUserId());
    Account account = validateAccountAccess(event.getAccountId(), userId);
    LocalDate exDate = event.getExDate();
    Optional<DividendSettlement> settlement = dividendSettlementRepository
      .findByAccountIdAndSymbolAndExDate(account.getId(), event.getSymbol(), exDate);

    BigDecimal target = Amounts.roundUsd(event.getNetAmount());
    BigDecimal delta = target.subtract(settlement.map(DividendSettlement::getAmount).orElse(BigDecimal.ZERO));
    String basis = String.format("%s (기준일: %s, 주당: $%s × %s주)",
      event.getSymbol(), event.getExDate(), event.getDividendPerShare(), event.getQuantity());

    if (delta.signum() > 0) {
      record(account, account.adjustUsdBalance(delta), TransactionType.DIVIDEND, "배당금 수령: " + basis, null);
    } else if (delta.signum() < 0) {
      record(account, account.applyDividendAdjustment(delta), TransactionType.DIVIDEND_REVERSAL, "배당 반환: " + basis, null);
    }

    if (settlement.isPresent()) {
      settlement.get().changeAmount(target, LocalDateTime.now(clock));
    } else if (target.signum() > 0) {
      dividendSettlementRepository.saveAndFlush(
        DividendSettlement.of(account.getId(), event.getSymbol(), exDate, target, LocalDateTime.now(clock)));
    }
    log.info("배당 몫 반영: accountId={}, symbol={}, exDate={}, 목표={}, 차이={}",
      account.getId(), event.getSymbol(), exDate, target, delta);
  }

  // Trade 서비스 전용: USD 잔고 직접 업데이트
  @Override
  @Transactional
  public void updateUsdBalance(Long accountId, Long userId, BigDecimal usdAmount,
                               TransactionType type, String description) {
    requireUsdBalanceType(type);
    Account account = validateAccountAccess(accountId, userId);
    record(account, account.adjustUsdBalance(validateUsdAmount(usdAmount)), type, description, null);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<DividendSettlement> getDividendSettlements(int page, int size) {
    return dividendSettlementRepository.findAll(PageRequest.of(page, size, Sort.by("accountId", "symbol", "exDate")));
  }

  // 바뀐 달러 잔액의 내역 저장(출처 번호는 체결 ID, 없으면 null)
  private void record(Account account, BalanceChange change, TransactionType type, String description, String sourceId) {
    accountHistoryRepository.save(
      AccountHistory.usdChange(account, change, type, description, sourceId, LedgerReferences.next(type)));

    log.info("USD 잔고 업데이트 완료: accountId={}, 변경금액={}, 변경후잔고={}",
      account.getId(), change.deltaUsd(), account.getBalanceUsd());
  }

  // 잠금으로 읽은 계좌(남의 계좌면 거절)
  private Account validateAccountAccess(Long accountId, Long userId) {
    Account account = accountRepository.findByIdWithLock(accountId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

    if (!account.getUser().getId().equals(userId)) {
      throw new AccountException(AccountResponse.ACCOUNT_ACCESS_DENIED);
    }

    return account;
  }

  // 이벤트의 사용자 식별자(토큰 sub)로 DB 사용자 ID
  private Long resolveUserId(String keycloakId) {
    return userRepository.findByKeycloakId(keycloakId)
      .map(User::getId)
      .orElseThrow(() -> {
        log.error("사용자를 찾을 수 없음: keycloakId={}", keycloakId);
        return new AccountException(AccountResponse.ACCOUNT_NOT_FOUND);
      });
  }

  // USD 금액 유효성 검증
  private BigDecimal validateUsdAmount(BigDecimal usdAmount) {
    if (usdAmount == null || usdAmount.compareTo(BigDecimal.ZERO) == 0) {
      throw new AccountException(AccountResponse.INVALID_DEPOSIT_AMOUNT);
    }
    return Amounts.roundUsd(usdAmount);
  }

  // 매매 · 배당 종류만 USD 잔액을 바꿈
  private static void requireUsdBalanceType(TransactionType type) {
    if (type == TransactionType.DEPOSIT || type == TransactionType.EXCHANGE) {
      throw new AccountException(AccountResponse.INVALID_TRANSACTION_TYPE);
    }
  }
}
