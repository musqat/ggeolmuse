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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

// 받은 배당을 저장된 배당과 맞춤(없던 배당 · 주당 금액이 바뀐 배당 · 배당락일이 옮겨져 지울 배당)
public final class DividendMerge {

  // dividend.amount 칸의 소수 자리
  private static final int DB_SCALE = 8;

  // 배당 금액 칸의 마지막 자리 한 단위(분할 비율을 곱한 뒤 비교 허용치)
  private static final BigDecimal UNIT = BigDecimal.ONE.movePointLeft(DB_SCALE);

  // 옮겨진 배당락일로 보는 날짜 차이(매주 배당의 이레 간격보다 짧게)
  private static final int MOVED_WITHIN_DAYS = 4;

  private DividendMerge() {
  }

  // 저장할 배당과 지울 배당(배당락일이 옮겨지기 전 날짜의 행)
  public record Result(List<Change> changes, List<Dividend> moved) {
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

  // 한 종목의 받은 배당 기간(앞뒤 나흘은 from ~ to 안에서만)으로 저장된 배당을 한 번에 읽어 비교
  public static Result merge(DividendRepository repository, List<DividendDto> fetched, LocalDate from, LocalDate to) {
    List<Dividend> freshRows = withoutRepeats(MarketDataMapper.toDividends(fetched));
    if (freshRows.isEmpty()) {
      return new Result(List.of(), List.of());
    }
    TreeSet<LocalDate> exDates = freshRows.stream().map(Dividend::getExDate)
      .collect(Collectors.toCollection(TreeSet::new));
    Map<LocalDate, Dividend> storedByExDate = repository.findBySymbolsAndDateRange(
        List.of(freshRows.getFirst().getSymbol()), readFrom(exDates.first(), from), readTo(exDates.last(), to))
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
    List<Dividend> moved = storedByExDate.values().stream()
      .filter(stored -> isMoved(stored.getExDate(), exDates))
      .sorted(Comparator.comparing(Dividend::getExDate))
      .toList();
    return new Result(changes, moved);
  }

  // 공급원이 같은 배당을 가까운 두 날짜로 준 것은 뒤 날짜만 남김(세 번 이상 이어지면 자주 주는 배당이라 그대로)
  private static List<Dividend> withoutRepeats(List<Dividend> rows) {
    List<Dividend> sorted = rows.stream().sorted(Comparator.comparing(Dividend::getExDate)).toList();
    return IntStream.range(0, sorted.size())
      .filter(i -> !isRepeated(sorted, i))
      .mapToObj(sorted::get)
      .toList();
  }

  private static boolean isRepeated(List<Dividend> sorted, int i) {
    return isNear(sorted, i) && !isNear(sorted, i - 1) && !isNear(sorted, i + 1)
      && !differs(sorted.get(i).getAmount(), sorted.get(i + 1).getAmount());
  }

  // i 번째와 다음 배당의 배당락일이 MOVED_WITHIN_DAYS 일 안인지(어느 쪽이 없으면 거짓)
  private static boolean isNear(List<Dividend> sorted, int i) {
    return i >= 0 && i + 1 < sorted.size()
      && !sorted.get(i + 1).getExDate().isAfter(sorted.get(i).getExDate().plusDays(MOVED_WITHIN_DAYS));
  }

  private static LocalDate readFrom(LocalDate first, LocalDate from) {
    LocalDate margin = first.minusDays(MOVED_WITHIN_DAYS);
    return margin.isBefore(from) ? Collections.min(List.of(first, from)) : margin;
  }

  private static LocalDate readTo(LocalDate last, LocalDate to) {
    LocalDate margin = last.plusDays(MOVED_WITHIN_DAYS);
    return margin.isAfter(to) ? Collections.max(List.of(last, to)) : margin;
  }

  // 받은 목록에 없고 가까운 날에 받은 배당이 있는지(가까운 배당이 없으면 응답에서 빠진 것일 수 있어 둠)
  private static boolean isMoved(LocalDate stored, NavigableSet<LocalDate> fetched) {
    return !fetched.contains(stored)
      && !fetched.subSet(stored.minusDays(MOVED_WITHIN_DAYS), true, stored.plusDays(MOVED_WITHIN_DAYS), true).isEmpty();
  }

  private static boolean differs(BigDecimal stored, BigDecimal fetched) {
    return stored.setScale(DB_SCALE, RoundingMode.HALF_UP).compareTo(fetched.setScale(DB_SCALE, RoundingMode.HALF_UP)) != 0;
  }
}
