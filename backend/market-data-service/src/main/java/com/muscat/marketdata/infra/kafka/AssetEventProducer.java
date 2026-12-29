package com.muscat.marketdata.infra.kafka;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.messaging.event.AssetCreatedEvent;
import com.muscat.messaging.kafka.EventPublishing;
import java.time.Duration;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

// Asset 생성 이벤트 발행(수집은 컨슈머가 비동기로)
@Slf4j
@Component
@RequiredArgsConstructor
public class AssetEventProducer implements AssetEventPort {

  private static final String ASSET_CREATED_TOPIC = "market.asset.created";

  // 브로커 확인을 기다리는 시간(프로듀서의 브로커 찾기 상한과 같게)
  private static final Duration SEND_TIMEOUT = Duration.ofSeconds(5);

  private final KafkaTemplate<String, AssetCreatedEvent> assetCreatedKafkaTemplate;

  /**
   * 심볼 생성 이벤트 발행
   */
  @Override
  public void publishAssetCreated(Asset asset, boolean collectData,
                                  LocalDate fromDate, LocalDate toDate,
                                  boolean includeDividends) {
    AssetCreatedEvent event = event(asset, collectData, fromDate, toDate, includeDividends);
    log.debug("종목 생성 이벤트 발행 중: symbol={}, collectData={}",
      asset.getSymbol(), collectData);

    // 트랜잭션 안이면 커밋 뒤에 전송(먼저 보내면 수집 컨슈머가 빈 종목을 봄)
    if (!EventPublishing.sendAfterCommit(assetCreatedKafkaTemplate, ASSET_CREATED_TOPIC, event.getSymbol(), event)) {
      throw new MarketDataException(MarketDataResponse.EVENT_PUBLISH_FAILED);
    }
  }

  @Override
  public void publishRecollect(Asset asset, LocalDate fromDate, LocalDate toDate) {
    AssetCreatedEvent event = event(asset, true, fromDate, toDate, true);
    EventPublishing.sendAndWait(assetCreatedKafkaTemplate, ASSET_CREATED_TOPIC, event.getSymbol(), event, SEND_TIMEOUT,
      e -> new MarketDataException(MarketDataResponse.EVENT_PUBLISH_FAILED, e));
  }

  private static AssetCreatedEvent event(Asset asset, boolean collectData, LocalDate fromDate, LocalDate toDate,
                                         boolean includeDividends) {
    AssetCreatedEvent event = AssetCreatedEvent.builder()
      .symbol(asset.getSymbol())
      .name(asset.getName())
      .country(asset.getCountry())
      .currency(asset.getCurrency())
      .assetType(asset.getAssetType())
      .marketCap(asset.getMarketCap())
      // 수집 옵션
      .collectData(collectData)
      .fromDate(fromDate)
      .toDate(toDate)
      .includeDividends(includeDividends)
      .build();
    return EventPublishing.stamp(event, "ASSET_CREATED", "market-data-service");
  }
}
