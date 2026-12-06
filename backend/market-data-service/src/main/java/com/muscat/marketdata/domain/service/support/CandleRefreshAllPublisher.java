package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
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

  private final AssetEventPort assetEventPort;

  @Async
  public void publish(List<Asset> assets, LocalDate from, LocalDate to) {
    long started = System.currentTimeMillis();
    for (Asset asset : assets) {
      assetEventPort.publishAssetCreated(asset, true, from, to, true);
    }
    log.info("전체 캔들 재수집 발행 끝: {}개, {}초, from={}",
      assets.size(), (System.currentTimeMillis() - started) / 1000, from);
  }
}
