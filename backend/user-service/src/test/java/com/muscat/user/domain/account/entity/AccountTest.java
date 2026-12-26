package com.muscat.user.domain.account.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.exception.AccountException;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Account 엔티티")
class AccountTest {

  private static final BigDecimal RATE = new BigDecimal("1300");

  private static Account accountWithUsd(String balanceUsd) {
    return Account.builder()
      .accountNumber("1001-2024-0001")
      .accountName("메인 계좌")
      .balanceUsd(new BigDecimal(balanceUsd))
      .build();
  }

  @Test
  @DisplayName("슬리피지율 기본값은 0.1% 다")
  void builder_DefaultSlippageRate_IsTenBasisPoints() {
    Account account = Account.builder()
      .accountNumber("1001-2024-0001")
      .accountName("메인 계좌")
      .build();

    assertThat(account.getSlippageRate()).isEqualByComparingTo("0.001");
  }

  @Test
  @DisplayName("배당 반환은 잔액보다 커도 마이너스로 뺀다")
  void applyDividendAdjustment_AllowsNegativeBalance() {
    Account account = accountWithUsd("1.00");

    account.applyDividendAdjustment(new BigDecimal("-5.00"));

    assertThat(account.getBalanceUsd()).isEqualByComparingTo("-4.00");
  }

  @Test
  @DisplayName("매매 정산은 잔액보다 크게 빼면 잔액 부족으로 거절한다")
  void adjustUsdBalance_RejectsNegativeBalance() {
    Account account = accountWithUsd("1.00");

    assertThatThrownBy(() -> account.adjustUsdBalance(new BigDecimal("-5.00")))
      .isInstanceOf(AccountException.class)
      .hasFieldOrPropertyWithValue("errorCode", "INSUFFICIENT_USD_BALANCE");
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("1.00");
  }

  @Test
  @DisplayName("배당 반환으로 마이너스가 된 계좌도 들어오는 돈은 받는다")
  void adjustUsdBalance_AcceptsIncomingOnNegativeBalance() {
    Account account = accountWithUsd("1.00");
    account.applyDividendAdjustment(new BigDecimal("-5.00"));

    account.adjustUsdBalance(new BigDecimal("3.00"));

    assertThat(account.getBalanceUsd()).isEqualByComparingTo("-1.00");
  }

  @Test
  @DisplayName("마이너스 잔액에서 더 빼면 잔액 부족으로 거절한다")
  void adjustUsdBalance_RejectsOutgoingOnNegativeBalance() {
    Account account = accountWithUsd("1.00");
    account.applyDividendAdjustment(new BigDecimal("-5.00"));

    assertThatThrownBy(() -> account.adjustUsdBalance(new BigDecimal("-1.00")))
      .isInstanceOf(AccountException.class)
      .hasFieldOrPropertyWithValue("errorCode", "INSUFFICIENT_USD_BALANCE");
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("-4.00");
  }

  // 원화 → 달러 환전 누계 · 평균 환율이 있는 달러 잔액 계좌
  private static Account exchanged(String balanceUsd, String totalKrw, String totalUsd, String avgRate) {
    return Account.builder()
      .accountNumber("1001-2024-0001")
      .accountName("메인 계좌")
      .balanceKrw(new BigDecimal("1000000"))
      .balanceUsd(new BigDecimal(balanceUsd))
      .totalExchangedKrw(new BigDecimal(totalKrw))
      .totalExchangedUsd(new BigDecimal(totalUsd))
      .avgExchangeRate(new BigDecimal(avgRate))
      .build();
  }

  @Test
  @DisplayName("부분 역환전은 남은 달러 비율만큼 두 환전 누계를 줄이고 평균 환율은 그대로 둔다")
  void exchangeUsdToKrw_Partial_ScalesTotals() {
    Account account = exchanged("1000.00", "1300000", "1000.00", "1300");

    account.exchange(ExchangeDirection.USD_TO_KRW, new BigDecimal("999.99"), RATE);

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("13");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("0.01");
    assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("1300");
  }

  @Test
  @DisplayName("매도 대금이 섞인 달러 잔액의 절반을 역환전하면 두 환전 누계도 절반이 된다")
  void exchangeUsdToKrw_HalfOfMixedBalance_HalvesTotals() {
    Account account = exchanged("2000.00", "1300000", "1000.00", "1300");

    account.exchange(ExchangeDirection.USD_TO_KRW, new BigDecimal("1000.00"), RATE);

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("650000");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("500.00");
    assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("1300");
  }

