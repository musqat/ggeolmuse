package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.mapper.MarketDataMapper;
import com.muscat.marketdata.domain.repository.DividendRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// 받은 배당을 저장된 배당과 맞춤(없던 배당과 분할 뒤 주당 금액이 바뀐 배당만 반환)
public final class DividendMerge {

  // dividend.amount 칸의 소수 자리
  private static final int DB_SCALE = 8;

  // 배당 금액 칸의 마지막 자리 한 단위(분할 비율을 곱한 뒤 비교 허용치)
  private static final BigDecimal UNIT = BigDecimal.ONE.movePointLeft(DB_SCALE);

  private DividendMerge() {
  }

  // 바뀐 행과 바꾸기 전 주당 금액(없던 배당은 빈 값)
  public record Change(Dividend row, BigDecimal before) {

    // 주당 금액이 배당락일 뒤 새 분할 비율의 곱만큼만 바뀌었는지
    public boolean isSplitOnly(List<Candle> splits) {
      if (before == null) {
        return false;
      }
      BigDecimal factor = splits.stream()
        .filter(split -> split.getDate().isAfter(row.getExDate()))
        .map(Candle::getSplitCoefficient)
        .reduce(BigDecimal.ONE, BigDecimal::multiply);
      if (factor.compareTo(BigDecimal.ONE) == 0) {
        return false;
      }
      BigDecimal gap = before.subtract(row.getAmount().multiply(factor)).abs();
      return gap.compareTo(factor.add(BigDecimal.ONE).multiply(UNIT)) <= 0;
    }
  }

  public static List<Dividend> changedRows(DividendRepository repository, List<DividendDto> fetched) {
    return changes(repository, fetched).stream().map(Change::row).toList();
  }

  // 한 종목의 받은 배당 기간으로 저장된 배당을 한 번에 읽어 비교
  public static List<Change> changes(DividendRepository repository, List<DividendDto> fetched) {
    List<Dividend> freshRows = MarketDataMapper.toDividends(fetched);
    if (freshRows.isEmpty()) {
      return List.of();
    }
    List<LocalDate> exDates = freshRows.stream().map(Dividend::getExDate).toList();
    Map<LocalDate, Dividend> storedByExDate = repository.findBySymbolsAndDateRange(
        List.of(freshRows.getFirst().getSymbol()), Collections.min(exDates), Collections.max(exDates))
      .stream()
      .collect(Collectors.toMap(Dividend::getExDate, Function.identity()));

    List<Change> changes = new ArrayList<>();
    for (Dividend fresh : freshRows) {
      Dividend stored = storedByExDate.get(fresh.getExDate());
      if (stored == null) {
        changes.add(new Change(fresh, null));
      } else if (differs(stored.getAmount(), fresh.getAmount())) {
        BigDecimal before = stored.getAmount();
        stored.correctAmount(fresh.getAmount());
        changes.add(new Change(stored, before));
      }
    }
    return changes;
  }

  private static boolean differs(BigDecimal stored, BigDecimal fetched) {
    return stored.setScale(DB_SCALE, RoundingMode.HALF_UP).compareTo(fetched.setScale(DB_SCALE, RoundingMode.HALF_UP)) != 0;
  }
}
