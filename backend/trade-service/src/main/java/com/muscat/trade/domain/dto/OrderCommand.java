package com.muscat.trade.domain.dto;

import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.request.IdempotencyKey;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 주문 한 건(사용자 · 계좌 · 종목 · 수량 · 요청 거래일 · 가격 유형 · 직접 입력 가격 · 매수/매도 · 중복 요청 키, 키는 없을 수 있음).
 */
public record OrderCommand(String userId, Long accountId, String symbol, BigDecimal quantity, LocalDate tradeDate,
                           PriceType priceType, BigDecimal manualPrice, TradeType tradeType, IdempotencyKey key) {

  // 같은 키로 다른 주문을 보냈는지 가르는 지문(사용자 · 키 제외)
  public String fingerprint() {
    return IdempotencyKey.fingerprint(tradeType.name(), accountId, symbol, quantity, tradeDate, priceType, manualPrice);
  }
}
