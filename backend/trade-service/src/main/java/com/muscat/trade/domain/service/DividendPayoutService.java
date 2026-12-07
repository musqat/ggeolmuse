package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.TradePosition;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;

// 계좌 · 종목의 배당 몫을 거래 기록으로 다시 계산해 바뀐 몫만 저장하고 목표 금액을 보냄
public interface DividendPayoutService {

  int reconcile(String userId, Long accountId, String symbol);

  int reconcile(String userId, Long accountId, String symbol, boolean resend, Collection<LocalDate> settledExDates);

  Map<TradePosition, BigDecimal> dividendsOnHeldShares(String userId);
}
