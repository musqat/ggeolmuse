package com.muscat.user.domain.account.service.support;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;
import static com.muscat.user.common.enums.type.CurrencyType.USD;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import com.muscat.commonlib.util.Amounts;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.domain.account.dto.response.ExchangeCalculationResult;
import com.muscat.user.domain.account.entity.Account;
import java.math.BigDecimal;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 계좌 관련 계산 로직을 담당하는 유틸리티
@Component
@Slf4j
public class AccountCalculator {

  // USD 잔액을 현재 환율로 KRW 환산
  public BigDecimal calculateUsdValueInKrw(Account account, BigDecimal currentExchangeRate) {
    if (account.getBalanceUsd() == null || currentExchangeRate == null) {
      return BigDecimal.ZERO;
    }

    if (Amounts.isEqual(account.getBalanceUsd(), BigDecimal.ZERO, USD.name())) {
      return BigDecimal.ZERO;
    }

    // 환율만 검증하는 평가용 환산(환전 최소 금액 검사 없음)
    if (currentExchangeRate == null || currentExchangeRate.signum() <= 0) {
      throw new BusinessException(CommonResponse.INVALID_EXCHANGE_RATE);
    }
    return Amounts.roundKrw(account.getBalanceUsd().multiply(currentExchangeRate));
  }

  // 총 자산 가치 (KRW + USD 환산가치)
  public BigDecimal calculateTotalValueInKrw(Account account, BigDecimal currentExchangeRate) {
    BigDecimal krwValue = account.getBalanceKrw() != null ? account.getBalanceKrw() : BigDecimal.ZERO;
    BigDecimal usdValueInKrw = calculateUsdValueInKrw(account, currentExchangeRate);

    return Amounts.roundKrw(krwValue.add(usdValueInKrw));
  }

  // 환전 요청 유효성 검증
  public void validateExchangeRequest(Account account, BigDecimal amount, String fromCurrency) {
    Amounts.validatePositiveAmount(amount);
    Amounts.validateMinimumExchangeAmount(amount, fromCurrency);

    BigDecimal currentBalance = getBalanceByCurrency(account, fromCurrency);
    Amounts.validateSufficientBalance(currentBalance, amount, fromCurrency);

    if (KRW.is(fromCurrency)) {
      Amounts.validateMaximumExchangeAmount(amount);
    }
  }

  // 환전 계산
  public ExchangeCalculationResult calculateExchangeWithCommission(
    Account account, BigDecimal amount, String fromCurrency, String toCurrency,
    BigDecimal exchangeRate) {

    if (KRW.is(fromCurrency) && USD.is(toCurrency)) {
      return ExchangeCalculationResult.ofKrwToUsd(amount, exchangeRate);
    }
    if (USD.is(fromCurrency) && KRW.is(toCurrency)) {
      return ExchangeCalculationResult.ofUsdToKrw(amount, exchangeRate);
    }
    throw new AccountException(AccountResponse.INVALID_CURRENCY);
  }

  // 평균 환율 계산(환전한 원화 누계 / 환전으로 받은 달러 누계)
  public BigDecimal calculateNewAverageRate(Account account, BigDecimal newKrwAmount, BigDecimal newExchangeRate) {
    BigDecimal currentTotalKrw = account.getTotalExchangedKrw() != null ?
      account.getTotalExchangedKrw() : BigDecimal.ZERO;
    BigDecimal currentTotalUsd = account.getTotalExchangedUsd() != null ?
      account.getTotalExchangedUsd() : BigDecimal.ZERO;

    BigDecimal newTotalKrw = currentTotalKrw.add(newKrwAmount);
    BigDecimal additionalUsd = Amounts.calculateKrwToUsd(newKrwAmount, newExchangeRate);
    BigDecimal newTotalUsd = currentTotalUsd.add(additionalUsd);

    if (Amounts.isEqual(newTotalUsd, BigDecimal.ZERO, USD.name())) {
      return BigDecimal.ZERO;
    }

    BigDecimal avgRate = newTotalKrw.divide(newTotalUsd, 10, Amounts.ROUND_MODE);
    return Amounts.roundExchangeRate(avgRate);
  }

  // 통화별 잔액 조회
  public BigDecimal getBalanceByCurrency(Account account, String currency) {
    CurrencyType type = CurrencyType.of(currency.toUpperCase(Locale.ROOT))
      .orElseThrow(() -> new AccountException(AccountResponse.INVALID_CURRENCY));
    BigDecimal balance = switch (type) {
      case KRW -> account.getBalanceKrw();
      case USD -> account.getBalanceUsd();
    };
    return balance != null ? balance : BigDecimal.ZERO;
  }


}
