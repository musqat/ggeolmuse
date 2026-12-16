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

  // (수익, 투자 원금) 쌍을 날마다, 30개가 될 때까지 마지막 점을 이어 붙임
  private static List<ProfitPoint> points(long... profitInvested) {
    List<ProfitPoint> points = new ArrayList<>();
    for (int i = 0; i < profitInvested.length; i += 2) {
      points.add(new ProfitPoint(D0.plusDays(i / 2), BigDecimal.valueOf(profitInvested[i]),
        BigDecimal.valueOf(profitInvested[i + 1])));
    }
    while (points.size() < AccountRiskCalculator.MIN_POINTS) {
      ProfitPoint last = points.getLast();
      points.add(new ProfitPoint(last.date().plusDays(1), last.profitKrw(), last.investedKrw()));
    }
    return points;
  }

  // 원금은 그대로 두고 계좌 값(원금 + 수익)이 지수를 따라가는 점
  private static List<ProfitPoint> valuePath(double... index) {
    List<ProfitPoint> points = new ArrayList<>();
    BigDecimal invested = BigDecimal.valueOf(1_000_000);
    for (int i = 0; i < index.length; i++) {
      BigDecimal profit = BigDecimal.valueOf(index[i] * 1_000_000).subtract(invested);
      points.add(new ProfitPoint(D0.plusDays(i), profit, invested));
    }
    return points;
  }

  @Test
  @DisplayName("점이 30개보다 적으면 지표를 내지 않는다")
  void tooFewPoints() {
    List<ProfitPoint> points = points(0, 1000, 100, 1000).subList(0, 29);

    assertThat(AccountRiskCalculator.of(points)).isNull();
  }

  @Test
  @DisplayName("중간에 더 사도 그날 수익률에 넣은 돈이 섞이지 않는다(시간가중)")
  void additionalBuyIsNotReturn() {
    // 10% 오름 → 원금 3배로 더 삼(수익 그대로) → 다시 10%: 지수 1 → 1.1 → 1.1 → 1.21
    Risk risk = AccountRiskCalculator.of(points(0, 1000, 100, 1000, 100, 3000, 410, 3000));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("21.00");
  }

  @Test
  @DisplayName("전부 팔아 원금이 0 인 날 다음 날은 수익률 0, 다시 산 날도 전날 원금이 0 이라 0")
  void soldOutDaysAreFlat() {
    // 10% 오름 → 전부 팔아 실현(원금 0, 수익 그대로) → 배당 20 → 다시 삼
    Risk risk = AccountRiskCalculator.of(points(0, 1000, 100, 1000, 100, 0, 120, 0, 150, 2000));

    assertThat(risk.timeWeightedReturnPercent()).isEqualByComparingTo("10.00");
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
    Risk risk = AccountRiskCalculator.of(points(50, 1000));

    assertThat(risk.mdd()).isEqualByComparingTo("0");
    assertThat(risk.mddPeakDate()).isNull();
    assertThat(risk.volatility()).isEqualByComparingTo("0");
    assertThat(risk.sharpe()).isNull();
  }
}
