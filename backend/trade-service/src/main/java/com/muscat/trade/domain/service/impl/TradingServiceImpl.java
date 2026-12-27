package com.muscat.trade.domain.service.impl;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.trade.common.constants.TradeConstants;
import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.exception.NotEnoughHoldingsException;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.common.logging.TradeLogger;
import com.muscat.trade.common.metrics.TradeMetrics;
import com.muscat.trade.config.TradeProperties;
import com.muscat.trade.domain.dto.OrderCommand;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.market.TradeQuote;
import com.muscat.trade.domain.dto.response.TradeResponseDto;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.entity.IdempotencyRecord;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.event.TradeSavedEvent;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.MarketDataService;
import com.muscat.trade.domain.service.TradingService;
import com.muscat.trade.domain.service.support.HoldingsCalculator;
import com.muscat.trade.domain.service.support.HoldingsRebuilder;
import com.muscat.trade.domain.service.support.IdempotencyGuard;
import com.muscat.trade.domain.service.support.OrderPricing;
import com.muscat.trade.domain.service.support.OrderPricing.OrderAmounts;
import com.muscat.trade.domain.service.support.TradeAccountSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 매수 · 매도 체결(시세 · 잔액 조회는 트랜잭션 밖, 체결 저장 · 매도의 보유 반영만 트랜잭션 안)
@Service
@RequiredArgsConstructor
@Slf4j
public class TradingServiceImpl implements TradingService {

  private final TradeRepository tradeRepository;
  private final HoldingsRepository holdingsRepository;
  private final MarketDataService marketDataService;
  private final TradeLogger tradeLogger;
  private final TradeAccountSupport tradeAccountSupport;
  private final TradeProperties tradeProperties;
  private final ApplicationEventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;
  private final TradeMetrics tradeMetrics;
  private final IdempotencyGuard idempotencyGuard;
  private final HoldingsRebuilder holdingsRebuilder;
  private final Clock clock;

  // 키가 있으면 끝난 주문인지 먼저 보고, 키 충돌은 먼저 끝난 체결
  @Override
  public TradeResponseDto placeOrder(OrderCommand order) {
    String userId = order.userId();
    IdempotencyKey key = order.key();
    String fingerprint = order.fingerprint();
    if (key != null) {
      Optional<Trade> done = idempotencyGuard.findDone(userId, key, fingerprint);
      if (done.isPresent()) {
        return TradeResponseDto.from(done.get());
      }
    }

    log.info("{} 요청: 사용자={}, 계좌={}, 종목={}, 수량={}",
      order.tradeType().name(), userId, order.accountId(), order.symbol(), order.quantity());

    // 거래 전 검증 · 가격 · 수수료(같은 키 처음 주문이 그새 끝나 보유 · 잔액이 바뀌었으면 그 체결)
    PreparedOrder prepared;
    try {
      prepared = prepareOrder(order);
    } catch (TradeException e) {
      Optional<Trade> done = doneByFirstRequest(userId, key, fingerprint);
      if (done.isEmpty()) {
        throw e;
      }
      return TradeResponseDto.from(done.get());
    }

    Trade savedTrade;
    try {
      savedTrade = executeTradeTransaction(order, prepared, fingerprint);
    } catch (DataIntegrityViolationException e) {
      Optional<Trade> done = doneByFirstRequest(userId, key, fingerprint);
      if (done.isEmpty()) {
        log.error("거래 DB 트랜잭션 실패: {}", e.getMessage(), e);
        throw new TradeException(TradeResponse.TRANSACTION_FAILED);
      }
      return TradeResponseDto.from(done.get());
    }
    afterCommit(savedTrade);

    OrderAmounts amounts = prepared.amounts();
    tradeLogger.logTrade(savedTrade.getId(), userId, String.valueOf(order.accountId()), order.symbol(),
      order.tradeType(), order.quantity(), prepared.tradePrice(), amounts.fee(), amounts.total(), prepared.tradeDate());

    log.info("{} 완료: 거래ID={}, 금액={}", order.tradeType().name(), savedTrade.getId(), amounts.total());
    return TradeResponseDto.from(savedTrade);
  }

