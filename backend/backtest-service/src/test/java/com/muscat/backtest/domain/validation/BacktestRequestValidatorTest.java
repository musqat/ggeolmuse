package com.muscat.backtest.domain.validation;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.dto.request.PartialTakeProfit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("BacktestRequestValidator 단위 테스트")
class BacktestRequestValidatorTest {

  @Test
  @DisplayName("null 요청 → STRATEGY_REQUEST_NULL")
  void requireNonNull() {
    assertThatThrownBy(() -> BacktestRequestValidator.requireNonNull(null))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_REQUEST_NULL);
  }

  @Test
  @DisplayName("빈 심볼 → STRATEGY_SYMBOL_REQUIRED")
  void requireSymbol_blank() {
    assertThatThrownBy(() -> BacktestRequestValidator.requireSymbol("  "))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_SYMBOL_REQUIRED);
    assertThatThrownBy(() -> BacktestRequestValidator.requireSymbol(null))
      .isInstanceOf(BacktestException.class);
  }

  @Test
  @DisplayName("^ 로 시작하는 지수 심볼 → INDEX_NOT_TRADABLE")
  void requireSymbol_index() {
    assertThatThrownBy(() -> BacktestRequestValidator.requireSymbol("^GSPC"))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.INDEX_NOT_TRADABLE);
    assertThatThrownBy(() -> BacktestRequestValidator.requireTradable(" ^NDX"))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.INDEX_NOT_TRADABLE);
    assertThatCode(() -> BacktestRequestValidator.requireTradable(null)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("시작일 null / 종료일 null / 역전 각각 STRATEGY_START_DATE_REQUIRED / STRATEGY_END_DATE_REQUIRED / STRATEGY_DATE_RANGE_INVALID")
  void requireDateRange() {
    LocalDate s = LocalDate.of(2025, 1, 1);
    LocalDate e = LocalDate.of(2026, 1, 1);
    assertThatThrownBy(() -> BacktestRequestValidator.requireDateRange(null, e))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_START_DATE_REQUIRED);
    assertThatThrownBy(() -> BacktestRequestValidator.requireDateRange(s, null))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_END_DATE_REQUIRED);
    assertThatThrownBy(() -> BacktestRequestValidator.requireDateRange(e, s))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_DATE_RANGE_INVALID);
  }

  @ParameterizedTest(name = "시작일 {0}")
  @CsvSource({"1899-12-31", "-30000000-01-01", "-999999999-01-01"})
  @DisplayName("시작일이 1900-01-01 보다 이르면 회차를 세기 전에 STRATEGY_START_DATE_TOO_EARLY")
  void requireDateRange_TooEarly(String start) {
    assertThatThrownBy(() -> BacktestRequestValidator.requireDateRange(LocalDate.parse(start), LocalDate.of(2026, 1, 1)))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_START_DATE_TOO_EARLY);
    assertThatCode(() -> BacktestRequestValidator.requireDateRange(LocalDate.of(1900, 1, 1), LocalDate.of(2026, 1, 1)))
      .doesNotThrowAnyException();
  }

  private static BigDecimal rate(String value) {
    return value == null ? null : new BigDecimal(value);
  }

  @ParameterizedTest(name = "익절 {0} · 손절 {1}")
  @CsvSource({"0,", "-0.1,", ",0", ",-0.1", ",1", ",1.5"})
  @DisplayName("익절 비율이 0 이하이거나 손절 비율이 0 이하 · 1 이상이면 INVALID_SELL_RATE")
  void requireSellRates_rejected(String takeProfitRate, String stopLossRate) {
    assertThatThrownBy(() -> BacktestRequestValidator.requireSellRates(rate(takeProfitRate), rate(stopLossRate)))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.INVALID_SELL_RATE);
  }

  @ParameterizedTest(name = "익절 {0} · 손절 {1}")
  @CsvSource({",", "0.01,", ",0.99", "5,0.5"})
  @DisplayName("익절 · 손절은 비우거나 익절 비율이 0 초과이고 손절 비율이 0 초과 1 미만이면 통과한다")
  void requireSellRates_accepted(String takeProfitRate, String stopLossRate) {
    assertThatCode(() -> BacktestRequestValidator.requireSellRates(rate(takeProfitRate), rate(stopLossRate)))
      .doesNotThrowAnyException();
  }

  @ParameterizedTest(name = "하락 {0} · 팔 {1}")
  @CsvSource({"0,", "1,", "-0.1,", "0.1,0", "0.1,1.01", "0.1,-0.5", ",0.5"})
  @DisplayName("트레일링 스탑 하락 비율이 0 초과 1 미만 밖이거나 팔 비율이 0 초과 1 이하 밖이거나 팔 비율만 있으면 INVALID_TRAILING_STOP")
  void requireTrailingStop_rejected(String stopRate, String sellRate) {
    assertThatThrownBy(() -> BacktestRequestValidator.requireTrailingStop(rate(stopRate), rate(sellRate)))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.INVALID_TRAILING_STOP);
  }

  @ParameterizedTest(name = "하락 {0} · 팔 {1}")
  @CsvSource({",", "0.1,", "0.99,1", "0.01,0.01"})
  @DisplayName("트레일링 스탑은 둘 다 비우거나 하락 비율이 0 초과 1 미만이고 팔 비율을 비우거나 0 초과 1 이하면 통과한다")
  void requireTrailingStop_accepted(String stopRate, String sellRate) {
    assertThatCode(() -> BacktestRequestValidator.requireTrailingStop(rate(stopRate), rate(sellRate)))
      .doesNotThrowAnyException();
  }

  // "수익률:팔 비율" 을 띄어 적은 단계 목록("[]" 는 빈 목록, "null" 은 비운 단계, 콜론 앞이나 뒤를 비우면 비운 칸 null)
  private static List<PartialTakeProfit> steps(String spec) {
    if (spec == null) {
      return null;
    }
    if (spec.equals("[]")) {
      return List.of();
    }
    return Arrays.stream(spec.split(" "))
      .map(token -> token.equals("null") ? null
        : new PartialTakeProfit(rate(emptyToNull(token.split(":", -1)[0])), rate(emptyToNull(token.split(":", -1)[1]))))
      .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
  }

  private static String emptyToNull(String value) {
    return value.isEmpty() ? null : value;
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', value = {
    "6단계|0.1:0.1 0.2:0.1 0.3:0.1 0.4:0.1 0.5:0.1 0.6:0.1",
    "수익률 0|0:0.5",
    "수익률 음수|-0.1:0.5",
    "수익률이 앞 단계보다 작음|0.3:0.5 0.2:0.5",
    "수익률이 앞 단계와 같음|0.2:0.5 0.2:0.5",
    "팔 비율 0|0.2:0",
    "팔 비율 1 초과|0.2:1.01",
    "비운 단계|0.1:0.5 null",
    "수익률 비움|:0.5",
    "팔 비율 비움|0.2:"})
  @DisplayName("부분 익절이 6단계 이상이거나 수익률이 0 초과 오름차순이 아니거나 팔 비율이 0 초과 1 이하 밖이거나 비운 칸이 있으면 INVALID_PARTIAL_TAKE_PROFIT")
  void requirePartialTakeProfits_rejected(String label, String spec) {
    assertThatThrownBy(() -> BacktestRequestValidator.requirePartialTakeProfits(steps(spec)))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.INVALID_PARTIAL_TAKE_PROFIT);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', nullValues = "비움", value = {
    "목록 없음|비움",
    "빈 목록|[]",
    "한 단계 전량|0.2:1",
    "5단계|0.01:0.01 0.1:0.2 0.2:0.3 0.5:0.5 1.5:1"})
  @DisplayName("부분 익절은 비우거나 5단계까지 수익률이 0 초과 오름차순이고 팔 비율이 0 초과 1 이하면 통과한다")
  void requirePartialTakeProfits_accepted(String label, String spec) {
    assertThatCode(() -> BacktestRequestValidator.requirePartialTakeProfits(steps(spec)))
      .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("유효 입력은 통과")
  void valid() {
    assertThatCode(() -> {
      BacktestRequestValidator.requireNonNull("x");
      BacktestRequestValidator.requireSymbol("AAPL");
      BacktestRequestValidator.requireTradable("BRK.B");
      BacktestRequestValidator.requireDateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1));
    }).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("회당 금액 · 주식 수 가운데 하나만, 회당 금액은 0 초과 · 주식 수는 1 이상")
  void requirePerPurchase() {
    assertThatThrownBy(() -> BacktestRequestValidator.requirePerPurchase(null, null))
      .extracting("code").isEqualTo(BacktestResponse.AMOUNT_OR_SHARES_REQUIRED);
    assertThatThrownBy(() -> BacktestRequestValidator.requirePerPurchase(new BigDecimal("100000"), 2))
      .extracting("code").isEqualTo(BacktestResponse.AMOUNT_OR_SHARES_REQUIRED);
    assertThatThrownBy(() -> BacktestRequestValidator.requirePerPurchase(BigDecimal.ZERO, null))
      .extracting("code").isEqualTo(BacktestResponse.STRATEGY_AMOUNT_PER_PURCHASE_REQUIRED);
    assertThatThrownBy(() -> BacktestRequestValidator.requirePerPurchase(null, 0))
      .extracting("code").isEqualTo(BacktestResponse.INVALID_SHARES_PER_PURCHASE);
    assertThatCode(() -> BacktestRequestValidator.requirePerPurchase(new BigDecimal("100000"), null)).doesNotThrowAnyException();
    assertThatCode(() -> BacktestRequestValidator.requirePerPurchase(null, 3)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("예산은 비우거나 0 초과")
  void requireBudget() {
    assertThatThrownBy(() -> BacktestRequestValidator.requireBudget(BigDecimal.ZERO))
      .extracting("code").isEqualTo(BacktestResponse.INVALID_TOTAL_INVESTMENT);
    assertThatCode(() -> BacktestRequestValidator.requireBudget(null)).doesNotThrowAnyException();
    assertThatCode(() -> BacktestRequestValidator.requireBudget(new BigDecimal("1000000"))).doesNotThrowAnyException();
  }
}
