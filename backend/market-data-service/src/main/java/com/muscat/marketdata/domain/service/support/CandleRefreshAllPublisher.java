package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.entity.AdminJobRun;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AdminJobRunRepository;
import com.muscat.marketdata.domain.repository.AssetRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 전체 다시 받기를 1분에 몇 종목씩 발행(한꺼번에 받으면 DB 의 디스크 · CPU 여유분이 바닥남, 자리를 DB 에 남겨 재시작 뒤 이어감) */
@Slf4j
@Service
@RequiredArgsConstructor
public class CandleRefreshAllPublisher {

  public static final String JOB_NAME = "candle-refresh-all";
  public static final LocalDate FULL_FROM = LocalDate.of(1970, 1, 1);

  // 1분에 발행하는 종목 수(db.t4g.micro 의 기본 디스크 · CPU 몫 안)
  static final int SYMBOLS_PER_MINUTE = 20;
  // 아침 일봉 갱신과 겹치지 않게 쉬는 시간(서울)
  private static final LocalTime PAUSE_FROM = LocalTime.of(7, 0);
  private static final LocalTime PAUSE_UNTIL = LocalTime.of(9, 0);
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

  private final AssetEventPort assetEventPort;
  private final AssetRepository assetRepository;
  private final AdminJobRunRepository adminJobRunRepository;
  private final Clock clock;

  // 파드가 둘이어도 1분에 한 번
  @Scheduled(fixedDelay = 60_000)
  @SchedulerLock(name = "candleRefreshAllPublish", lockAtMostFor = "5m", lockAtLeastFor = "55s")
  public void publishNext() {
    AdminJobRun run = adminJobRunRepository.findById(JOB_NAME).filter(AdminJobRun::isPublishing).orElse(null);
    if (run == null || paused()) {
      return;
    }

    List<Asset> assets = assetRepository.findByActiveTrueAndSymbolGreaterThanOrderBySymbolAsc(
      run.getCursorSymbol(), Limit.of(SYMBOLS_PER_MINUTE));
    if (assets.isEmpty()) {
      run.finishPublishing();
      log.info("전체 캔들 재수집 발행 끝: 대상 {}개", run.getPublished());
    } else {
      publish(run, assets);
    }
    adminJobRunRepository.save(run);
  }

  // 실패하면 그 종목부터 다음 차례에 다시 발행
  private void publish(AdminJobRun run, List<Asset> assets) {
    LocalDate to = LocalDate.now(clock.withZone(NEW_YORK));
    for (Asset asset : assets) {
      try {
        assetEventPort.publishAssetCreated(asset, true, FULL_FROM, to, true);
      } catch (Exception e) {
        log.warn("전체 캔들 재수집 발행 실패, 다음 차례에 다시: symbol={}, error={}", asset.getSymbol(), e.getMessage());
        return;
      }
      run.publishedThrough(asset.getSymbol());
    }
  }

  private boolean paused() {
    LocalTime now = LocalTime.now(clock.withZone(KST));
    return !now.isBefore(PAUSE_FROM) && now.isBefore(PAUSE_UNTIL);
  }
}
