package com.muscat.trade.infra.kafka;

import com.muscat.trade.domain.repository.TradeRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// 체결 이벤트 발행 시각 저장
@Component
@RequiredArgsConstructor
public class TradePublishRecorder {

  private final TradeRepository tradeRepository;
  private final Clock clock;

  @Transactional
  public void recordPublished(Long tradeId) {
    tradeRepository.markEventPublished(tradeId, LocalDateTime.now(clock));
  }
}
