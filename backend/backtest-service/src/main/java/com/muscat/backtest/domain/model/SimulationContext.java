package com.muscat.backtest.domain.model;

import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

//시뮬레이션 실행에 필요한 컨텍스트 데이터
public record SimulationContext(
  SimulationRequest request,
  RunOptions options,
  OHLCPriceDto purchaseData,
  FxRateDto purchaseFxRate,
  BigDecimal valuationPrice,    // 평가일 주가 (USD)
  LocalDate priceDate,          // 평가일 주가의 날짜
  FxRateDto currentFxRate,
  DividendHistoryDto dividendHistory,
  Map<LocalDate, OHLCPriceDto> priceMap  // 매수일 5일 전 ~ 평가일 일봉
) {

  public LocalDate valuationDate() {
    return options.valuationDate();
  }
}
