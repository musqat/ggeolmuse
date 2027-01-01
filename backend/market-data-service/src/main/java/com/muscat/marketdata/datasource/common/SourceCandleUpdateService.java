package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.common.enums.CandleSaveOutcome;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.datasource.common.MarketDataProvider.CandleSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.DividendSource;
import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.repository.DividendRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.support.CandleMerge;
import com.muscat.marketdata.domain.service.support.CollectionStats;
import com.muscat.marketdata.domain.service.support.DividendMerge;
import com.muscat.marketdata.infra.kafka.DividendEventProducer;
import com.muscat.marketdata.infra.kafka.SplitEventProducer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataAccessException;
import org.springframework.kafka.KafkaException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClientException;

// 켜진 공급원에서 받은 캔들 · 배당을 저장하고 이벤트를 발행
@Slf4j
@Service
@RequiredArgsConstructor
public class SourceCandleUpdateService implements com.muscat.marketdata.domain.service.CandleUpdateService {

  private final CandleSource candleSource;
  private final DividendSource dividendSource;

  private final CandleRepository candleRepository;
  private final DividendRepository dividendRepository;
  private final AssetRepository assetRepository;

  private final DividendEventProducer dividendEventProducer;
  private final CollectionStats collectionStats;
  private final AssetEventPort assetEventPort;
  private final CandleService candleService;
  private final SplitEventProducer splitEventProducer;
  private final Clock clock;

  // 관리자 재수집 기본값과 같음(이 날부터 받을 때는 과거 종가 비교 안 함)
  static final LocalDate FULL_HISTORY_FROM = LocalDate.of(1970, 1, 1);

  // self-injection: saveBoth에서 proxy 통해 호출해야 REQUIRES_NEW가 실제로 적용됨
  @Lazy
  @Autowired
  private SourceCandleUpdateService self;

  // 봉(분할이 있으면 분할 기준 배당까지)을 트랜잭션 밖에서 받은 뒤 종목 하나의 저장 트랜잭션으로 넘김
  public CandleSave saveCandles(String symbol, LocalDate from, LocalDate to) {
    List<Candle> candles;
    List<DividendDto> dividends;
    try {
      candles = candleSource.fetchDailyAdjusted(symbol, from, to);
      if (candles == null || candles.isEmpty()) {
        collectionStats.recordSymbolEmpty();
        log.debug("[캔들저장] 데이터 없음: symbol={}", symbol);
        delistIfStale(symbol);
        return CandleSave.notSaved(CandleSaveOutcome.EMPTY);
      }
      // 받은 봉에 처음 보는 분할이 있을 때만 분할 기준 배당도 받음
      boolean newSplit = CandleMerge.hasSplit(candles)
        && !CandleMerge.newSplits(loadExisting(symbol, from, to), candles).isEmpty();
      dividends = newSplit ? dividendSource.fetchDividends(symbol, from, to) : List.of();
    } catch (SymbolNotFoundException e) {
      collectionStats.recordSymbolEmpty();
      delistIfStale(symbol);
      return CandleSave.notSaved(CandleSaveOutcome.EMPTY);
    } catch (RestClientException | DataAccessException e) {
      collectionStats.recordSymbolFailed();
      log.warn("[캔들저장] 실패: symbol={}, error={}", symbol, e.getMessage());
      return CandleSave.notSaved(e instanceof RestClientException ? CandleSaveOutcome.SOURCE_FAILED : CandleSaveOutcome.STORE_FAILED);
    }
    return self.storeCandles(symbol, from, to, candles, dividends);
  }

  // 공급원에 없거나 일봉을 비워 주는 활성 종목 가운데 마지막 일봉이 오래된 것만 오늘 날짜 · 일봉 끊김 사유로 내림(일봉이 없던 종목은 둠)
  private void delistIfStale(String symbol) {
    LocalDate today = LocalDate.now(clock);
    assetRepository.findById(symbol)
      .filter(a -> a.hasStaleCandles(today))
      .ifPresent(a -> {
        a.delistForNoCandles(today);
        assetRepository.save(a);
        candleService.evictDividendYieldOrder();
        log.info("[일봉끊김] 공급원에 일봉이 없고 마지막 일봉이 {}라 내림: symbol={}", a.getLatestDate(), symbol);
      });
  }

