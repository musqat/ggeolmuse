package com.muscat.user.domain.account.service;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto;
import com.muscat.user.domain.account.dto.response.OrderBalanceDto;
import java.math.BigDecimal;

// 잔액 조회 · 입금 · 환전 · 환율
public interface AccountBalanceService {

  // 계좌 잔액 조회
  BalanceResponseDto getAccountBalance(Long accountId, Long userId);

  // 주문 계산용 USD 잔액 · 수수료율 · 슬리피지율(환율 조회 없음)
  OrderBalanceDto getOrderBalance(Long accountId, Long userId);

  // KRW 입금(하루 안의 같은 중복 요청 키는 한 번만)
  void depositKrw(Long accountId, Long userId, BigDecimal krwAmount, IdempotencyKey key);

  // KRW 입금(중복 요청 키 없음)
  default void depositKrw(Long accountId, Long userId, BigDecimal krwAmount) {
    depositKrw(accountId, userId, krwAmount, null);
  }

  // KRW → USD 환전(하루 안의 같은 중복 요청 키는 한 번만)
  void exchangeKrwToUsd(Long accountId, Long userId, BigDecimal krwAmount, BigDecimal exchangeRate,
                        IdempotencyKey key);

  // KRW → USD 환전(중복 요청 키 없음)
  default void exchangeKrwToUsd(Long accountId, Long userId, BigDecimal krwAmount, BigDecimal exchangeRate) {
    exchangeKrwToUsd(accountId, userId, krwAmount, exchangeRate, null);
  }

  // USD → KRW 환전(하루 안의 같은 중복 요청 키는 한 번만)
  void exchangeUsdToKrw(Long accountId, Long userId, BigDecimal usdAmount, BigDecimal exchangeRate,
                        IdempotencyKey key);

  // USD → KRW 환전(중복 요청 키 없음)
  default void exchangeUsdToKrw(Long accountId, Long userId, BigDecimal usdAmount, BigDecimal exchangeRate) {
    exchangeUsdToKrw(accountId, userId, usdAmount, exchangeRate, null);
  }

  // 환율 조회 관련
  BigDecimal getCurrentExchangeRate();

  // 환전에 쓸 수 있는 환율 범위(환전 창의 수동 환율 칸 표시 · 환전 때 검사에 같이 씀)
  ExchangeRateRangeDto getExchangeRateRange();
}
