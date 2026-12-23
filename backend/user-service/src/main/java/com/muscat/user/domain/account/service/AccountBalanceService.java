package com.muscat.user.domain.account.service;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto;
import com.muscat.user.domain.account.dto.response.OrderBalanceDto;
import com.muscat.user.domain.account.entity.ExchangeDirection;
import java.math.BigDecimal;

// 잔액 조회 · 입금 · 환전 · 환율
public interface AccountBalanceService {

  // 계좌 잔액 조회
  BalanceResponseDto getAccountBalance(Long accountId, Long userId);

  // 주문 계산용 USD 잔액 · 수수료율 · 슬리피지율(환율 조회 없음)
  OrderBalanceDto getOrderBalance(Long accountId, Long userId);

  // KRW 입금(하루 안의 같은 중복 요청 키는 한 번만, 키는 없으면 null)
  void depositKrw(Long accountId, Long userId, BigDecimal krwAmount, IdempotencyKey key);

  // 환전(하루 안의 같은 중복 요청 키는 한 번만, 키는 없으면 null)
  void exchange(Long accountId, Long userId, ExchangeDirection direction, BigDecimal amount, BigDecimal exchangeRate,
                IdempotencyKey key);

  // 환율 조회 관련
  BigDecimal getCurrentExchangeRate();

  // 환전에 쓸 수 있는 환율 범위(환전 창의 수동 환율 칸 표시 · 환전 때 검사에 같이 씀)
  ExchangeRateRangeDto getExchangeRateRange();
}
