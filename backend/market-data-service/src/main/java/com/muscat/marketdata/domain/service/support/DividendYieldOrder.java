package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.model.DividendYieldRule;
import com.muscat.marketdata.domain.model.ListedClose;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.DividendRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

// 배당수익률 정렬 순서를 캐시해 두는 서비스
@Service
@RequiredArgsConstructor
public class DividendYieldOrder {

  private final AssetRepository assetRepository;
  private final DividendRepository dividendRepository;

  // 유형 · 방향 · 기준일마다 상장 종목 전체의 티커 순서(불변 목록은 Redis 값에서 다시 읽지 못해 ArrayList)
  @Cacheable(cacheNames = "dividendYieldOrder", key = "#assetType + ':' + #ascending + ':' + #rule.today()")
  public List<String> symbols(String assetType, boolean ascending, DividendYieldRule rule) {
    List<ListedClose> listed = assetRepository.findListedCloses(assetType);
    Map<String, BigDecimal> yearly = YearlyDividends.bySymbol(
      dividendRepository.findListedRegularPayments(rule.from(), rule.specialRatio()), rule.today());
    Map<String, BigDecimal> percents = new HashMap<>();
    listed.forEach(asset -> percents.put(asset.symbol(), rule.percent(yearly.get(asset.symbol()), asset.latestClose())));

    // 수익률을 못 구한 종목은 방향과 상관없이 맨 뒤, 같은 값은 종목 코드순(listed 가 코드순)
    Comparator<BigDecimal> direction = ascending ? Comparator.naturalOrder() : Comparator.reverseOrder();
    return listed.stream()
      .map(ListedClose::symbol)
      .sorted(Comparator.comparing(percents::get, Comparator.nullsLast(direction)))
      .collect(Collectors.toCollection(ArrayList::new));
  }
}
