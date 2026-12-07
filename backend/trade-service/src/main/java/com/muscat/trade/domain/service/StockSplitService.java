package com.muscat.trade.domain.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

// 분할 전 체결을 분할 기준 수량 · 체결가로 맞추고 보유 · 배당 몫을 다시 계산
public interface StockSplitService {

  // 분할이 반영된 첫 거래일과 분할 전 1주가 분할 뒤 몇 주인지
  record Split(LocalDate date, BigDecimal ratio) {
  }

  // 맞춘 체결 수와 보내지 못한 배당 몫 재계산 요청 수
  record Outcome(int adjusted, int reconcileFailed) {
  }

  Outcome apply(String symbol, List<Split> splits);
}
