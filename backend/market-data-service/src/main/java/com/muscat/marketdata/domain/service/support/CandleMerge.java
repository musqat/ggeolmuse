package com.muscat.marketdata.domain.service.support;

import com.muscat.commonlib.util.Decimals;
import com.muscat.marketdata.domain.entity.Candle;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

// 받은 일봉을 저장된 일봉과 맞추고 분할이 있었는지 가름(저장 없음)
public final class CandleMerge {

  // candle 가격 · 배당 · 분할 계수 컬럼의 소수 자릿수
  private static final int DB_SCALE = 8;

  // 서버 차이(84종목 상대 차이 최대 1.4e-6)와 배당 변화(가장 작아도 2.7e-4) 사이의 adjclose 허용치
  private static final BigDecimal ADJUSTED_CLOSE_TOLERANCE = new BigDecimal("0.00001");

  // 받은 첫 봉 근처에서 다른 회사가 다시 쓴 종목 코드로 보는 빈 구간 일수(근처로 보는 일수도 같음)
  private static final int STALE_GAP_DAYS = 30;

  // 그보다 앞에서 다른 회사로 보는 빈 구간 일수
  private static final int LONG_GAP_DAYS = 365;

  // 새로 넣을 행과 값을 고친 날
  public record Result(List<Candle> inserts, List<LocalDate> updatedDates) {
  }

  // 겹치는 가장 이른 날과 그날 수정 종가가 바뀐 비율(새 값 ÷ 저장된 값)
  public record AdjustedShift(LocalDate date, String currency, BigDecimal ratio) {
  }

  // date 앞 봉의 시가 · 고가 · 저가 · 종가에 곱할 비율
  public record PriceShift(LocalDate date, String currency, BigDecimal ratio) {
  }

  private CandleMerge() {
  }

  // 옛 회사의 봉으로 볼 날짜들(마지막 긴 빈 구간의 앞 전부, 받은 첫 봉 근처에서 끝나는 구간은 STALE_GAP_DAYS 일 · 더 앞은 LONG_GAP_DAYS 일 넘게 비면 긴 것)
  public static List<LocalDate> datesBeforeGap(Map<String, Candle> existing, List<Candle> fetched) {
    return fetched.stream().map(Candle::getDate).min(Comparator.naturalOrder())
      .map(first -> {
        List<LocalDate> older = existing.values().stream().map(Candle::getDate)
          .filter(date -> date.isBefore(first)).distinct().sorted().toList();
        return beforeLastLongGap(older, first);
      })
      .orElse(List.of());
  }

  private static List<LocalDate> beforeLastLongGap(List<LocalDate> older, LocalDate first) {
    LocalDate next = first;
    for (int i = older.size() - 1; i >= 0; i--) {
      int allowed = next.isBefore(first.minusDays(STALE_GAP_DAYS)) ? LONG_GAP_DAYS : STALE_GAP_DAYS;
      if (older.get(i).isBefore(next.minusDays(allowed))) {
        return older.subList(0, i + 1);
      }
      next = older.get(i);
    }
    return List.of();
  }

  // UNIQUE(symbol, date, currency) 와 같은 기준
  public static String key(Candle candle) {
    return candle.getDate() + "|" + candle.getCurrency();
  }

  // 없는 행은 넣을 행으로 두고 값이 달라진 행은 고침(adjusted_close 는 배당 때마다 과거까지 바뀌어 기존 행도 봄)
  public static Result merge(Map<String, Candle> existing, List<Candle> fetched) {
    List<Candle> inserts = new ArrayList<>();
    List<LocalDate> updatedDates = new ArrayList<>();
    for (Candle fresh : fetched) {
      Candle prev = existing.get(key(fresh));
      if (prev == null) {
        inserts.add(fresh);
      } else if (changed(prev, fresh)) {
        prev.overwriteValues(fresh);
        updatedDates.add(fresh.getDate());
      }
    }
    return new Result(inserts, updatedDates);
  }

  // 기존 데이터와 겹치는 날짜 중 가장 이른 날의 종가 비교(분할이 나면 과거 종가가 전부 분할 기준으로 바뀜)
  public static boolean scaleChanged(Map<String, Candle> existing, List<Candle> fetched) {
    return fetched.stream()
      .filter(fresh -> existing.containsKey(key(fresh)))
      .min(Comparator.comparing(Candle::getDate))
      .map(fresh -> SplitScale.isScaleChange(existing.get(key(fresh)).getClose(), fresh.getClose()))
      .orElse(false);
  }

  // 새 배당으로 겹치는 가장 이른 날의 수정 종가가 바뀌었으면 그 비율(배당락일 앞 모든 날의 수정 종가가 같은 비율로 바뀜)
  public static Optional<AdjustedShift> adjustedShift(Map<String, Candle> existing, List<Candle> fetched) {
    return fetched.stream()
      .filter(fresh -> existing.containsKey(key(fresh)))
      .min(Comparator.comparing(Candle::getDate))
      .flatMap(fresh -> {
        BigDecimal stored = existing.get(key(fresh)).getAdjustedClose();
        BigDecimal adjusted = fresh.getAdjustedClose();
        if (!Decimals.isPositive(stored) || !Decimals.isPositive(adjusted) || !adjustedCloseDiffers(stored, adjusted)) {
          return Optional.empty();
        }
        return Optional.of(new AdjustedShift(fresh.getDate(), fresh.getCurrency(),
          adjusted.divide(stored, MathContext.DECIMAL64)));
      });
  }

