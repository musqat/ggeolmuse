package com.muscat.trade.domain.service.support;

import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.util.List;
import java.util.OptionalInt;
import java.util.stream.IntStream;

// 체결가와 체결일 저가 · 고가(분할 기준)로 체결가에 아직 안 들어간 분할 찾기
public final class SplitPricing {

  // 계좌 슬리피지율 상한(1%)
  private static final BigDecimal SLIPPAGE_MARGIN = new BigDecimal("0.01");

  // 센트로 저장된 체결가의 반올림 폭
  private static final BigDecimal CENT_ROUNDING = new BigDecimal("0.005");

  private SplitPricing() {
  }

  // ratios 는 거래일 뒤 분할 비율(날짜 순), 체결가가 저가 ~ 고가 × 뒤쪽 분할 곱 범위에 드는 분할 수(0 은 이미 분할 기준, 맞는 수가 없으면 수정 종가 ~ 고가로 다시 찾고 그래도 없거나 둘 이상이면 빈 값)
  public static OptionalInt pendingCount(BigDecimal price, BigDecimal low, BigDecimal high, BigDecimal adjustedClose,
                                         List<BigDecimal> ratios) {
    if (ratios.isEmpty()) {
      return OptionalInt.of(0);
    }
    if (!Decimals.isPositive(price) || !Decimals.isPositive(low) || !Decimals.isPositive(high)) {
      return OptionalInt.empty();
    }
    List<Integer> counts = fittingCounts(price, low, high, ratios);
    if (counts.isEmpty() && Decimals.isPositive(adjustedClose) && adjustedClose.compareTo(low) < 0) {
      counts = fittingCounts(price, adjustedClose, high, ratios);
    }
    return counts.size() == 1 ? OptionalInt.of(counts.getFirst()) : OptionalInt.empty();
  }

  // 체결가가 low ~ high × 뒤쪽 분할 곱 범위에 드는 분할 수 모두
  private static List<Integer> fittingCounts(BigDecimal price, BigDecimal low, BigDecimal high,
                                             List<BigDecimal> ratios) {
    return IntStream.rangeClosed(0, ratios.size())
      .filter(count -> {
        BigDecimal product = lastProduct(ratios, count);
        return within(price, low.multiply(product), high.multiply(product));
      })
      .boxed()
      .toList();
  }

  // 뒤쪽 count 개 분할 비율의 곱
  public static BigDecimal lastProduct(List<BigDecimal> ratios, int count) {
    return ratios.subList(ratios.size() - count, ratios.size()).stream()
      .reduce(BigDecimal.ONE, BigDecimal::multiply);
  }

  // 슬리피지 여유를 둔 저가 ~ 고가 안(센트로 저장된 체결가는 반올림 폭도 더함)
  private static boolean within(BigDecimal price, BigDecimal low, BigDecimal high) {
    BigDecimal rounding = price.stripTrailingZeros().scale() <= 2 ? CENT_ROUNDING : BigDecimal.ZERO;
    BigDecimal floor = low.multiply(BigDecimal.ONE.subtract(SLIPPAGE_MARGIN)).subtract(rounding);
    BigDecimal ceiling = high.multiply(BigDecimal.ONE.add(SLIPPAGE_MARGIN)).add(rounding);
    return price.compareTo(floor) >= 0 && price.compareTo(ceiling) <= 0;
  }

}
