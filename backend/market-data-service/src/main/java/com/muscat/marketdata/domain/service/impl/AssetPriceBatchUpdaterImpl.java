package com.muscat.marketdata.domain.service.impl;

import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.domain.service.AssetPriceBatchUpdater;
import com.muscat.marketdata.domain.service.AssetService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 활성 종목 가격 갱신(단건 갱신의 캐시 비우기가 프록시를 거치게 다른 빈에서 호출)
@Slf4j
@Service
@RequiredArgsConstructor
public class AssetPriceBatchUpdaterImpl implements AssetPriceBatchUpdater {

  private final AssetService assetService;

  // 한 종목이 실패해도 다음 종목으로(성공한 수 반환)
  @Override
  public int updateAllPrices() {
    List<String> symbols = assetService.getActiveSymbols();
    int updated = 0;
    for (String symbol : symbols) {
      try {
        assetService.updateAssetPrice(symbol);
        updated++;
      } catch (MarketDataException e) {
        log.warn("캔들 데이터 업데이트 실패: symbol={}, code={}, message={}",
          symbol, e.getErrorCode(), e.getErrorMessage());
      } catch (Exception e) {
        log.warn("캔들 데이터 업데이트 실패: symbol={}", symbol, e);
      }
    }
    log.info("캔들 전체 업데이트 완료: {}개 중 {}개", symbols.size(), updated);
    return updated;
  }
}
