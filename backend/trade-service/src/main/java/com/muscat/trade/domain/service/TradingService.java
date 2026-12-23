package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.OrderCommand;
import com.muscat.trade.domain.dto.response.TradeResponseDto;
import java.util.List;

public interface TradingService {

  // 매수 · 매도 주문 체결(가격 유형별, 하루 안의 같은 중복 요청 키는 처음 체결 하나)
  TradeResponseDto placeOrder(OrderCommand order);

  // 사용자별 거래 내역 조회
  List<TradeResponseDto> getUserTrades(String userId, int page, int size);

  // 특정 종목 거래 내역 조회
  List<TradeResponseDto> getTradesBySymbol(String userId, String symbol);

  // 사용자의 체결 한 건(없거나 남의 체결이면 TRADE_NOT_FOUND)
  TradeResponseDto getTrade(String userId, Long tradeId);
}
