package com.muscat.trade.domain.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

// 분할이 반영된 첫 거래일과 분할 전 1주가 분할 뒤 몇 주인지
public record SplitRatio(LocalDate date, BigDecimal ratio) {
}
