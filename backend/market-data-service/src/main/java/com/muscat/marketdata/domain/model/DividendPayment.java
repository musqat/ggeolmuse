package com.muscat.marketdata.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;

// 종목의 배당 한 번(배당락일 · 주당 금액)
public record DividendPayment(String symbol, LocalDate exDate, BigDecimal amount) {
}
