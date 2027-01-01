package com.muscat.trade.domain.service.impl;

import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.trade.common.constants.TradeScales;
import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.domain.dto.SplitApplyResult;
import com.muscat.trade.domain.dto.SplitRatio;
import com.muscat.trade.domain.dto.TradePosition;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.entity.StockSplit;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.port.DividendReconcilePort;
import com.muscat.trade.domain.port.MarketDataPort;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.StockSplitRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.StockSplitService;
import com.muscat.trade.domain.service.support.HoldingsRebuilder;
import com.muscat.trade.domain.service.support.SplitPricing;
import com.muscat.trade.domain.service.support.TradeOrder;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 분할 전 체결을 분할 기준 수량 · 체결가로 맞추고 보유 · 배당 몫을 다시 계산
@Slf4j
@Service
public class StockSplitServiceImpl implements StockSplitService {

  // 체결 수량 칸의 마지막 자리 한 단위
  private static final BigDecimal MIN_QUANTITY = BigDecimal.ONE.movePointLeft(TradeScales.QUANTITY);

  private final TradeRepository tradeRepository;
  private final StockSplitRepository stockSplitRepository;
  private final HoldingsRepository holdingsRepository;
  private final MarketDataPort marketDataPort;
  private final HoldingsRebuilder holdingsRebuilder;
  private final DividendReconcilePort dividendReconcilePort;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;
  // 분할을 반영하지 못한 체결 수(사유: 시세 없음 · 체결가가 어느 쪽에도 안 맞음 · 수량이 보유량 칸을 넘음)
  private final Counter noPriceTrades;
  private final Counter ambiguousTrades;
  private final Counter overflowTrades;

  public StockSplitServiceImpl(TradeRepository tradeRepository, StockSplitRepository stockSplitRepository,
                               HoldingsRepository holdingsRepository, MarketDataPort marketDataPort,
                               HoldingsRebuilder holdingsRebuilder, DividendReconcilePort dividendReconcilePort,
                               TransactionTemplate transactionTemplate, Clock clock, MeterRegistry meterRegistry) {
    this.tradeRepository = tradeRepository;
    this.stockSplitRepository = stockSplitRepository;
    this.holdingsRepository = holdingsRepository;
    this.marketDataPort = marketDataPort;
    this.holdingsRebuilder = holdingsRebuilder;
    this.dividendReconcilePort = dividendReconcilePort;
    this.transactionTemplate = transactionTemplate;
    this.clock = clock;
    // 시작 때 0 으로 등록(첫 증가 때 생긴 시계열은 increase 가 첫 값을 못 셈)
    this.noPriceTrades = meterRegistry.counter("trade.split.unresolved", "reason", "no_price");
    this.ambiguousTrades = meterRegistry.counter("trade.split.unresolved", "reason", "ambiguous");
    this.overflowTrades = meterRegistry.counter("trade.split.unresolved", "reason", "overflow");
  }

  private record Applied(int trades, List<TradePosition> positions) {
  }

  private record DayRange(BigDecimal low, BigDecimal high, BigDecimal adjustedClose) {
  }

  // 수량을 한 번에 반올림하는 체결 묶음
  private record QuantityGroup(Long accountId, TradeType type, TradeStatus status) {
  }

  // 분할을 날짜 순으로 다시 판정해 체결가에 아직 안 들어간 것만 반영(시세 조회는 트랜잭션 시작 전, 기록 여부와 상관없이 판정)
  @Override
  public SplitApplyResult apply(String symbol, List<SplitRatio> splits) {
    List<SplitRatio> valid = splits.stream()
      .filter(StockSplitServiceImpl::valid)
      .sorted(Comparator.comparing(SplitRatio::date))
      .toList();
    if (valid.isEmpty()) {
      return new SplitApplyResult(0, 0);
    }

    Map<LocalDate, DayRange> ranges = rangesBefore(symbol, valid.getLast().date());
    Applied applied = adjustRetryingDuplicate(symbol, valid, ranges);
    int reconcileFailed = (int) applied.positions().stream().filter(p -> !requestDividendReconcile(p)).count();
    log.info("분할 반영: symbol={}, splits={}, 맞춘 체결={}, 자리={}, 재계산 요청 실패={}", symbol, valid,
      applied.trades(), applied.positions().size(), reconcileFailed);
    return new SplitApplyResult(applied.trades(), reconcileFailed);
  }

  // 같은 분할을 동시에 반영한 트랜잭션이 먼저 기록해 유니크 제약에 걸리면 한 번 더(기록된 분할이 없으면 유니크 제약이 아닌 위반이라 그대로 예외)
  private Applied adjustRetryingDuplicate(String symbol, List<SplitRatio> splits, Map<LocalDate, DayRange> ranges) {
    try {
      return Objects.requireNonNull(transactionTemplate.execute(status -> adjust(symbol, splits, ranges)));
    } catch (DataIntegrityViolationException e) {
      boolean recorded = splits.stream()
        .anyMatch(split -> stockSplitRepository.existsBySymbolAndSplitDate(symbol, split.date()));
      if (!recorded) {
        throw e;
      }
      log.info("같은 분할이 먼저 기록돼 다시 반영: symbol={}, splits={}", symbol, splits);
      return Objects.requireNonNull(transactionTemplate.execute(status -> adjust(symbol, splits, ranges)));
    }
  }

