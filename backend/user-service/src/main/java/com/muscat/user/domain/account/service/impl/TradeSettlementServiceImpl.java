package com.muscat.user.domain.account.service.impl;

import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.SettlementStatus;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.domain.account.entity.TradeSettlement;
import com.muscat.user.domain.account.port.TradeRejectedPort;
import com.muscat.user.domain.account.port.TradeSettledPort;
import com.muscat.user.domain.account.repository.TradeSettlementRepository;
import com.muscat.user.domain.account.service.AccountLedgerService;
import com.muscat.user.domain.account.service.TradeSettlementService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class TradeSettlementServiceImpl implements TradeSettlementService {

  private final AccountLedgerService accountLedgerService;
  private final TradeSettlementRepository tradeSettlementRepository;
  private final TradeRejectedPort tradeRejectedPort;
  private final TradeSettledPort tradeSettledPort;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  public TradeSettlementServiceImpl(AccountLedgerService accountLedgerService,
                                    TradeSettlementRepository tradeSettlementRepository,
                                    TradeRejectedPort tradeRejectedPort,
                                    TradeSettledPort tradeSettledPort,
                                    PlatformTransactionManager transactionManager,
                                    Clock clock) {
    this.accountLedgerService = accountLedgerService;
    this.tradeSettlementRepository = tradeSettlementRepository;
    this.tradeRejectedPort = tradeRejectedPort;
    this.tradeSettledPort = tradeSettledPort;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  // 업무 실패(4xx)면 잔액은 그대로 두고 반영 실패 기록, 그 밖의 예외는 그대로 나서 재시도
  @Override
  public void settle(TradeCompletedEvent event) {
    TradeSettlement outcome;
    try {
      outcome = Objects.requireNonNull(transactionTemplate.execute(status -> apply(event)));
    } catch (AccountException e) {
      if (!e.getHttpStatus().is4xxClientError()) {
        throw e;
      }
      outcome = Objects.requireNonNull(transactionTemplate.execute(status -> reject(event, e)));
    }
    announce(event, outcome);
  }

  // 처음 온 체결만 잔액 반영 · APPLIED 저장(이미 처리한 체결은 잔액을 그대로 두고 기록된 결과 반환)
  private TradeSettlement apply(TradeCompletedEvent event) {
    Optional<TradeSettlement> done = tradeSettlementRepository.findById(event.getTradeId());
    if (done.isPresent()) {
      log.info("이미 처리한 체결이라 결과만 다시 보냄: tradeId={}, status={}", event.getTradeId(), done.get().getStatus());
      return done.get();
    }

    accountLedgerService.processTradeEvent(event);
    TradeSettlement applied = TradeSettlement.applied(event.getTradeId(), event.getAccountId(), LocalDateTime.now(clock));
    tradeSettlementRepository.saveAndFlush(applied);
    return applied;
  }

  // 커밋된 결과(정산됨 · 반영 실패) 알림(실패하면 예외가 나서 다시 받고, 다시 받은 체결은 기록된 결과만 보냄)
  private void announce(TradeCompletedEvent event, TradeSettlement outcome) {
    if (outcome.getStatus() == SettlementStatus.APPLIED) {
      tradeSettledPort.publish(event);
    } else {
      tradeRejectedPort.publish(event, outcome.getReasonCode(), reasonMessage(outcome.getReasonCode()));
    }
  }

  private static String reasonMessage(String reasonCode) {
    return Arrays.stream(AccountResponse.values())
      .filter(response -> response.name().equals(reasonCode))
      .findFirst()
      .map(AccountResponse::getMessage)
      .orElse(reasonCode);
  }

  // REJECTED 저장(그 사이 다른 시도가 남긴 결과가 있으면 그것을 반환)
  private TradeSettlement reject(TradeCompletedEvent event, AccountException e) {
    Optional<TradeSettlement> done = tradeSettlementRepository.findById(event.getTradeId());
    if (done.isPresent()) {
      return done.get();
    }
    TradeSettlement rejected = TradeSettlement.rejected(
      event.getTradeId(), event.getAccountId(), e.getErrorCode(), LocalDateTime.now(clock));
    tradeSettlementRepository.saveAndFlush(rejected);
    log.warn("체결을 잔액에 반영하지 못함: tradeId={}, reason={}", event.getTradeId(), e.getErrorCode());
    return rejected;
  }
}
