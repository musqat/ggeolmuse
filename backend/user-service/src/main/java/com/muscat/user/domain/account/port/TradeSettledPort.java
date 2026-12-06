package com.muscat.user.domain.account.port;

import com.muscat.messaging.event.TradeCompletedEvent;

// 체결 정산 완료 발행 포트
public interface TradeSettledPort {

  void publish(TradeCompletedEvent trade);
}