  // 겹치는 가장 이른 날 앞의 봉을 지금 분할 기준으로 맞출 비율(뒤 날짜부터, 새 분할과 수정 종가에만 들어간 지난 병합)
  public static List<PriceShift> priceShifts(Map<String, Candle> existing, List<Candle> fetched) {
    Optional<Candle> first = fetched.stream()
      .filter(fresh -> existing.containsKey(key(fresh)))
      .min(Comparator.comparing(Candle::getDate));
    if (first.isEmpty()) {
      return List.of();
    }
    Candle fresh = first.get();
    BigDecimal storedClose = existing.get(key(fresh)).getClose();
    List<PriceShift> shifts = new ArrayList<>();
    BigDecimal scale = BigDecimal.ONE;
    if (SplitScale.isScaleChange(storedClose, fresh.getClose())) {
      scale = fresh.getClose().divide(storedClose, MathContext.DECIMAL64);
      shifts.add(new PriceShift(fresh.getDate(), fresh.getCurrency(), scale));
    }

    BigDecimal adjustedRatio = adjustedShift(existing, fetched).map(AdjustedShift::ratio).orElse(BigDecimal.ONE);
    BigDecimal nextFactor = adjustedFactor(fresh);
    LocalDate nextDate = fresh.getDate();
    for (Candle older : olderThan(existing, fresh)) {
      BigDecimal factor = adjustedFactor(older).multiply(adjustedRatio).divide(scale, MathContext.DECIMAL64);
      // 배당은 수정 종가를 종가 아래로만 내림(종가보다 크면 병합이 종가에 빠진 것)
      if (factor.compareTo(BigDecimal.ONE) > 0 && SplitScale.isScaleChange(factor, BigDecimal.ONE)
        && SplitScale.isScaleChange(factor, nextFactor)) {
        BigDecimal ratio = factor.divide(nextFactor, MathContext.DECIMAL64);
        shifts.add(new PriceShift(nextDate, fresh.getCurrency(), ratio));
        scale = scale.multiply(ratio, MathContext.DECIMAL64);
        factor = nextFactor;
      }
      nextFactor = factor;
      nextDate = older.getDate();
    }
    return shifts;
  }

  // fresh 와 통화가 같고 날짜가 앞인 저장된 봉(뒤 날짜부터, 종가나 수정 종가가 없는 봉은 뺌)
  private static List<Candle> olderThan(Map<String, Candle> existing, Candle fresh) {
    return existing.values().stream()
      .filter(c -> c.getDate().isBefore(fresh.getDate()) && Objects.equals(c.getCurrency(), fresh.getCurrency()))
      .filter(c -> Decimals.isPositive(c.getClose()) && Decimals.isPositive(c.getAdjustedClose()))
      .sorted(Comparator.comparing(Candle::getDate).reversed())
      .toList();
  }

  // 수정 종가 ÷ 종가
  private static BigDecimal adjustedFactor(Candle candle) {
    return Decimals.isPositive(candle.getClose()) && Decimals.isPositive(candle.getAdjustedClose())
      ? candle.getAdjustedClose().divide(candle.getClose(), MathContext.DECIMAL64) : BigDecimal.ONE;
  }

  // 같은 날짜의 봉이 하나라도 저장돼 있는지
  public static boolean overlaps(Map<String, Candle> existing, List<Candle> fetched) {
    return fetched.stream().anyMatch(fresh -> existing.containsKey(key(fresh)));
  }

  public static boolean hasSplit(List<Candle> candles) {
    return candles.stream().anyMatch(CandleMerge::isSplit);
  }

  // 처음 보는 분할 봉(저장된 봉이 없거나 계수 1 이던 날에 1 이 아닌 계수)
  public static List<Candle> newSplits(Map<String, Candle> existing, List<Candle> fetched) {
    return fetched.stream()
      .filter(CandleMerge::isSplit)
      .filter(fresh -> {
        Candle prev = existing.get(key(fresh));
        return prev == null || !isSplit(prev);
      })
      .toList();
  }

  private static boolean isSplit(Candle candle) {
    BigDecimal coefficient = candle.getSplitCoefficient();
    return coefficient != null && coefficient.compareTo(BigDecimal.ONE) != 0;
  }

  private static boolean changed(Candle prev, Candle fresh) {
    return differs(prev.getOpen(), fresh.getOpen())
      || differs(prev.getHigh(), fresh.getHigh())
      || differs(prev.getLow(), fresh.getLow())
      || differs(prev.getClose(), fresh.getClose())
      || adjustedCloseDiffers(prev.getAdjustedClose(), fresh.getAdjustedClose())
      || differs(prev.getDividendAmount(), fresh.getDividendAmount())
      || differs(prev.getSplitCoefficient(), fresh.getSplitCoefficient())
      || !Objects.equals(prev.getVolume(), fresh.getVolume());
  }

  // 소수 8자리로 맞춘 뒤 비교(야후는 124.80750274658203 처럼 주고 DB 는 8자리로 반올림 저장)
  private static boolean differs(BigDecimal a, BigDecimal b) {
    if (a == null || b == null) {
      return a != b;
    }
    return a.setScale(DB_SCALE, RoundingMode.HALF_UP).compareTo(b.setScale(DB_SCALE, RoundingMode.HALF_UP)) != 0;
  }

  // 8자리 비교 먼저(1e-4 크기 값은 반올림만으로도 상대 차이가 허용치를 넘음)
  private static boolean adjustedCloseDiffers(BigDecimal stored, BigDecimal fetched) {
    if (!differs(stored, fetched)) {
      return false;
    }
    if (stored == null || fetched == null || stored.signum() == 0) {
      return true;
    }
    BigDecimal gap = stored.subtract(fetched).abs();
    return gap.compareTo(stored.abs().multiply(ADJUSTED_CLOSE_TOLERANCE)) > 0;
  }
}
