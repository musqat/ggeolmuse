package com.muscat.user.domain.account.port;

import com.muscat.commonlib.dto.FxRateDto;
import com.muscat.commonlib.dto.FxRateRangeDto;

// 환전의 최신 환율 · 허용 범위 조회 포트
public interface MarketDataPort {

  FxRateDto getLatestFxRate();

  FxRateRangeDto getFxRateRange();
}
