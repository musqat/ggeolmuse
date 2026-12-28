package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.model.DividendPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

// 종목별 1년 치 배당 합(주기는 배당락일 간격으로, AI 대화 카드와 같은 계산)
public final class YearlyDividends {

  // 주 · 월 · 분기 · 반기 · 연(배당락일 간격 중앙값의 위 경계일, 1년 횟수)
  private static final List<Frequency> FREQUENCIES = List.of(
    new Frequency(10, 52), new Frequency(45, 12), new Frequency(135, 4), new Frequency(270, 2), new Frequency(450, 1));
  // 주기를 볼 최근 배당 수
  private static final int FREQUENCY_SAMPLE = 9;
  private static final int YEAR_DAYS = 365;

  private YearlyDividends() {
  }

  // payments 는 종목마다 배당락일 순(합을 못 구한 종목은 결과에 없음)
  public static Map<String, BigDecimal> bySymbol(List<DividendPayment> payments, LocalDate today) {
    Map<String, BigDecimal> totals = new HashMap<>();
    payments.stream().collect(Collectors.groupingBy(DividendPayment::symbol)).forEach((symbol, paid) -> {
      BigDecimal total = total(paid, today);
      if (total != null) {
        totals.put(symbol, total);
      }
    });
    return totals;
  }

  // 주기를 알면 최근 1년 횟수만큼, 모르면 최근 365일의 합(다음 배당락일이 올 때가 지났거나 1년 치가 안 되면 null)
  private static BigDecimal total(List<DividendPayment> paid, LocalDate today) {
    Frequency frequency = frequency(paid);
    int maxGap = frequency != null ? frequency.maxGapDays() : YEAR_DAYS;
    if (!paid.getLast().exDate().isAfter(today.minusDays(maxGap))) {
      return null;
    }
    if (frequency == null) {
      return sum(paid.stream().filter(p -> p.exDate().isAfter(today.minusDays(YEAR_DAYS))).toList());
    }
    return paid.size() < frequency.perYear() ? null : sum(paid.subList(paid.size() - frequency.perYear(), paid.size()));
  }

  // 최근 배당락일 간격의 중앙값으로 정한 주기(배당이 한 번이거나 간격이 연 단위보다 길면 null)
  private static Frequency frequency(List<DividendPayment> paid) {
    List<DividendPayment> recent = paid.subList(Math.max(0, paid.size() - FREQUENCY_SAMPLE), paid.size());
    List<Long> gaps = IntStream.range(1, recent.size())
      .mapToObj(i -> ChronoUnit.DAYS.between(recent.get(i - 1).exDate(), recent.get(i).exDate())).sorted().toList();
    if (gaps.isEmpty()) {
      return null;
    }
    long median = gaps.get(gaps.size() / 2);
    return FREQUENCIES.stream().filter(f -> median <= f.maxGapDays()).findFirst().orElse(null);
  }

  private static BigDecimal sum(List<DividendPayment> paid) {
    return paid.stream().map(DividendPayment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private record Frequency(int maxGapDays, int perYear) {
  }
}
