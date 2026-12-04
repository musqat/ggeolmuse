package com.muscat.marketdata.config;

import com.muscat.messaging.event.AssetCreatedEvent;
import com.muscat.messaging.event.DividendUpdatedEvent;
import com.muscat.messaging.event.StockSplitEvent;
import com.muscat.messaging.kafka.KafkaConnection;
import com.muscat.messaging.kafka.KafkaConnectionConfig;
import com.muscat.messaging.kafka.KafkaFactories;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

// Market Data 서비스 Kafka 프로듀서 설정
@Configuration
@Import(KafkaConnectionConfig.class)
@RequiredArgsConstructor
public class KafkaProducerConfig {

  private final MeterRegistry meterRegistry;
  private final KafkaConnection kafkaConnection;


  @Bean
  public ProducerFactory<String, DividendUpdatedEvent> dividendEventProducerFactory() {
    return KafkaFactories.producerFactory(producerProps(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, DividendUpdatedEvent> dividendEventKafkaTemplate() {
    return new KafkaTemplate<>(dividendEventProducerFactory());
  }

  @Bean
  public ProducerFactory<String, AssetCreatedEvent> assetCreatedProducerFactory() {
    return KafkaFactories.producerFactory(producerProps(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, AssetCreatedEvent> assetCreatedKafkaTemplate() {
    return new KafkaTemplate<>(assetCreatedProducerFactory());
  }

  @Bean
  public ProducerFactory<String, StockSplitEvent> splitEventProducerFactory() {
    return KafkaFactories.producerFactory(producerProps(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, StockSplitEvent> splitEventKafkaTemplate() {
    return new KafkaTemplate<>(splitEventProducerFactory());
  }

  private Map<String, Object> producerProps() {
    Map<String, Object> props = KafkaFactories.producerProps(kafkaConnection);
    props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "gzip");
    props.put(ProducerConfig.LINGER_MS_CONFIG, 10);
    props.put(ProducerConfig.BATCH_SIZE_CONFIG, 16384);
    return props;
  }
}
