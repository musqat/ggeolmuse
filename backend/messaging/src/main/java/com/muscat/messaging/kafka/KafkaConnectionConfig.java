package com.muscat.messaging.kafka;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 서비스 Kafka 설정이 같이 쓰는 브로커 접속 값(계정은 KAFKA_USERNAME · KAFKA_PASSWORD, 비면 평문).
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConnectionConfig {

  @Bean
  public KafkaConnection kafkaConnection(
    @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
    @Value("${KAFKA_USERNAME:}") String username,
    @Value("${KAFKA_PASSWORD:}") String password) {
    return new KafkaConnection(bootstrapServers, username, password);
  }
}
