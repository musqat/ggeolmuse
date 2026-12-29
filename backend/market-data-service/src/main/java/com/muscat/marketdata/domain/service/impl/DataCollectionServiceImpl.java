package com.muscat.marketdata.domain.service.impl;

import com.muscat.marketdata.common.enums.CandleSaveOutcome;
import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.CandleUpdateService;
import com.muscat.marketdata.domain.service.DataCollectionService;
import com.muscat.marketdata.domain.service.support.CandleRefreshAllPublisher;
import com.muscat.messaging.event.AssetCreatedEvent;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 종목 하나의 캔들 · 배당 수집
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataCollectionServiceImpl implements DataCollectionService {

  private final CandleUpdateService candleUpdateService;
  private final AssetRepository assetRepository;
  private final CandleRepository candleRepository;
  private final MarketDataProperties properties;
  private final CandleService candleService;

  // 컨슈머 스레드에서 그대로 수집(병렬도는 리스너 동시성, ACK 는 수집 뒤)
  @Override
  public void collect(AssetCreatedEvent event) {
    log.debug("수집 시작: symbol={}", event.getSymbol());

    int candleCount = 0;
    int dividendCount = 0;

    try {
      // 이 종목의 캔들이 처음 들어오는 수집인지
      boolean firstCollection = candleRepository.findFirstBySymbolOrderByDateDesc(event.getSymbol()).isEmpty();
      CandleSave candles = candleUpdateService.saveCandles(
        event.getSymbol(),
        event.getFromDate(),
        event.getToDate()
      );
      candleCount = candles.count();
      requireFullHistory(event, candles.outcome());
      // 지수는 배당 없이 캔들만, 캔들을 저장하지 않은 날은 배당도 건너뜀(분할 기준 배당이 분할보다 먼저 저장되지 않게)
      if (candles.isSaved() && event.isIncludeDividends() && !Asset.INDEX_TYPE.equals(event.getAssetType())) {
        dividendCount = candleUpdateService.saveDividends(
          event.getSymbol(),
          event.getFromDate(),
          event.getToDate()
        );
      }
      // ETF 를 비활성으로 돌리면 활성 종목이 바뀌어 배당수익률 순서 캐시를 비움
      if (firstCollection && candleCount > 0 && deactivateThinEtf(event.getSymbol())) {
        candleService.evictDividendYieldOrder();
      }
      log.debug("수집 완료: symbol={}, 캔들={}, 배당={}", event.getSymbol(), candleCount, dividendCount);
    } catch (Exception e) {
      log.error("수집 실패: symbol={}, error={}", event.getSymbol(), e.getMessage(), e);

      // 예상 밖 실패와 전 기간 받기 실패는 재시도 · .DLT 로
      throw e;
    }
  }

  // 전 기간 받기는 매일 수집이 메우지 않아 실패하면 예외(재시도 · .DLT 로)
  private static void requireFullHistory(AssetCreatedEvent event, CandleSaveOutcome outcome) {
    if (event.getFromDate() == null || event.getFromDate().isAfter(CandleRefreshAllPublisher.FULL_FROM)) {
      return;
    }
    if (outcome == CandleSaveOutcome.SOURCE_FAILED) {
      throw new MarketDataException(MarketDataResponse.DATA_SOURCE_FAILED);
    }
    if (outcome == CandleSaveOutcome.STORE_FAILED) {
      throw new MarketDataException(MarketDataResponse.PRICE_SAVE_FAILED);
    }
  }

  // 거래가 거의 없는 ETF 는 첫 수집 뒤 비활성으로 돌림(갱신 대상과 화면에서 빠짐, 돌렸으면 true)
  private boolean deactivateThinEtf(String symbol) {
    Asset asset = assetRepository.findById(symbol).orElse(null);
    if (asset == null || !asset.isEtf() || !asset.isListed()) {
      return false;
    }
    MarketDataProperties.Etf rule = properties.getEtf();
    List<Candle> recent = candleRepository.findBySymbolOrderByDateDesc(symbol, PageRequest.of(0, rule.getVolumeWindow()));
    OptionalDouble average = recent.stream().map(Candle::getVolume).filter(Objects::nonNull)
      .mapToLong(Long::longValue).average();
    if (average.isPresent() && average.getAsDouble() < rule.getMinAverageVolume()) {
      asset.deactivate(InactiveReason.LOW_VOLUME);
      assetRepository.save(asset);
      log.info("평균 거래량이 기준 아래라 ETF 비활성: symbol={}, 평균={}", symbol, (long) average.getAsDouble());
      return true;
    }
    return false;
  }
}
