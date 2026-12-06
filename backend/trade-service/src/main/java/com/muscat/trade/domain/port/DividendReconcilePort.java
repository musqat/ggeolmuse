package com.muscat.trade.domain.port;

import com.muscat.trade.domain.event.DividendReconcileRequest;

// 배당 몫 재계산 요청 발행 포트
public interface DividendReconcilePort {

  default void request(String userId, Long accountId, String symbol) {
    request(DividendReconcileRequest.of(userId, accountId, symbol));
  }

  void request(DividendReconcileRequest request);
}
