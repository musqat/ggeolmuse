package com.muscat.marketdata.domain.model;

import java.math.BigDecimal;

// 상장 중인 종목과 최신 종가(일봉이 없으면 종가는 null)
public record ListedClose(String symbol, BigDecimal latestClose) {
}