  @Override
  @Transactional(readOnly = true)
  public List<TradeResponseDto> getUserTrades(String userId, int page, int size) {
    Pageable pageable = PageRequest.of(page, size);
    List<Trade> trades = tradeRepository.findByUserIdOrderByExecutedAtDesc(userId, pageable)
      .getContent();
    return trades.stream()
      .map(TradeResponseDto::from)
      .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<TradeResponseDto> getTradesBySymbol(String userId, String symbol) {
    List<Trade> trades = tradeRepository.findByUserIdAndSymbolOrderByExecutedAtDesc(userId, symbol);
    return trades.stream()
      .map(TradeResponseDto::from)
      .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public TradeResponseDto getTrade(String userId, Long tradeId) {
    return tradeRepository.findByIdAndUserId(tradeId, userId)
      .map(TradeResponseDto::from)
      .orElseThrow(() -> new TradeException(TradeResponse.TRADE_NOT_FOUND));
  }

  // 체결할 거래일 · 체결가 · 금액(트랜잭션 전에 정함)
  private record PreparedOrder(LocalDate tradeDate, BigDecimal tradePrice, OrderAmounts amounts) {
  }

  // 거래 전 검증 · 거래일 확정 · 가격 결정 · 수수료 계산(매수는 잔액 확인)
  private PreparedOrder prepareOrder(OrderCommand order) {
    TradeQuote quote = performPreTradeValidation(order);
    BigDecimal marketPrice = marketDataService.tradePrice(quote, order.priceType(), order.manualPrice());
    AccountBalanceDto accountBalance = tradeAccountSupport.getAccountBalance(order.accountId(), order.userId());
    OrderPricing pricing = OrderPricing.of(order.tradeType(), order.priceType(), marketPrice, accountBalance,
      tradeProperties.getFee().getDefaultRate());
    return new PreparedOrder(quote.tradeDate(), pricing.executionPrice(),
      checkedAmounts(order, pricing, accountBalance));
  }

  // 같은 키의 처음 주문이 끝났으면 그 체결(키가 없거나 기록이 없으면 빈 값)
  private Optional<Trade> doneByFirstRequest(String userId, IdempotencyKey key, String fingerprint) {
    return key == null ? Optional.empty() : idempotencyGuard.findDone(userId, key, fingerprint);
  }

  // 거래 전 검증(지수는 주문 불가, 매도는 확정한 거래일 보유로) 뒤 체결할 거래일과 그날 시세
  private TradeQuote performPreTradeValidation(OrderCommand order) {
    if (order.symbol().startsWith(TradeConstants.INDEX_SYMBOL_PREFIX)) {
      throw new TradeException(TradeResponse.INDEX_NOT_TRADABLE);
    }
    TradeQuote quote = marketDataService.quoteOn(order.symbol(), order.tradeDate());
    if (order.tradeType() == TradeType.SELL) {
      validateSellEligibility(order.userId(), order.accountId(), order.symbol(), order.quantity(), quote.tradeDate());
    }
    return quote;
  }

  // 금액이 0 이 아닌지, 매수면 보유 칸 · 잔액에 드는지까지 본 주문 금액
  private OrderAmounts checkedAmounts(OrderCommand order, OrderPricing pricing, AccountBalanceDto accountBalance) {
    OrderAmounts amounts = pricing.amounts(order.quantity());
    if (amounts.tradeAmount().signum() <= 0) {
      throw new TradeException(TradeResponse.TRADE_AMOUNT_TOO_SMALL);
    }
    String accountId = String.valueOf(order.accountId());
    if (order.tradeType() == TradeType.BUY) {
      requireHoldingRoom(order);
      tradeAccountSupport.validateBuyBalance(order.userId(), accountId, amounts.total(), accountBalance);
    }
    tradeLogger.logFeeCalculation(accountId, amounts.tradeAmount(),
      accountBalance.getCommissionRate(), amounts.fee());
    return amounts;
  }

  // 보유와 정산을 기다리는 매수에 더해도 보유량 칸에 들어가는 매수인지(넘으면 HOLDING_QUANTITY_EXCEEDED)
  private void requireHoldingRoom(OrderCommand order) {
    // 대기 매수를 먼저 읽음(읽는 사이 정산이 끝난 매수를 빠뜨리지 않음)
    BigDecimal pending = tradeRepository.sumPendingBuyQuantity(order.userId(), order.accountId(), order.symbol())
      .orElse(BigDecimal.ZERO);
    BigDecimal held = holdingsRepository.findByUserIdAndAccountIdAndSymbol(order.userId(), order.accountId(),
      order.symbol()).map(Holdings::getTotalQuantity).orElse(BigDecimal.ZERO);
    if (held.add(pending).add(order.quantity()).compareTo(Holdings.MAX_QUANTITY) > 0) {
      throw new TradeException(TradeResponse.HOLDING_QUANTITY_EXCEEDED);
    }
  }

  // 키 넣기(트랜잭션 첫 줄) · 체결 저장 · 보유 변경
  private Trade executeTradeTransaction(OrderCommand order, PreparedOrder prepared, String fingerprint) {
    try {
      log.info("거래 DB 트랜잭션 시작: userId={}, symbol={}, amount={}", order.userId(), order.symbol(),
        prepared.amounts().total());
      Trade result = transactionTemplate.execute(status -> {
        IdempotencyRecord claimed = order.key() == null ? null
          : idempotencyGuard.claim(order.userId(), order.key(), fingerprint);
        Trade saved = executeTradeDbTransaction(order, prepared);
        if (claimed != null) {
          claimed.attachTrade(saved.getId());
        }
        return saved;
      });
      log.info("거래 DB 트랜잭션 완료: tradeId={}", result.getId());
      return result;
    } catch (TradeException e) {
      // 락을 잡은 뒤의 보유 부족 같은 도메인 오류는 원래 코드 그대로
      throw e;
    } catch (DataIntegrityViolationException e) {
      // 제약 위반은 거래 실패로 바꾸지 않고 그대로(중복 요청 키 충돌일 수 있음)
      throw e;
    } catch (Exception e) {
      log.error("거래 DB 트랜잭션 실패: {}", e.getMessage(), e);
      throw new TradeException(TradeResponse.TRANSACTION_FAILED);
    }
  }

  // 커밋 뒤 알림 · 체결 지표(커넥션을 돌려준 뒤, 알림이 실패해도 저장된 체결은 주문 성공)
  private void afterCommit(Trade trade) {
    if (trade.countsInHoldings()) {
      tradeMetrics.recordCompleted(trade.getTradeType(), trade.getTotalAmount());
    }
    try {
      eventPublisher.publishEvent(new TradeSavedEvent(trade));
    } catch (RuntimeException e) {
      log.error("체결 저장 뒤 알림 실패: tradeId={}", trade.getId(), e);
    }
  }

  // 체결 저장(매도만 보유에 바로 반영, 매수는 정산된 뒤 보유에 들어감)
  private Trade executeTradeDbTransaction(OrderCommand order, PreparedOrder prepared) {
    String userId = order.userId();
    Long accountId = order.accountId();
    String symbol = order.symbol();
    TradeType tradeType = order.tradeType();
    LocalDate tradeDate = prepared.tradeDate();
    // 매도는 보유 행 잠금 뒤 매도 가능량(뒤 날짜 누적 보유 포함)을 다시 확인(잠금 밖 사전 검사로는 동시 매도가 같은 물량을 가져감)
    if (tradeType == TradeType.SELL) {
      holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(userId, accountId, symbol);
      BigDecimal sellable = tradeRepository.calculateSellableQuantity(userId, accountId, symbol,
        tradeDate);
      if (sellable.compareTo(order.quantity()) < 0) {
        throw new TradeException(TradeResponse.INSUFFICIENT_SELLABLE_QUANTITY);
      }
    } else {
      // 매수는 계좌 · 종목 잠금 뒤 보유 칸 상한을 다시 확인(동시 매수가 같은 자리를 가져감)
      tradeRepository.lockBuys(String.valueOf(accountId), symbol);
      requireHoldingRoom(order);
    }

    Trade savedTrade = tradeRepository.save(Trade.place(order, tradeDate, prepared.tradePrice(),
      prepared.amounts().fee(), prepared.amounts().total(), LocalDateTime.now(clock)));
    if (tradeType == TradeType.SELL) {
      applySellToHoldings(savedTrade);
    }

    return savedTrade;
  }

  // 뒤 거래일 체결이 있는 과거 날짜 매도는 보유를 거래일 순서로 다시 쌓고, 아니면 지금 보유에서 뺌
  private void applySellToHoldings(Trade sell) {
    if (tradeRepository.existsByUserIdAndAccountIdAndSymbolAndStatusAndTradeDateAfter(sell.getUserId(),
      sell.getAccountId(), sell.getSymbol(), TradeStatus.COMPLETED, sell.getTradeDate())) {
      holdingsRebuilder.rebuild(sell.getUserId(), sell.getAccountId(), sell.getSymbol());
      return;
    }
    updateHoldings(sell);
  }

  // 체결을 보유에 반영 (비관적 Lock)
  private void updateHoldings(Trade trade) {
    Optional<Holdings> existing = holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(
      trade.getUserId(), trade.getAccountId(), trade.getSymbol());
    BigDecimal oldQuantity = existing.map(Holdings::getTotalQuantity).orElse(BigDecimal.ZERO);
    BigDecimal oldAvgPrice = existing.map(Holdings::getAvgPurchasePrice).orElse(BigDecimal.ZERO);

    HoldingsCalculator.Applied applied = HoldingsCalculator.apply(existing.orElse(null), trade);
    if (applied.uncovered()) {
      log.error("매도 수량이 보유보다 많음: userId={}, symbol={}", trade.getUserId(), trade.getSymbol());
      throw new TradeException(TradeResponse.INSUFFICIENT_HOLDINGS);
    }

    Holdings holdings = applied.holdings();
    if (holdings == null) {
      existing.ifPresent(holdingsRepository::delete);
    } else if (existing.isEmpty()) {
      holdingsRepository.save(holdings);
    }

    tradeLogger.logHoldingsUpdate(trade.getUserId(), String.valueOf(trade.getAccountId()),
      trade.getSymbol(), oldQuantity, holdings == null ? BigDecimal.ZERO : holdings.getTotalQuantity(),
      oldAvgPrice, holdings == null ? BigDecimal.ZERO : holdings.getAvgPurchasePrice());
  }

  // 매도 가능 여부 검증(보유량 · 매도일과 뒤 날짜 누적 보유)
  private void validateSellEligibility(String userId, Long accountId, String symbol,
                                       BigDecimal quantity, LocalDate sellDate) {
    // 1. 기본 보유량 확인
    Optional<Holdings> holdings = holdingsRepository
      .findByUserIdAndAccountIdAndSymbol(userId, accountId, symbol);

    if (holdings.isEmpty()) {
      log.error("매도 불가: 보유종목 없음 - userId={}, symbol={}", userId, symbol);
      throw new NotEnoughHoldingsException();
    }

    Holdings holding = holdings.get();
    if (holding.getTotalQuantity().compareTo(quantity) < 0) {
      log.error("매도 불가: 수량 부족 - userId={}, symbol={}, 보유={}, 매도시도={}",
        userId, symbol, holding.getTotalQuantity(), quantity);
      throw new NotEnoughHoldingsException();
    }

    // 2. 매도일과 뒤 날짜 누적 보유로 매도 가능 수량 계산
    BigDecimal sellableQuantity = tradeRepository.calculateSellableQuantity(userId, accountId, symbol, sellDate);

    if (sellableQuantity.compareTo(quantity) < 0) {
      log.error("매도 불가: 시간여행 거래 - userId={}, symbol={}, 매도일={}, 매도가능량={}, 매도시도량={}",
        userId, symbol, sellDate, sellableQuantity, quantity);
      throw new TradeException(TradeResponse.INSUFFICIENT_SELLABLE_QUANTITY);
    }

    log.debug("매도 가능 확인 완료: userId={}, symbol={}, 매도일={}, 매도가능량={}, 매도량={}",
      userId, symbol, sellDate, sellableQuantity, quantity);
  }
}
