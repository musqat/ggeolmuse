package com.muscat.user.config;

import com.muscat.messaging.event.AccountDeletedEvent;
import com.muscat.messaging.event.EmailSendEvent;
import com.muscat.messaging.event.TradeRejectedEvent;
import com.muscat.messaging.event.TradeSettledEvent;
import com.muscat.messaging.event.UserDeletedEvent;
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

// User 서비스 Kafka 프로듀서 설정
@Configuration
@Import(KafkaConnectionConfig.class)
@RequiredArgsConstructor
public class KafkaProducerConfig {

  private final MeterRegistry meterRegistry;
  private final KafkaConnection kafkaConnection;


  @Bean
  public ProducerFactory<String, EmailSendEvent> emailEventProducerFactory() {
    return KafkaFactories.producerFactory(gzipProps(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, EmailSendEvent> emailEventKafkaTemplate() {
    return new KafkaTemplate<>(emailEventProducerFactory());
  }

  @Bean
  public ProducerFactory<String, AccountDeletedEvent> accountDeletedEventProducerFactory() {
    return KafkaFactories.producerFactory(gzipProps(), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, AccountDeletedEvent> accountDeletedKafkaTemplate() {
    return new KafkaTemplate<>(accountDeletedEventProducerFactory());
  }

  @Bean
  public ProducerFactory<String, TradeRejectedEvent> tradeRejectedEventProducerFactory() {
    return KafkaFactories.producerFactory(KafkaFactories.producerProps(kafkaConnection), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, TradeRejectedEvent> tradeRejectedKafkaTemplate() {
    return new KafkaTemplate<>(tradeRejectedEventProducerFactory());
  }

  @Bean
  public ProducerFactory<String, TradeSettledEvent> tradeSettledEventProducerFactory() {
    return KafkaFactories.producerFactory(KafkaFactories.producerProps(kafkaConnection), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, TradeSettledEvent> tradeSettledKafkaTemplate() {
    return new KafkaTemplate<>(tradeSettledEventProducerFactory());
  }

  @Bean
  public ProducerFactory<String, UserDeletedEvent> userDeletedEventProducerFactory() {
    return KafkaFactories.producerFactory(KafkaFactories.producerProps(kafkaConnection), meterRegistry);
  }

  @Bean
  public KafkaTemplate<String, UserDeletedEvent> userDeletedKafkaTemplate() {
    return new KafkaTemplate<>(userDeletedEventProducerFactory());
  }

  // 큰 본문(메일 · 계좌 삭제)은 압축
  private Map<String, Object> gzipProps() {
    Map<String, Object> props = KafkaFactories.producerProps(kafkaConnection);
    props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "gzip");
    return props;
  }
}
