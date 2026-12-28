package com.muscat.trade.domain.service.impl;

import com.muscat.trade.domain.dto.SplitApplyResult;
import com.muscat.trade.domain.dto.SplitBackfillResult;
import com.muscat.trade.domain.dto.SplitBackfillStatus;
import com.muscat.trade.domain.dto.SplitRatio;
import com.muscat.trade.domain.port.MarketDataPort;
import com.muscat.trade.domain.repository.ScheduleLockRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.StockSplitBackfillService;
import com.muscat.trade.domain.service.StockSplitService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

// 체결이 있는 종목마다 첫 거래일 뒤에 난 지난 분할을 다시 판정해 반영하는 백필(평일 하루 한 번 · 관리자 시작, 백그라운드)
@Slf4j
@Service
public class StockSplitBackfillServiceImpl implements StockSplitBackfillService {

  static final String LOCK_NAME = "stock-split-backfill";
  // 관리자 시작이 잡는 잠금의 최대 시간(정오 실행과 같음)
  private static final Duration ADMIN_LOCK_AT_MOST = Duration.ofMinutes(30);

  private final TradeRepository tradeRepository;
  private final ScheduleLockRepository scheduleLockRepository;
  private final MarketDataPort marketDataPort;
  private final StockSplitService stockSplitService;
  private final Executor executor;
  private final Clock clock;
  private final Counter adjustedTrades;
  private final Counter failedSymbols;
  private final Counter failedReconciles;
  private final LockProvider lockProvider;
  private final AtomicBoolean running = new AtomicBoolean();
  private volatile SplitBackfillResult last;

  public StockSplitBackfillServiceImpl(TradeRepository tradeRepository, ScheduleLockRepository scheduleLockRepository,
                                   MarketDataPort marketDataPort, StockSplitService stockSplitService,
                                   @Qualifier("applicationTaskExecutor") Executor executor, Clock clock, MeterRegistry meterRegistry,
                                   LockProvider lockProvider) {
    this.tradeRepository = tradeRepository;
    this.scheduleLockRepository = scheduleLockRepository;
    this.marketDataPort = marketDataPort;
    this.stockSplitService = stockSplitService;
    this.executor = executor;
    this.clock = clock;
    this.lockProvider = lockProvider;
    // 시작 때 0 으로 등록(첫 증가 때 생긴 시계열은 increase 가 첫 값을 못 셈)
    this.adjustedTrades = meterRegistry.counter("trade.split.backfill.trades");
    this.failedSymbols = meterRegistry.counter("trade.split.backfill.failures", "kind", "symbol");
    this.failedReconciles = meterRegistry.counter("trade.split.backfill.failures", "kind", "reconcile");
  }

  // 정오 실행과 같은 잠금을 먼저 잡고 실행기로 시작(이미 진행 중이면 넘기지 않음, 잠금이 잡혀 있으면 다른 파드가 진행 중이라고 답함)
  @Override
  public SplitBackfillStatus start() {
    if (running.get()) {
      return new SplitBackfillStatus(true, last);
    }
    Optional<SimpleLock> lock = lockProvider.lock(
      new LockConfiguration(clock.instant(), LOCK_NAME, ADMIN_LOCK_AT_MOST, Duration.ZERO));
    if (lock.isEmpty()) {
      log.info("지난 분할 백필 잠금이 잡혀 있어 관리자 시작을 넘기지 않음");
      return new SplitBackfillStatus(true, last);
    }
    executor.execute(() -> {
      try {
        runOnce();
      } finally {
        lock.get().unlock();
      }
    });
    return new SplitBackfillStatus(true, last);
  }

  // 진행 중 여부는 모든 파드, 마지막 결과는 현재 파드
  @Override
  public SplitBackfillStatus status() {
    LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    return new SplitBackfillStatus(running.get() || scheduleLockRepository.isHeld(LOCK_NAME, nowUtc), last);
  }

  // 평일 정오(서울)에 한 번, 잠금을 먼저 잡은 파드가 있으면 건너뜀
  @Scheduled(cron = "${trade.split-backfill.cron:0 0 12 * * MON-FRI}", zone = "Asia/Seoul")
  @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "30m", lockAtLeastFor = "1m")
  public void run() {
    runOnce();
  }

  // 현재 파드에서 한 번(이미 진행 중이면 건너뜀)
  private void runOnce() {
    if (!running.compareAndSet(false, true)) {
      return;
    }
    try {
      last = applyAll();
    } finally {
      running.set(false);
    }
  }

  // 종목마다 따로 반영(한 종목이 실패해도 다음 종목으로)
  SplitBackfillResult applyAll() {
    int changed = 0;
    int failed = 0;
    int reconcileFailed = 0;
    Map<String, LocalDate> firstTradeDates = tradeRepository.findFirstTradeDateBySymbol();
    for (Map.Entry<String, LocalDate> entry : firstTradeDates.entrySet()) {
      String symbol = entry.getKey();
      try {
        List<SplitRatio> splits = marketDataPort.getSplits(symbol, entry.getValue().plusDays(1).toString())
          .stream()
          .map(split -> new SplitRatio(LocalDate.parse(split.date()), split.ratio()))
          .toList();
        if (!splits.isEmpty()) {
          SplitApplyResult outcome = stockSplitService.apply(symbol, splits);
          changed += outcome.adjusted();
          reconcileFailed += outcome.reconcileFailed();
        }
      } catch (RuntimeException e) {
        failed++;
        log.warn("지난 분할 백필 실패: symbol={}, error={}", symbol, e.getMessage());
      }
    }
    log.info("지난 분할 백필: {} 종목, 맞춘 체결 {}, 실패 종목 {}, 재계산 요청 실패 {}", firstTradeDates.size(), changed,
      failed, reconcileFailed);
    adjustedTrades.increment(changed);
    failedSymbols.increment(failed);
    failedReconciles.increment(reconcileFailed);
    return new SplitBackfillResult(changed, failed, reconcileFailed, LocalDateTime.now(clock));
  }
}
