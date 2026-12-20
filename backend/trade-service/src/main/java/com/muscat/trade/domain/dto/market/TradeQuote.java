package com.muscat.trade.domain.dto.market;

import com.muscat.commonlib.dto.StockPriceDto;
import java.time.LocalDate;

// 주문 날짜에서 정한 거래일과 그날 받은 종목 시세
public record TradeQuote(String symbol, LocalDate tradeDate, StockPriceDto ohlc) {
}
