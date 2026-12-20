package com.muscat.trade.domain.service;

import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.domain.dto.market.TradeQuote;
import java.math.BigDecimal;
import java.time.LocalDate;

public interface MarketDataService {

  // 주문 날짜에서 체결할 거래일과 그날 시세(미국 동부 오늘보다 뒤면 거절, 주말은 직전 거래일, 평일 휴장은 거절)
  TradeQuote quoteOn(String symbol, LocalDate requested);

  // 받아 둔 시세로 정한 체결가(직접 입력은 그날 고가 · 저가 범위 검증, 나머지는 그 가격 유형의 시세)
  BigDecimal tradePrice(TradeQuote quote, PriceType priceType, BigDecimal manualPrice);
}
