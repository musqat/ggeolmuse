package com.muscat.marketdata.domain.port;

import com.muscat.marketdata.domain.entity.Asset;
import java.time.LocalDate;

// 종목 추가 · 재수집 이벤트 발행 포트(받은 쪽이 일봉 · 배당을 모음)
public interface AssetEventPort {

  void publishAssetCreated(Asset asset, boolean collectData, LocalDate fromDate, LocalDate toDate,
                           boolean includeDividends);
}