  // 체결마다 체결가에 아직 안 들어간 뒤쪽 분할만 곱하고, 바뀐 자리의 보유를 다시 쌓고 분할마다 맞춘 수를 기록
  private Applied adjust(String symbol, List<SplitRatio> splits, Map<LocalDate, DayRange> ranges) {
    List<BigDecimal> ratios = splits.stream().map(SplitRatio::ratio).toList();
    List<Trade> trades = withPrices(symbol, ranges,
      tradeRepository.findBySymbolAndTradeDateBeforeOrderByIdAsc(symbol, splits.getLast().date()));
    LocalDateTime now = LocalDateTime.now(clock);
    Map<Trade, Integer> pendingSplits = new LinkedHashMap<>();

    for (Trade trade : trades) {
      int later = (int) splits.stream().filter(split -> split.date().isAfter(trade.getTradeDate())).count();
      DayRange range = ranges.get(trade.getTradeDate());
      OptionalInt count = SplitPricing.pendingCount(trade.getPrice(), range.low(), range.high(), range.adjustedClose(),
        ratios.subList(ratios.size() - later, ratios.size()));
      if (count.isEmpty()) {
        log.warn("체결가로 분할 전후를 가리지 못해 맞추지 않음: tradeId={}, symbol={}, tradeDate={}, price={}",
          trade.getId(), symbol, trade.getTradeDate(), trade.getPrice());
        ambiguousTrades.increment();
        continue;
      }
      if (count.getAsInt() == 0) {
        continue;
      }
      pendingSplits.put(trade, count.getAsInt());
    }

    Map<Trade, BigDecimal> factors = factorsThatFit(pendingSplits, ratios);
    int[] adjustedBySplit = new int[splits.size()];
    for (Trade trade : factors.keySet()) {
      for (int i = splits.size() - pendingSplits.get(trade); i < splits.size(); i++) {
        adjustedBySplit[i]++;
      }
    }

    applyQuantities(factors, now);
    Set<TradePosition> positions = factors.keySet().stream()
      .map(StockSplitServiceImpl::positionOf)
      .collect(Collectors.toCollection(LinkedHashSet::new));
    positions.forEach(p -> holdingsRebuilder.rebuild(p.userId(), p.accountId(), p.symbol(), false));
    record(symbol, splits, adjustedBySplit, now);
    return new Applied(factors.size(), List.copyOf(positions));
  }

  // 체결일 시세가 다 있는 계좌의 체결(없는 체결은 세고, 시세가 하나도 없으면 시세 없음 예외)
  private List<Trade> withPrices(String symbol, Map<LocalDate, DayRange> ranges, List<Trade> trades) {
    List<Trade> unpriced = trades.stream().filter(trade -> !ranges.containsKey(trade.getTradeDate())).toList();
    if (unpriced.isEmpty()) {
      return trades;
    }
    log.warn("체결일 시세가 없어 그 계좌는 분할을 반영하지 않음: symbol={}, 체결={}", symbol,
      unpriced.stream().map(Trade::getId).toList());
    noPriceTrades.increment(unpriced.size());
    if (ranges.isEmpty()) {
      throw new TradeException(TradeResponse.PRICE_DATA_UNAVAILABLE);
    }
    Set<TradePosition> skipped = unpriced.stream().map(StockSplitServiceImpl::positionOf).collect(Collectors.toSet());
    return trades.stream().filter(trade -> !skipped.contains(positionOf(trade))).toList();
  }

  // 체결마다 곱할 비율(반영하면 수량이 보유량 칸을 넘는 계좌의 체결은 세고 뺌)
  private Map<Trade, BigDecimal> factorsThatFit(Map<Trade, Integer> pendingSplits, List<BigDecimal> ratios) {
    Map<TradePosition, List<Trade>> byPosition = pendingSplits.keySet().stream()
      .collect(Collectors.groupingBy(StockSplitServiceImpl::positionOf, LinkedHashMap::new, Collectors.toList()));
    Map<Trade, BigDecimal> factors = new LinkedHashMap<>();
    byPosition.forEach((position, trades) -> {
      Map<Trade, BigDecimal> own = new LinkedHashMap<>();
      trades.forEach(trade -> own.put(trade, SplitPricing.lastProduct(ratios, pendingSplits.get(trade))));
      if (fits(position, own)) {
        factors.putAll(own);
        return;
      }
      log.warn("분할을 반영하면 수량이 보유량 칸을 넘어 맞추지 않음: accountId={}, symbol={}, 체결={}",
        position.accountId(), position.symbol(), trades.size());
      overflowTrades.increment(trades.size());
    });
    return factors;
  }

