package com.muscat.marketdata.infra.kafka;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.messaging.event.DividendUpdatedEvent;
import com.muscat.messaging.kafka.EventPublishing;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

// 배당금 업데이트 이벤트 발행
@Slf4j
@Component
@RequiredArgsConstructor
public class DividendEventProducer {

  private static final String DIVIDEND_UPDATED_TOPIC = "market.dividend.updated";

  // 브로커 확인을 기다리는 시간(프로듀서의 브로커 찾기 상한과 같게)
  private static final Duration SEND_TIMEOUT = Duration.ofSeconds(5);

  private final KafkaTemplate<String, DividendUpdatedEvent> kafkaTemplate;

  // 브로커 확인까지 보내기(못 받으면 EVENT_PUBLISH_FAILED, 배당 저장 트랜잭션을 되돌려 다음 수집이 다시 보냄)
  public void publishDividendUpdated(Dividend dividend) {
    DividendUpdatedEvent event = DividendUpdatedEvent.builder()
      .symbol(dividend.getSymbol())
      .exDate(dividend.getExDate())
      .amount(dividend.getAmount())
      .currency(dividend.getCurrency())
      .build();
    EventPublishing.stamp(event, "DIVIDEND_UPDATED", "market-data-service");

    log.debug("배당 업데이트 이벤트 발행 중: symbol={}, exDate={}, amount={}",
      dividend.getSymbol(), dividend.getExDate(), dividend.getAmount());

    EventPublishing.sendAndWait(kafkaTemplate, DIVIDEND_UPDATED_TOPIC, dividend.getSymbol(), event, SEND_TIMEOUT,
      e -> new MarketDataException(MarketDataResponse.EVENT_PUBLISH_FAILED, e));
  }

  public void publishBatch(List<Dividend> dividends) {
    if (dividends == null || dividends.isEmpty()) {
      return;
    }

    log.debug("배당 이벤트 일괄 발행 중: {}건", dividends.size());
    dividends.forEach(this::publishDividendUpdated);
  }
}
