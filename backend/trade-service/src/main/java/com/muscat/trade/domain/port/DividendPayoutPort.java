package com.muscat.trade.domain.port;

import com.muscat.trade.domain.entity.DividendPayout;

// 배당 몫 목표 금액 발행 포트
public interface DividendPayoutPort {

  void publish(DividendPayout payout);
}