  // 체결 하나하나와, 보유 · 정산을 기다리는 매수에 늘어나는 몫을 더한 수량이 모두 보유량 칸에 들어가는지
  private boolean fits(TradePosition position, Map<Trade, BigDecimal> factors) {
    BigDecimal grown = BigDecimal.ZERO;
    for (Map.Entry<Trade, BigDecimal> entry : factors.entrySet()) {
      Trade trade = entry.getKey();
      BigDecimal after = trade.getQuantity().multiply(entry.getValue());
      if (after.compareTo(Holdings.MAX_QUANTITY) > 0) {
        return false;
      }
      if (trade.getStatus() != TradeStatus.CANCELLED) {
        BigDecimal change = after.subtract(trade.getQuantity());
        grown = trade.getTradeType() == TradeType.BUY ? grown.add(change) : grown.subtract(change);
      }
    }
    BigDecimal held = holdingsRepository.findByUserIdAndAccountIdAndSymbol(position.userId(), position.accountId(),
      position.symbol()).map(Holdings::getTotalQuantity).orElse(BigDecimal.ZERO);
    BigDecimal pending = tradeRepository.sumPendingBuyQuantity(position.userId(), position.accountId(),
      position.symbol()).orElse(BigDecimal.ZERO);
    return held.add(pending).add(grown).compareTo(Holdings.MAX_QUANTITY) <= 0;
  }

  private static TradePosition positionOf(Trade trade) {
    return new TradePosition(trade.getUserId(), trade.getAccountId(), trade.getSymbol());
  }

  // 계좌 · 매수매도 · 상태마다 거래일 순서로 수량 × 비율을 누적해 반올림하고 직전 누적과의 차이를 체결 수량으로(0 이하면 가장 작은 수량)
  private static void applyQuantities(Map<Trade, BigDecimal> factors, LocalDateTime at) {
    Map<QuantityGroup, List<Trade>> groups = factors.keySet().stream()
      .sorted(TradeOrder.LEDGER)
      .collect(Collectors.groupingBy(t -> new QuantityGroup(t.getAccountId(), t.getTradeType(), t.getStatus()),
        LinkedHashMap::new, Collectors.toList()));
    for (List<Trade> group : groups.values()) {
      BigDecimal exact = BigDecimal.ZERO;
      BigDecimal rounded = BigDecimal.ZERO;
      for (Trade trade : group) {
        BigDecimal factor = factors.get(trade);
        exact = exact.add(trade.getQuantity().multiply(factor));
        BigDecimal quantity = exact.setScale(TradeScales.QUANTITY, RoundingMode.HALF_UP).subtract(rounded)
          .max(MIN_QUANTITY);
        trade.applySplit(factor, quantity, at);
        rounded = rounded.add(quantity);
      }
    }
  }

  // 분할마다 맞춘 체결 수를 더해 기록(처음 보는 분할은 새 줄)
  private void record(String symbol, List<SplitRatio> splits, int[] adjustedBySplit, LocalDateTime now) {
    for (int i = 0; i < splits.size(); i++) {
      SplitRatio split = splits.get(i);
      Optional<StockSplit> stored = stockSplitRepository.findBySymbolAndSplitDate(symbol, split.date());
      if (stored.isEmpty()) {
        stockSplitRepository.save(StockSplit.of(symbol, split.date(), split.ratio(), adjustedBySplit[i], now));
      } else if (adjustedBySplit[i] > 0) {
        stored.get().addAdjusted(adjustedBySplit[i], now);
      }
    }
  }

  // 분할일 전 가장 이른 체결의 거래일부터 분할 전날까지 저가 · 고가(비었으면 종가, 체결이 없으면 묻지 않음)
  private Map<LocalDate, DayRange> rangesBefore(String symbol, LocalDate splitDate) {
    Optional<Trade> first = tradeRepository.findFirstBySymbolAndTradeDateBeforeOrderByTradeDateAsc(symbol, splitDate);
    if (first.isEmpty()) {
      return Map.of();
    }
    return marketDataPort.getOHLCPriceRange(symbol, first.get().getTradeDate().toString(),
        splitDate.minusDays(1).toString()).stream()
      .filter(candle -> candle.date() != null && candle.closePrice() != null)
      .collect(Collectors.toMap(OHLCPriceDto::date, StockSplitServiceImpl::rangeOf, (a, b) -> a));
  }

  private static DayRange rangeOf(OHLCPriceDto candle) {
    return new DayRange(Objects.requireNonNullElse(candle.lowPrice(), candle.closePrice()),
      Objects.requireNonNullElse(candle.highPrice(), candle.closePrice()), candle.adjustedClose());
  }

  private boolean requestDividendReconcile(TradePosition position) {
    try {
      dividendReconcilePort.request(position.userId(), position.accountId(), position.symbol());
      return true;
    } catch (RuntimeException e) {
      log.warn("분할 뒤 배당 몫 재계산 요청 실패: accountId={}, symbol={}, error={}",
        position.accountId(), position.symbol(), e.getMessage());
      return false;
    }
  }

  private static boolean valid(SplitRatio split) {
    return split.date() != null && split.ratio() != null && split.ratio().signum() > 0
      && split.ratio().compareTo(BigDecimal.ONE) != 0;
  }
}
