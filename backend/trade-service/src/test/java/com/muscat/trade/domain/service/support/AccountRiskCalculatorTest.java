package com.muscat.trade.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.domain.dto.response.ProfitFlowResponse.ProfitPoint;
import com.muscat.trade.domain.dto.response.ProfitFlowResponse.Risk;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("AccountRiskCalculator 계좌 위험 지표")
class AccountRiskCalculatorTest {

  private static final LocalDate D0 = LocalDate.of(2024, 3, 4);

  private static final BigDecimal FX = BigDecimal.valueOf(1300);

  // 그날 환율로 원화를 함께 넣은 점
  private static ProfitPoint point(LocalDate date, BigDecimal fx, BigDecimal profitUsd, BigDecimal investedUsd,
                                   BigDecimal unrealizedUsd) {
    return new ProfitPoint(date, profitUsd.multiply(fx), investedUsd.multiply(fx), profitUsd, investedUsd,
      unrealizedUsd);
  }

  // 30개가 될 때까지 마지막 점을 다음 날로 이어 붙임
  private static List<ProfitPoint> padded(List<ProfitPoint> points) {
    while (points.size() < AccountRiskCalculator.MIN_POINTS) {
      ProfitPoint last = points.getLast();
      points.add(new ProfitPoint(last.date().plusDays(1), last.profitKrw(), last.investedKrw(), last.profitUsd(),
        last.investedUsd(), last.unrealizedUsd()));
    }
    return points;
  }

  // (달러 수익, 달러 원금, 달러 평가손익) 셋을 날마다, 원화는 환율 1300
  private static List<ProfitPoint> points(long... profitInvestedUnrealized) {
    List<ProfitPoint> points = new ArrayList<>();
    for (int i = 0; i < profitInvestedUnrealized.length; i += 3) {
      points.add(point(D0.plusDays(i / 3), FX, BigDecimal.valueOf(profitInvestedUnrealized[i]),
        BigDecimal.valueOf(profitInvestedUnrealized[i + 1]), BigDecimal.valueOf(profitInvestedUnrealized[i + 2])));
    }
    return padded(points);
  }

  // 원금은 그대로 두고 보유 평가액(원금 + 평가손익)이 지수를 따라가는 점
  private static List<ProfitPoint> valuePath(double... index) {
    List<ProfitPoint> points = new ArrayList<>();
    BigDecimal invested = BigDecimal.valueOf(1_000_000);
    for (int i = 0; i < index.length; i++) {
      BigDecimal profit = BigDecimal.valueOf(index[i] * 1_000_000).subtract(invested);
      points.add(point(D0.plusDays(i), FX, profit, invested, profit));
    }
    return points;
  }

  @Test
  @DisplayName("점이 30개보다 적으면 지표를 내지 않는다")
  void tooFewPoints() {
    List<ProfitPoint> points = points(0, 1000, 0, 100, 1000, 100).subList(0, 29);

    assertThat(AccountRiskCalculator.of(points)).isNull();
  }

  @Test
  @DisplayName("중간에 더 사도 그날 수익률에 넣은 돈이 섞이지 않는다(시간가중)")
  void additionalBuyIsNotReturn() {
    // 10% 오름 → 원금 3배로 더 삼(수익 그대로) → 다시 10%: 지수 1 → 1.1 → 1.1 → 1.21
    Risk risk = AccountRiskCalculator.of(points(0, 1000, 0, 100, 1000, 100, 100, 3000, 100, 410, 3000, 410));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("21.00");
  }

  @Test
  @DisplayName("크게 더 산 날의 하루 손익은 더 산 금액까지 더한 평가액으로 나눈다")
  void bigBuyDayIsDividedByNewExposure() {
    // 원금 1000 에 20000 을 더 사고 그날 63 손실: −63 ÷ 21000 = −0.3%(어제 원금으로만 나누면 −6.3%)
    Risk risk = AccountRiskCalculator.of(points(0, 1000, 0, -63, 21000, -63));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("-0.30");
  }

  @Test
  @DisplayName("이미 실현한 수익은 다음 날 수익률의 바탕에 넣지 않는다")
  void realizedProfitIsNotExposure() {
    // 실현 1000 · 원금 1000 인 계좌가 평가손익 100 을 냄: 100 ÷ 1000 = 10%(실현까지 넣으면 5%)
    Risk risk = AccountRiskCalculator.of(points(1000, 1000, 0, 1100, 1000, 100));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("10.00");
  }

  @Test
  @DisplayName("환율만 바뀐 날은 수익률 0(달러 기준)")
  void fxOnlyDayIsFlat() {
    BigDecimal profit = BigDecimal.valueOf(100);
    BigDecimal invested = BigDecimal.valueOf(1000);
    List<ProfitPoint> points = new ArrayList<>(List.of(
      point(D0, BigDecimal.valueOf(1300), profit, invested, profit),
      point(D0.plusDays(1), BigDecimal.valueOf(1400), profit, invested, profit)));

    Risk risk = AccountRiskCalculator.of(padded(points));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("0.00");
  }

  @Test
  @DisplayName("전부 판 뒤 원금이 0 인 날은 수익률 0, 다시 산 날은 산 금액으로 나눈다")
  void soldOutDaysAreFlat() {
    // 10% 오름 → 전부 팔아 실현 → 배당 20(들고 있는 것 없음) → 2000 을 다시 사 그날 30: 1.1 × 1.015
    Risk risk = AccountRiskCalculator.of(points(0, 1000, 0, 100, 1000, 100, 100, 0, 0, 120, 0, 0, 150, 2000, 30));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("11.65");
  }

  @Test
  @DisplayName("하루 +1% · -1% 를 30번 번갈아 내면 연 변동성 16.15%, 샤프 -0.19(백테스트와 같은 정의)")
  void volatilityAndSharpe() {
    double[] index = new double[31];
    index[0] = 1;
    for (int i = 1; i < index.length; i++) {
      index[i] = index[i - 1] * (i % 2 == 1 ? 1.01 : 0.99);
    }

    Risk risk = AccountRiskCalculator.of(valuePath(index));

    assertThat(risk.volatility()).isEqualByComparingTo("16.15");
    assertThat(risk.sharpe()).isEqualByComparingTo("-0.19");
  }

  @Test
  @DisplayName("지수 고점 1.5 에서 0.9 로 내려가면 최대 낙폭 -40%, 2.0 에서 회복")
  void maxDrawdown() {
    double[] index = new double[30];
    java.util.Arrays.fill(index, 2.0);
    index[0] = 1.0;
    index[1] = 1.5;
    index[2] = 0.9;

    Risk risk = AccountRiskCalculator.of(valuePath(index));

    assertThat(risk.mdd()).isEqualByComparingTo("-40.00");
    assertThat(risk.mddPeakDate()).isEqualTo(D0.plusDays(1));
    assertThat(risk.mddTroughDate()).isEqualTo(D0.plusDays(2));
    assertThat(risk.mddRecoveryDate()).isEqualTo(D0.plusDays(3));
  }

  @Test
  @DisplayName("날마다 수익이 그대로면 낙폭 0, 변동성 0 이라 샤프는 없다")
  void flat() {
    Risk risk = AccountRiskCalculator.of(points(50, 1000, 50));

    assertThat(risk.mdd()).isEqualByComparingTo("0");
    assertThat(risk.mddPeakDate()).isNull();
    assertThat(risk.volatility()).isEqualByComparingTo("0");
    assertThat(risk.sharpe()).isNull();
  }
}
