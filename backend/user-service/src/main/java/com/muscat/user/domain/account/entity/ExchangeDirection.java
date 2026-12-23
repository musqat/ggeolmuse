package com.muscat.user.domain.account.entity;

import com.muscat.commonlib.util.Amounts;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.exception.AccountException;
import java.math.BigDecimal;
import java.util.Arrays;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 환전 방향(낸 통화 → 받은 통화)
@Getter
@RequiredArgsConstructor
public enum ExchangeDirection {
  KRW_TO_USD(CurrencyType.KRW, CurrencyType.USD, new BigDecimal("10000000")),
  USD_TO_KRW(CurrencyType.USD, CurrencyType.KRW, new BigDecimal("10000"));

  private final CurrencyType from;
  private final CurrencyType to;
  // 감사 로그에 남기는 큰 환전의 기준(낸 통화 금액, 이 값은 빼고)
  private final BigDecimal largeAmount;

  // 통화 코드 둘의 방향(지원하지 않는 조합이면 예외)
  public static ExchangeDirection of(String from, String to) {
    return Arrays.stream(values())
      .filter(direction -> direction.from.is(from) && direction.to.is(to))
      .findFirst()
      .orElseThrow(() -> new AccountException(AccountResponse.INVALID_CURRENCY));
  }

  // 받는 금액(달러는 센트, 원화는 원 단위 반올림)
  public BigDecimal convert(BigDecimal amount, BigDecimal exchangeRate) {
    return switch (this) {
      case KRW_TO_USD -> Amounts.calculateKrwToUsd(amount, exchangeRate);
      case USD_TO_KRW -> Amounts.calculateUsdToKrw(amount, exchangeRate);
    };
  }
}