  // 받은 봉 · 분할 기준 배당을 종목 하나의 트랜잭션으로 저장(실패하면 그 종목만 롤백)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public CandleSave storeCandles(String symbol, LocalDate from, LocalDate to, List<Candle> candles,
                                 List<DividendDto> dividends) {
    try {
      Map<String, Candle> existing = loadExisting(symbol, from, to);
      List<Candle> newSplits = CandleMerge.newSplits(existing, candles);
      boolean rescaled = CandleMerge.scaleChanged(existing, candles) || !newSplits.isEmpty();
      // 겹치는 봉이 없으면(긴 빈 구간) 그 사이 분할을 알 수 없어 분할과 같이 봄
      if ((rescaled || !CandleMerge.overlaps(existing, candles)) && isPartialWindow(symbol, from)) {
        resyncFullHistory(symbol, to);
        return CandleSave.notSaved(CandleSaveOutcome.RESYNC_REQUESTED);
      }

      if (isFullHistory(from)) {
        deleteBeforeGap(symbol, CandleMerge.datesBeforeGap(existing, candles));
      }

      // 받은 기간 앞의 가격 · 배당은 분할만큼, 수정 종가는 분할과 새 배당만큼 맞춤(값을 고치기 전에 비율을 구함)
      scalePricesBefore(symbol, existing, CandleMerge.priceShifts(existing, candles));
      CandleMerge.adjustedShift(existing, candles).ifPresent(shift -> {
        int scaled = candleRepository.scaleAdjustedCloseBefore(symbol, shift.currency(), shift.date(), shift.ratio());
        collectionStats.recordAdjustedScale();
        log.info("[캔들저장] 받은 기간 앞 수정 종가를 맞춤: symbol={}, {} 앞 {}일, 비율={}",
          symbol, shift.date(), scaled, shift.ratio());
      });

      CandleMerge.Result merged = CandleMerge.merge(existing, candles);
      int inserted = merged.inserts().isEmpty() ? 0 : candleRepository.insertIgnoringExisting(merged.inserts());
      // 새로 넣은 날은 시세 없던 날이라 캐시에 없음, 고친 날만 비움
      if (!merged.updatedDates().isEmpty()) {
        afterCommit(() -> candleService.evictOhlc(symbol, merged.updatedDates()));
      }

      // 최신 캔들을 asset에 비정규화 (summary 조회 성능용)
      candles.stream()
        .max(Comparator.comparing(Candle::getDate))
        .ifPresent(latest -> assetRepository.findById(symbol).ifPresent(asset -> {
          boolean touched = asset.updateLatestClose(latest.getClose(), latest.getDate());
          // 전 기간을 받았으면 받은 최신 봉 날짜 기록(분할 찾기가 이 날짜 뒤에 난 분할만 봄)
          if (isFullHistory(from)) {
            asset.markFullHistoryThrough(latest.getDate());
            touched = true;
          }
          if (asset.reviveByCandle(latest.getDate(), LocalDate.now(clock))) {
            touched = true;
            afterCommit(candleService::evictDividendYieldOrder);
            log.info("[일봉끊김] 일봉이 다시 들어와 되살림: symbol={}, 최신 일봉={}", symbol, latest.getDate());
          }
          if (touched) {
            assetRepository.save(asset);
          }
        }));

      if (!newSplits.isEmpty()) {
        saveDividendsWithSplits(from, to, dividends, newSplits);
      }
      newSplits.forEach(split ->
        splitEventProducer.publishSplitDetected(symbol, split.getDate(), split.getSplitCoefficient()));

      collectionStats.recordSymbol(inserted, merged.updatedDates().size());
      log.debug("[캔들저장] 완료: symbol={}, 받음={}, 신규={}, 갱신={}",
        symbol, candles.size(), inserted, merged.updatedDates().size());
      return CandleSave.saved(candles.size());
    } catch (DataAccessException | KafkaException | MarketDataException e) {
      rollbackThisSymbol();
      collectionStats.recordSymbolFailed();
      log.warn("[캔들저장] 실패: symbol={}, error={}", symbol, e.getMessage());
      return CandleSave.notSaved(CandleSaveOutcome.STORE_FAILED);
    }
  }

  // 배당을 트랜잭션 밖에서 받은 뒤 종목 하나의 저장 트랜잭션으로 넘김
  public int saveDividends(String symbol, LocalDate from, LocalDate to) {
    List<DividendDto> dtos;
    try {
      dtos = dividendSource.fetchDividends(symbol, from, to);
    } catch (RestClientException e) {
      log.warn("[배당저장] 실패: symbol={}, error={}", symbol, e.getMessage());
      return 0;
    }
    if (dtos == null || dtos.isEmpty()) {
      log.debug("[배당저장] 데이터 없음: symbol={}", symbol);
      return 0;
    }
    return self.storeDividends(symbol, from, to, dtos);
  }

  // 받은 배당 가운데 바뀐 것만 종목 하나의 트랜잭션으로 저장(실패하면 그 종목만 롤백)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public int storeDividends(String symbol, LocalDate from, LocalDate to, List<DividendDto> dtos) {
    try {
      DividendMerge.Result merged = DividendMerge.merge(dividendRepository, dtos, from, to);
      List<Dividend> rows = merged.changes().stream().map(DividendMerge.Change::row).toList();
      List<Dividend> announced = Stream.concat(rows.stream(), merged.moved().stream()).toList();
      if (announced.isEmpty()) {
        log.debug("[배당저장] 바뀐 배당 없음, 저장 스킵: symbol={}", symbol);
        return 0;
      }

      dividendRepository.saveAll(rows);
      deleteMoved(merged.moved());
      afterCommit(candleService::evictDividendYieldOrder);

      announceDividends(announced);
      collectionStats.recordDividends(announced.size());
      log.debug("[배당저장] 완료: symbol={}, count={}", symbol, announced.size());

      return announced.size();
    } catch (DataAccessException | KafkaException | MarketDataException e) {
      rollbackThisSymbol();
      log.warn("[배당저장] 실패: symbol={}, error={}", symbol, e.getMessage());
      return 0;
    }
  }

  public int saveBoth(String symbol, LocalDate from, LocalDate to) {
    CandleSave candles = self.saveCandles(symbol, from, to);
    int c = candles.count();
    int d = candles.isSaved() ? self.saveDividends(symbol, from, to) : 0;
    log.debug("[YF-데이터저장] {} 캔들={}, 배당={}", symbol, c, d);
    return c + d;
  }

  private Map<String, Candle> loadExisting(String symbol, LocalDate from, LocalDate to) {
    return candleRepository
      .findBySymbolAndDateBetweenOrderByDateAsc(symbol, from, to)
      .stream()
      .collect(Collectors.toMap(CandleMerge::key, c -> c, (a, b) -> a));
  }

  // 분할 기준으로 바뀐 주당 배당을 캔들과 같은 트랜잭션에 저장
  private void saveDividendsWithSplits(LocalDate from, LocalDate to, List<DividendDto> dividends, List<Candle> splits) {
    DividendMerge.Result merged = DividendMerge.merge(dividendRepository, dividends, from, to);
    List<DividendMerge.Change> changes = merged.changes();
    if (changes.isEmpty() && merged.moved().isEmpty()) {
      return;
    }
    dividendRepository.saveAll(changes.stream().map(DividendMerge.Change::row).toList());
    deleteMoved(merged.moved());
    afterCommit(candleService::evictDividendYieldOrder);
    // 분할로만 바뀐 지난 배당은 배당 이벤트에서 제외
    List<Dividend> announced = Stream.concat(
      changes.stream().filter(change -> !change.isSplitOnly(splits)).map(DividendMerge.Change::row),
      merged.moved().stream()).toList();
    if (!announced.isEmpty()) {
      announceDividends(announced);
    }
    collectionStats.recordDividends(changes.size() + merged.moved().size());
  }

  // 트랜잭션 안에서 보내 발행이 실패하면 저장도 되돌리고, 커밋 뒤에 한 번 더 보내 받는 쪽이 새 배당을 읽음
  private void announceDividends(List<Dividend> dividends) {
    dividendEventProducer.publishBatch(dividends);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      afterCommit(() -> republishDividends(dividends));
    }
  }

  private void republishDividends(List<Dividend> dividends) {
    try {
      dividendEventProducer.publishBatch(dividends);
    } catch (KafkaException | MarketDataException e) {
      log.warn("[배당저장] 커밋 뒤 배당 이벤트를 다시 보내지 못함: symbol={}, count={}, error={}",
        dividends.getFirst().getSymbol(), dividends.size(), e.getMessage());
    }
  }

  // 배당락일이 옮겨지기 전 날짜의 배당 지우기
  private void deleteMoved(List<Dividend> moved) {
    if (moved.isEmpty()) {
      return;
    }
    dividendRepository.deleteAll(moved);
    log.info("[배당저장] 배당락일이 옮겨진 배당을 지움: symbol={}, 옛 배당락일={}",
      moved.getFirst().getSymbol(), moved.stream().map(Dividend::getExDate).toList());
  }

  // 실패한 종목 트랜잭션만 조용히 롤백
  private static void rollbackThisSymbol() {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
    }
  }

  // 종목 코드를 전에 쓰던 회사의 일봉 · 배당을 지우고 지운 배당을 이벤트로 알림
  private void deleteBeforeGap(String symbol, List<LocalDate> dates) {
    if (dates.isEmpty()) {
      return;
    }
    LocalDate last = dates.getLast();
    long candles = candleRepository.deleteBefore(symbol, last.plusDays(1));
    afterCommit(() -> candleService.evictOhlc(symbol, dates));

    List<Dividend> dividends = dividendRepository.findBySymbolsAndDateRange(List.of(symbol), FULL_HISTORY_FROM, last);
    if (!dividends.isEmpty()) {
      dividendRepository.deleteAll(dividends);
      afterCommit(candleService::evictDividendYieldOrder);
      announceDividends(dividends);
    }
    log.info("[캔들저장] 긴 빈 구간 앞의 옛 데이터를 지움: symbol={}, 마지막 날짜={}, 일봉={}, 배당={}",
      symbol, last, candles, dividends.size());
  }

  // 공급원이 더는 주지 않는 앞쪽 봉 · 배당에 분할 비율을 곱함
  private void scalePricesBefore(String symbol, Map<String, Candle> existing, List<CandleMerge.PriceShift> shifts) {
    if (shifts.isEmpty()) {
      return;
    }
    for (CandleMerge.PriceShift shift : shifts) {
      int candles = candleRepository.scalePricesBefore(symbol, shift.currency(), shift.date(), shift.ratio());
      long dividends = dividendRepository.scaleAmountsBefore(symbol, shift.date(), shift.ratio());
      log.info("[캔들저장] 받은 기간 앞 가격을 분할 기준으로 맞춤: symbol={}, {} 앞 일봉={}, 배당={}, 비율={}",
        symbol, shift.date(), candles, dividends, shift.ratio());
    }
    List<LocalDate> dates = existing.values().stream().map(Candle::getDate)
      .filter(date -> date.isBefore(shifts.getFirst().date())).distinct().toList();
    afterCommit(() -> candleService.evictOhlc(symbol, dates));
    afterCommit(candleService::evictDividendYieldOrder);
  }

  private static boolean isFullHistory(LocalDate from) {
    return from != null && !from.isAfter(FULL_HISTORY_FROM);
  }

  // 1970년부터 받을 때는 비교 안 함(비교하면 1970년 이전 데이터가 있는 종목에서 재수집이 되풀이됨)
  private boolean isPartialWindow(String symbol, LocalDate from) {
    return from != null && from.isAfter(FULL_HISTORY_FROM)
      && candleRepository.existsBySymbolAndDateBefore(symbol, from);
  }

  // 덮어쓰지 않아 재수집 요청이 실패해도 다음 수집에서 같은 차이가 다시 보임(주당 배당도 분할 기준으로 바뀌어 같이 받음)
  private void resyncFullHistory(String symbol, LocalDate to) {
    assetRepository.findById(symbol).ifPresent(asset ->
      assetEventPort.publishAssetCreated(asset, true, FULL_HISTORY_FROM, to, true));
    collectionStats.recordSplitResync();
    log.info("[캔들저장] 분할이나 긴 빈 구간이 보여 배당까지 전 기간을 다시 받는다: symbol={}", symbol);
  }

  // 트랜잭션 안이면 커밋 뒤에, 밖이면 바로(커밋 전에 비우면 옛 값이 다시 캐시됨)
  private static void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        action.run();
      }
    });
  }
}
