package com.muscat.user.domain.account.port;

import com.muscat.messaging.event.TradeCompletedEvent;

// 체결 정산 거절 발행 포트
public interface TradeRejectedPort {

  void publish(TradeCompletedEvent trade, String reasonCode, String reasonMessage);
}
