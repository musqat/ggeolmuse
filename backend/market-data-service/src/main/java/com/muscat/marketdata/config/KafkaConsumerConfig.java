package com.muscat.marketdata.config;

import com.muscat.messaging.event.AssetCreatedEvent;
import com.muscat.messaging.kafka.KafkaConnection;
import com.muscat.messaging.kafka.KafkaConnectionConfig;
import com.muscat.messaging.kafka.KafkaFactories;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

// Market Data 서비스 Kafka 컨슈머 설정(종목 생성 이벤트를 받아 수집)
@EnableKafka
@Configuration
@Import(KafkaConnectionConfig.class)
@RequiredArgsConstructor
public class KafkaConsumerConfig {

  private final MeterRegistry meterRegistry;
  private final KafkaConnection kafkaConnection;


  @Value("${marketdata.kafka.collection-concurrency:6}")
  private int concurrency;

  @Value("${marketdata.kafka.max-poll-records:1}")
  private int maxPollRecords;

  @Value("${marketdata.kafka.max-poll-interval-ms:600000}")
  private int maxPollIntervalMs;

  @Bean
  public ConsumerFactory<String, AssetCreatedEvent> assetEventConsumerFactory() {
    Map<String, Object> props = KafkaFactories.jsonConsumerProps(
      kafkaConnection, "market-data-collection-group", AssetCreatedEvent.class);

    // 한 번에 한 건(리스너 안에서 수집을 끝내 느린 종목 하나가 max.poll.interval.ms 를 넘기지 않게)
    props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, maxPollRecords);
    props.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, maxPollIntervalMs);

    return KafkaFactories.consumerFactory(props, meterRegistry);
  }

  // market.asset.created 파티션 수와 같은 스레드 수(DB 커넥션 풀 20 보다 작게)
  @Bean
  public ConcurrentKafkaListenerContainerFactory<String, AssetCreatedEvent>
  assetEventListenerFactory() {
    return KafkaFactories.manualAckContainer(assetEventConsumerFactory(), concurrency,
      KafkaFactories.deadLetterErrorHandler(dltKafkaTemplate(), meterRegistry));
  }

  /**
   * 재시도로 못 살린 메시지를 .DLT 토픽에 넣는 템플릿
   */
  @Bean
  public KafkaTemplate<String, Object> dltKafkaTemplate() {
    return KafkaFactories.dltTemplate(kafkaConnection, meterRegistry);
  }
}
