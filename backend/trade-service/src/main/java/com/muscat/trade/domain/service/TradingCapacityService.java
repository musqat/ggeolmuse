package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.request.TradingCapacityRequestDto;
import com.muscat.trade.domain.dto.response.TradingCapacityResponseDto;

// 주문과 같은 체결가 · 수수료로 센 거래 가능 수량
public interface TradingCapacityService {

  // 계좌 잔액으로 살 수 있는 수량
  TradingCapacityResponseDto calculateBuyingCapacity(String userId, TradingCapacityRequestDto request);

  // 거래일에 팔 수 있는 수량(뒤 날짜 누적 보유까지 봄)
  TradingCapacityResponseDto calculateSellingCapacity(String userId, TradingCapacityRequestDto request);
}
