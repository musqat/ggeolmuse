package com.muscat.trade.domain.dto;

// 종목 하나와 그 체결 수(관리자 통계)
public record SymbolTradeCount(String symbol, long count) {
}
