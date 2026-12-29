package com.muscat.marketdata.domain.port;

import com.muscat.marketdata.domain.entity.Asset;
import java.time.LocalDate;

// 종목 추가 · 재수집 이벤트 발행 포트(받은 쪽이 일봉 · 배당을 모음)
public interface AssetEventPort {

  // 트랜잭션 밖에서 브로커로 바로 보내지 못하면 예외
  void publishAssetCreated(Asset asset, boolean collectData, LocalDate fromDate, LocalDate toDate,
                           boolean includeDividends);

  // 일봉 · 배당 다시 받기를 발행하고 브로커가 받은 것까지 확인(못 받으면 예외)
  void publishRecollect(Asset asset, LocalDate fromDate, LocalDate toDate);
}
