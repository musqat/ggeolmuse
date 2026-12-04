package com.muscat.trade.config;

import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.messaging.kafka.KafkaConnection;
import com.muscat.messaging.kafka.KafkaConnectionConfig;
import com.muscat.messaging.kafka.KafkaFactories;
import com.muscat.trade.domain.event.DividendReconcileRequest;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

// Trade 서비스 Kafka 프로듀서 설정
@Configuration
@Import(KafkaConnectionConfig.class)
@RequiredArgsConstructor
public class KafkaProducerConfig {

  private final MeterRegistry meterRegistry;
  private final KafkaConnection kafkaConnection;


  /**
   * 공통 Producer 설정 생성
   */
  private Map<String, Object> getCommonProducerConfig() {
    Map<String, Object> configProps = KafkaFactories.producerProps(kafkaConnection);
    configProps.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5000); // 브로커를 못 찾으면 5초 안에 실패 (기본 60초)
    configProps.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "gzip");
    configProps.put(ProducerConfig.LINGER_MS_CONFIG, 10);
    configProps.put(ProducerConfig.BATCH_SIZE_CONFIG, 16384);
    return configProps;
  }

  @Bean
  public ProducerFactory<String, TradeCompletedEvent> tradeEventProducerFactory() {
    return KafkaFactories.producerFactory(getCommonProducerConfig(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, TradeCompletedEvent> tradeCompletedKafkaTemplate() {
    return new KafkaTemplate<>(tradeEventProducerFactory());
  }

  @Bean
  public ProducerFactory<String, DividendReconcileRequest> dividendReconcileProducerFactory() {
    return KafkaFactories.producerFactory(getCommonProducerConfig(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, DividendReconcileRequest> dividendReconcileKafkaTemplate() {
    return new KafkaTemplate<>(dividendReconcileProducerFactory());
  }

  @Bean
  public ProducerFactory<String, DividendPayoutEvent> dividendPayoutEventProducerFactory() {
    return KafkaFactories.producerFactory(getCommonProducerConfig(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, DividendPayoutEvent> dividendPayoutKafkaTemplate() {
    return new KafkaTemplate<>(dividendPayoutEventProducerFactory());
  }
}