  @Test
  @DisplayName("전액 역환전은 두 환전 누계와 평균 환율을 0 으로 만든다")
  void exchangeUsdToKrw_All_ResetsTotals() {
    Account account = exchanged("1000.00", "1300000", "1000.00", "1300");

    account.exchange(ExchangeDirection.USD_TO_KRW, new BigDecimal("1000.00"), RATE);

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("0");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("0");
    assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("새 평균이 정상 환율 범위 밖이면 이번 환전 금액으로 두 누계를 다시 시작한다")
  void exchangeKrwToUsd_AverageOutOfRange_RestartsTotals() {
    Account account = exchanged("1000.00", "1300000", "10.00", "130000");

    account.exchange(ExchangeDirection.KRW_TO_USD, new BigDecimal("13000"), RATE);

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("13000");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("10.00");
    assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("1300");
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("1010.00");
  }

  @Test
  @DisplayName("달러 누계 없이 남은 원화 누계는 평균 환율로 달러 누계를 맞춘다")
  void alignExchangeTotals_MissingUsdTotal_DerivesFromAverage() {
    Account account = exchanged("1000.00", "1300000", "0", "1300");

    account.alignExchangeTotals();

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("1300000");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("1000.00");
  }

  @Test
  @DisplayName("원화 누계를 더하고 달러 누계는 그대로인 계좌는 평균 환율로 달러 누계를 맞춘다")
  void alignExchangeTotals_StaleUsdTotal_DerivesFromAverage() {
    Account account = exchanged("2000.00", "2700000", "1000.00", "1350");

    account.alignExchangeTotals();

    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("2000.00");
  }

  @Test
  @DisplayName("평균 환율이 0 이면 남은 달러 누계도 0 으로 맞춘다")
  void alignExchangeTotals_ZeroAverage_ClearsTotals() {
    Account account = exchanged("0", "0", "1000.00", "0");

    account.alignExchangeTotals();

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("0");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("두 누계의 비율이 평균 환율과 1% 안으로 맞으면 그대로 둔다")
  void alignExchangeTotals_Consistent_KeepsTotals() {
    Account account = exchanged("0.01", "13", "0.01", "1299.37");

    account.alignExchangeTotals();

    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("13");
    assertThat(account.getTotalExchangedUsd()).isEqualByComparingTo("0.01");
  }

  // 환전 이력 없는 계좌
  private static Account account(String balanceKrw, String balanceUsd) {
    return Account.builder().accountNumber("1001-2024-0001").accountName("메인 계좌")
      .balanceKrw(new BigDecimal(balanceKrw)).balanceUsd(new BigDecimal(balanceUsd)).build();
  }

  @Test
  @DisplayName("환전은 바뀐 두 잔액을 부호 있는 금액으로 돌려준다")
  void exchange_ReturnsSignedChange() {
    assertThat(account("1000000", "0").exchange(ExchangeDirection.KRW_TO_USD, new BigDecimal("13000"), RATE))
      .isEqualTo(new BalanceChange(new BigDecimal("-13000"), new BigDecimal("10.00")));
    assertThat(account("0", "10.00").exchange(ExchangeDirection.USD_TO_KRW, new BigDecimal("10.00"), RATE))
      .isEqualTo(new BalanceChange(new BigDecimal("13000"), new BigDecimal("-10.00")));
  }

  @Test
  @DisplayName("평균 환율은 달러 잔액이 아니라 환전으로 받은 달러 누계로 다시 구한다")
  void exchange_AverageWeightedByExchangedUsd() {
    for (String balanceUsd : new String[]{"100.00", "0"}) {
      Account account = exchanged(balanceUsd, "1300000", "1000.00", "1300");
      account.depositKrw(new BigDecimal("400000"));

      account.exchange(ExchangeDirection.KRW_TO_USD, new BigDecimal("1400000"), new BigDecimal("1400"));

      // (1,300,000 + 1,400,000)원 / (1,000 + 1,000)달러
      assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("1350");
    }
  }

  @Test
  @DisplayName("첫 환전의 평균 환율은 그 환율이다")
  void exchange_First_AverageIsRate() {
    Account account = account("1300000", "0");

    account.exchange(ExchangeDirection.KRW_TO_USD, new BigDecimal("1300000"), RATE);

    assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("1300");
  }

  @Test
  @DisplayName("입금 · 역환전 뒤 원화 잔액이 10조 원에 닿으면 거절하고 두 잔액은 그대로다")
  void rejectsKrwBalanceOverLimit() {
    Account account = account("9999999990000", "100.00");

    assertThatThrownBy(() -> account.depositKrw(new BigDecimal("10000")))
      .isInstanceOf(AccountException.class)
      .hasMessage(AccountResponse.KRW_BALANCE_LIMIT_EXCEEDED.getMessage());
    assertThatThrownBy(() -> account.exchange(ExchangeDirection.USD_TO_KRW, new BigDecimal("100"), RATE))
      .isInstanceOf(AccountException.class)
      .hasMessage(AccountResponse.KRW_BALANCE_LIMIT_EXCEEDED.getMessage());

    assertThat(account.getBalanceKrw()).isEqualByComparingTo("9999999990000");
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("100");
    account.depositKrw(new BigDecimal("9999"));
    assertThat(account.getBalanceKrw()).isEqualByComparingTo("9999999999999");
  }

  @Test
  @DisplayName("매도 정산 · 환전 뒤 달러 잔액이 10조 달러에 닿으면 거절하고 두 잔액과 평균 환율은 그대로다")
  void rejectsUsdBalanceOverLimit() {
    Account account = exchanged("9999999999990.00", "1300000", "1000.00", "1300");
    BigDecimal krwBefore = account.getBalanceKrw();

    assertThatThrownBy(() -> account.adjustUsdBalance(new BigDecimal("10.00")))
      .isInstanceOf(AccountException.class)
      .hasMessage(AccountResponse.USD_BALANCE_LIMIT_EXCEEDED.getMessage());
    assertThatThrownBy(() -> account.exchange(ExchangeDirection.KRW_TO_USD, new BigDecimal("13000"), RATE))
      .isInstanceOf(AccountException.class)
      .hasMessage(AccountResponse.USD_BALANCE_LIMIT_EXCEEDED.getMessage());

    assertThat(account.getBalanceKrw()).isEqualByComparingTo(krwBefore);
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("9999999999990");
    assertThat(account.getTotalExchangedKrw()).isEqualByComparingTo("1300000");
    assertThat(account.getAvgExchangeRate()).isEqualByComparingTo("1300");
    account.adjustUsdBalance(new BigDecimal("9.99"));
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("9999999999999.99");
  }

  @ParameterizedTest(name = "{0} {1} → {2}")
  @CsvSource({
    // 최소 금액 → 잔액 → 최대 금액 순서
    "KRW_TO_USD, 0,        INVALID_AMOUNT",
    "KRW_TO_USD, -1000,    INVALID_AMOUNT",
    "KRW_TO_USD, 999,      INSUFFICIENT_AMOUNT",
    "KRW_TO_USD, 60000001, INSUFFICIENT_BALANCE",
    "KRW_TO_USD, 50000001, EXCESSIVE_AMOUNT",
    "USD_TO_KRW, 0.99,     INSUFFICIENT_AMOUNT",
    "USD_TO_KRW, 10.01,    INSUFFICIENT_BALANCE",
  })
  @DisplayName("환전할 수 없는 금액은 까닭에 맞는 오류로 거절하고 잔액은 그대로다")
  void exchange_Rejected(ExchangeDirection direction, BigDecimal amount, CommonResponse reason) {
    Account account = account("60000000", "10.00");

    assertThatThrownBy(() -> account.exchange(direction, amount, RATE))
      .isInstanceOf(BusinessException.class)
      .extracting("code").isEqualTo(reason);
    assertThat(account.getBalanceKrw()).isEqualByComparingTo("60000000");
    assertThat(account.getBalanceUsd()).isEqualByComparingTo("10.00");
  }

  @ParameterizedTest(name = "{0}원 + {1}달러 = {2}원")
  @CsvSource({
    "1000000, 1000, 2300000",
    "1000000, 0,    1000000",
    "0,       1000, 1300000",
    "1000,    0.50, 1650",
    "0,       -5,   -6500",
  })
  @DisplayName("총 자산은 원화 잔액에 환산한 달러 잔액을 더한 값이다")
  void totalValueInKrw(String krw, String usd, String expected) {
    assertThat(account(krw, usd).totalValueInKrw(RATE)).isEqualByComparingTo(expected);
  }

  @Test
  @DisplayName("환율이 없거나 0 이면 달러 잔액이 있는 계좌의 총 자산을 내지 않고 거절한다")
  void totalValueInKrw_NoRate_Rejected() {
    for (BigDecimal rate : new BigDecimal[]{null, BigDecimal.ZERO}) {
      assertThatThrownBy(() -> account("0", "0.50").totalValueInKrw(rate))
        .isInstanceOf(BusinessException.class)
        .extracting("code").isEqualTo(CommonResponse.INVALID_EXCHANGE_RATE);
      assertThat(account("1000", "0").totalValueInKrw(rate)).isEqualByComparingTo("1000");
    }
  }
}
