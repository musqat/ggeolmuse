package com.muscat.trade.domain.service.support;

import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.logging.TradeLogger;
import com.muscat.trade.config.TradeProperties;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 완료된 체결을 계좌 통계와 같은 거래일 순서로 다시 쌓아 한 종목 보유를 덮어씀
@Slf4j
@Component
public class HoldingsRebuilder {

  // holdings.avg_purchase_price 컬럼의 소수 자리
  private static final int AVG_PRICE_SCALE = 2;

  private final TradeRepository tradeRepository;
  private final HoldingsRepository holdingsRepository;
  private final TradeProperties tradeProperties;
  private final TradeLogger tradeLogger;
  private final Counter uncoveredSells;

  public HoldingsRebuilder(TradeRepository tradeRepository, HoldingsRepository holdingsRepository,
                           TradeProperties tradeProperties, TradeLogger tradeLogger, MeterRegistry meterRegistry) {
    this.tradeRepository = tradeRepository;
    this.holdingsRepository = holdingsRepository;
    this.tradeProperties = tradeProperties;
    this.tradeLogger = tradeLogger;
    // 시작 때 0 으로 등록(첫 증가 때 생긴 시계열은 increase 가 첫 값을 못 셈)
    this.uncoveredSells = Counter.builder("trade.cancel.review").tag("reason", "uncovered_sell")
      .register(meterRegistry);
  }

  // 보유 행 잠금으로 같은 종목 주문과 차례 맞춤(보유보다 많은 매도는 보유를 비우고 이어 쌓음)
  public void rebuild(String userId, Long accountId, String symbol) {
    rebuild(userId, accountId, symbol, true);
  }

  // reviewUncovered 가 false 면 보유보다 많은 매도를 검토 카운터에 세지 않음(수량이나 평균 단가가 바뀌었으면 true)
  public boolean rebuild(String userId, Long accountId, String symbol, boolean reviewUncovered) {
    Optional<Holdings> existing =
      holdingsRepository.findByUserIdAndAccountIdAndSymbolWithLock(userId, accountId, symbol);
    int pricePrecision = tradeProperties.getCalculation().getPricePrecision();

    Holdings rebuilt = null;
    List<Trade> ledger = tradeRepository.findByUserIdAndAccountIdAndSymbolAndStatusOrderByExecutedAtAscIdAsc(
      userId, accountId, symbol, TradeStatus.COMPLETED).stream().sorted(TradeOrder.LEDGER).toList();
    for (Trade trade : ledger) {
      HoldingsCalculator.Applied applied = HoldingsCalculator.apply(rebuilt, trade, pricePrecision);
      if (applied.uncovered()) {
        if (reviewUncovered) {
          uncoveredSells.increment();
        }
        log.error("보유보다 많은 매도라 보유를 비우고 이어 쌓음: tradeId={}, userId={}, symbol={}",
          trade.getId(), userId, symbol);
      }
      rebuilt = applied.holdings();
    }

    BigDecimal oldQuantity = existing.map(Holdings::getTotalQuantity).orElse(BigDecimal.ZERO);
    BigDecimal oldAvgPrice = existing.map(Holdings::getAvgPurchasePrice).orElse(BigDecimal.ZERO);
    boolean changed = rebuilt == null ? existing.isPresent()
      : existing.isEmpty() || oldQuantity.compareTo(rebuilt.getTotalQuantity()) != 0
      || oldAvgPrice.compareTo(rebuilt.getAvgPurchasePrice().setScale(AVG_PRICE_SCALE, RoundingMode.HALF_UP)) != 0;
    if (rebuilt == null) {
      existing.ifPresent(holdingsRepository::delete);
    } else if (existing.isPresent()) {
      existing.get().overwriteWith(rebuilt);
    } else {
      holdingsRepository.save(rebuilt);
    }

    tradeLogger.logHoldingsUpdate(userId, String.valueOf(accountId), symbol, oldQuantity,
      rebuilt == null ? BigDecimal.ZERO : rebuilt.getTotalQuantity(),
      oldAvgPrice, rebuilt == null ? BigDecimal.ZERO : rebuilt.getAvgPurchasePrice());
    return changed;
  }
}
