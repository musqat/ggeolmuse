package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AdminJobRunRepository;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/** 전체 다시 받기 발행을 요청 밖에서(1만 건 넘게 보내면 게이트웨이 30초를 넘김) */
@Slf4j
@Service
@RequiredArgsConstructor
public class CandleRefreshAllPublisher {

  // 발행을 멈추는 연속 실패 수(브로커가 없으면 한 번에 5초)
  private static final int MAX_CONSECUTIVE_FAILURES = 3;

  private final AssetEventPort assetEventPort;
  private final AdminJobRunRepository adminJobRunRepository;

  // 멈추면 실행 기록을 지움(바로 다시 누를 수 있게)
  @Async
  public void publish(String jobName, List<Asset> assets, LocalDate from, LocalDate to) {
    long started = System.currentTimeMillis();
    int published = 0;
    int consecutiveFailures = 0;
    for (Asset asset : assets) {
      try {
        assetEventPort.publishAssetCreated(asset, true, from, to, true);
        published++;
        consecutiveFailures = 0;
      } catch (Exception e) {
        consecutiveFailures++;
        log.warn("전체 캔들 재수집 발행 실패: symbol={}, error={}", asset.getSymbol(), e.getMessage());
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
          adminJobRunRepository.deleteById(jobName);
          log.error("전체 캔들 재수집 발행이 연달아 {}번 실패해 멈춤: {}/{}개", MAX_CONSECUTIVE_FAILURES, published, assets.size());
          return;
        }
      }
    }
    log.info("전체 캔들 재수집 발행 끝: {}개, {}초, from={}",
      published, (System.currentTimeMillis() - started) / 1000, from);
  }
}
