package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.model.DividendPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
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
  // 긴 간격 뒤 배당이 수집되기까지 더 기다리는 날
  private static final int COLLECT_DAYS = 5;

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

  // 주기를 알면 마지막 배당락일까지의 1년 치, 모르면 최근 365일의 합(다음 배당락일이 올 때가 지났거나 1년 치가 안 되면 null)
  private static BigDecimal total(List<DividendPayment> paid, LocalDate today) {
    Frequency frequency = frequency(paid);
    long maxGap = frequency != null ? waitDays(paid, frequency) : YEAR_DAYS;
    if (!paid.getLast().exDate().isAfter(today.minusDays(maxGap))) {
      return null;
    }
    if (frequency == null) {
      return sum(paid.stream().filter(p -> p.exDate().isAfter(today.minusDays(YEAR_DAYS))).toList());
    }
    if (paid.size() < frequency.perYear()) {
      return null;
    }
    LocalDate yearStart = yearStart(paid, frequency);
    return sum(paid.stream().filter(p -> p.exDate().isAfter(yearStart)).toList());
  }

  // 다음 배당락일을 기다리는 날: 주기의 위 경계, 최근 가장 긴 간격이 더 길면 그 간격(위 경계의 1.25배까지)
  private static long waitDays(List<DividendPayment> paid, Frequency frequency) {
    List<DividendPayment> recent = recent(paid);
    long longest = IntStream.range(1, recent.size())
      .mapToLong(i -> ChronoUnit.DAYS.between(recent.get(i - 1).exDate(), recent.get(i).exDate())).max().orElse(0);
    return Math.max(frequency.maxGapDays(), Math.min(longest + COLLECT_DAYS, frequency.maxGapDays() * 5L / 4));
  }

  private static List<DividendPayment> recent(List<DividendPayment> paid) {
    return paid.subList(Math.max(0, paid.size() - FREQUENCY_SAMPLE), paid.size());
  }

  // 1년 전 같은 배당의 배당락일(1년 전 날짜에서 간격 절반 안, 없으면 그 범위의 끝)
  private static LocalDate yearStart(List<DividendPayment> paid, Frequency frequency) {
    LocalDate yearAgo = paid.getLast().exDate().minusDays(YEAR_DAYS);
    int halfGap = YEAR_DAYS / (2 * frequency.perYear());
    return paid.stream().map(DividendPayment::exDate)
      .filter(day -> distance(yearAgo, day) <= halfGap)
      .min(Comparator.comparingLong(day -> distance(yearAgo, day)))
      .orElse(yearAgo.plusDays(halfGap));
  }

  private static long distance(LocalDate a, LocalDate b) {
    return Math.abs(ChronoUnit.DAYS.between(a, b));
  }

  // 이웃한 두 간격 평균의 중앙값으로 정한 주기(번갈아 길고 짧은 간격도 같게 봄, 배당이 한 번이거나 간격이 연 단위보다 길면 null)
  private static Frequency frequency(List<DividendPayment> paid) {
    List<DividendPayment> recent = recent(paid);
    if (recent.size() < 2) {
      return null;
    }
    int span = Math.min(2, recent.size() - 1);
    List<Long> gaps = IntStream.range(span, recent.size())
      .mapToObj(i -> ChronoUnit.DAYS.between(recent.get(i - span).exDate(), recent.get(i).exDate()) / span)
      .sorted().toList();
    long median = gaps.get(gaps.size() / 2);
    return FREQUENCIES.stream().filter(f -> median <= f.maxGapDays()).findFirst().orElse(null);
  }

  private static BigDecimal sum(List<DividendPayment> paid) {
    return paid.stream().map(DividendPayment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private record Frequency(int maxGapDays, int perYear) {
  }
}
