package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.datasource.common.MarketDataProvider.CandleSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.FxRateRepository;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 공급원과 상관없는 수집 스케줄러(캔들 · 배당 · 시가총액 · 환율, 설정 키 yahoo.scheduler.*)
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketDataScheduler {

  // 캔들 이벤트 발행을 멈추는 연속 실패 수(브로커가 없으면 한 번에 5초)
  private static final int MAX_CONSECUTIVE_FAILURES = 3;

  private final AssetRepository assetRepository;
  private final FxRateRepository fxRateRepository;
  private final AssetEventPort assetEventPort;
  private final CandleSource candleSource;
  private final MarketCapUpdater marketCapUpdater;
  private final FxDataCollector fxDataCollector;
  private final InitialCollectionCheck initialCollectionCheck;
  private final TaskRuns taskRuns;
  private final Clock clock;

  // 평소 1년(전 기간 백필은 이 값을 크게 잡고 한 번 돌린 뒤 되돌림)
  @Value("${yahoo.scheduler.candle.lookback-days:365}")
  private int candleLookbackDays;

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");

  /**
   * 캔들 · 배당 업데이트 - 평일 오전 7시 30분 KST
   */
  @Scheduled(cron = "${yahoo.scheduler.candle.cron:0 30 7 * * MON-FRI}",
    zone = "${yahoo.scheduler.zone:Asia/Seoul}")
  // 전 종목을 초당 10건으로 받으면 한 바퀴 25분 넘음
  @SchedulerLock(name = "yahooUpdateCandles", lockAtMostFor = "50m", lockAtLeastFor = "1m")
  public void updateCandles() {
    if (initialCollectionCheck.inProgress()) {
      log.info("=== [스케줄러] 초기 수집 진행 중 - 캔들 업데이트 스킵 ===");
      return;
    }

    log.info("=== [스케줄러] 캔들 업데이트 시작 ===");

    // 지수 표기를 모르는 공급원이면 지수는 뺌
    List<Asset> assets = candleSource.coversIndexes()
      ? assetRepository.findByActiveTrue()
      : assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE);
    log.info("[스케줄러] 업데이트 대상 종목: {}개", assets.size());

    LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("America/New_York")));
    LocalDate from = today.minusDays(candleLookbackDays);

    int published = 0;
    int consecutiveFailures = 0;
    for (Asset asset : assets) {
      try {
        // 일봉이 하나도 없으면 전 기간
        LocalDate start = asset.getLatestDate() != null ? from : SourceCandleUpdateService.FULL_HISTORY_FROM;
        assetEventPort.publishAssetCreated(asset, true, start, today, true);
        published++;
        consecutiveFailures = 0;
      } catch (Exception e) {
        consecutiveFailures++;
        log.warn("[스케줄러] 캔들 이벤트 발행 실패: symbol={}", asset.getSymbol(), e);
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
          log.error("[스케줄러] 캔들 이벤트 발행이 연달아 {}번 실패해 멈춤", MAX_CONSECUTIVE_FAILURES);
          return;
        }
      }
    }

    taskRuns.succeeded(TaskRuns.CANDLE_PUBLISH);
    log.info("=== [스케줄러] 캔들 업데이트 완료: {}개 이벤트 발행 ===", published);
  }

  /**
   * 시가총액 업데이트 - 매일 오전 10시 KST (평일)
   */
  @Scheduled(cron = "${yahoo.scheduler.marketcap.cron:0 0 10 * * MON-FRI}",
    zone = "${yahoo.scheduler.zone:Asia/Seoul}")
  @SchedulerLock(name = "yahooUpdateMarketCaps", lockAtMostFor = "30m", lockAtLeastFor = "5m")
  public void updateMarketCaps() {
    if (initialCollectionCheck.inProgress()) {
      log.info("=== [스케줄러] 초기 수집 진행 중 - 시가총액 업데이트 스킵 ===");
      return;
    }

    log.info("=== [스케줄러] 시가총액 업데이트 시작 ===");

    List<Asset> assets = assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE);
    int updated = marketCapUpdater.updateAll(assets);

    log.info("=== [스케줄러] 시가총액 업데이트 완료: {}개 ===", updated);
  }

  /**
   * 환율 업데이트 - 평일 11:10 · 15:00 KST(고시가 늦어 전 영업일 값으로 채운 날을 오후에 고침)
   */
  @Scheduled(cron = "${yahoo.scheduler.fx.cron:0 10 11 * * MON-FRI}",
    zone = "${yahoo.scheduler.zone:Asia/Seoul}")
  @Scheduled(cron = "${yahoo.scheduler.fx.afternoon-cron:0 0 15 * * MON-FRI}",
    zone = "${yahoo.scheduler.zone:Asia/Seoul}")
  @SchedulerLock(name = "yahooUpdateFxRates", lockAtMostFor = "10m", lockAtLeastFor = "1m")
  public void updateFxRates() {
    log.info("=== [스케줄러] 환율 업데이트 시작 ===");

    LocalDate today = LocalDate.now(clock.withZone(KST));
    fxDataCollector.collectSingleDate(today, true).ifPresentOrElse(
      fxRate -> {
        fxRateRepository.save(fxRate);
        taskRuns.succeeded(TaskRuns.FX);
        log.info("[스케줄러] 환율 업데이트 완료: {} -> {}", fxRate.getDate(), fxRate.getRate());
      },
      () -> log.warn("[스케줄러] 환율 데이터를 가져올 수 없음: date={}", today)
    );
  }
}
