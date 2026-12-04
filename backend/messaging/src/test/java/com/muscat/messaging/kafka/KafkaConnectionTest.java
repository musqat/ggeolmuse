package com.muscat.messaging.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.SaslConfigs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Kafka 브로커 접속 값")
class KafkaConnectionTest {

  @Test
  @DisplayName("사용자 이름이 비면 브로커 주소만 넣는다")
  void plainWithoutUsername() {
    Map<String, Object> props = new KafkaConnection("kafka:9092", "", "").props();

    assertThat(props).containsExactly(Map.entry(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092"));
  }

  @Test
  @DisplayName("사용자 이름이 있으면 SASL/SCRAM-SHA-512 로 접속한다")
  void scramWithUsername() {
    Map<String, Object> props = new KafkaConnection("kafka:9092", "user-service", "s3cret").props();

    assertThat(props)
      .containsEntry(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, "kafka:9092")
      .containsEntry(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SASL_PLAINTEXT")
      .containsEntry(SaslConfigs.SASL_MECHANISM, "SCRAM-SHA-512")
      .containsEntry(SaslConfigs.SASL_JAAS_CONFIG,
        "org.apache.kafka.common.security.scram.ScramLoginModule required username=\"user-service\" password=\"s3cret\";");
  }

  @Test
  @DisplayName("JAAS 값 안의 따옴표 · 역슬래시는 글자 그대로 읽게 바꾼다")
  void escapesJaasValue() {
    Map<String, Object> props = new KafkaConnection("kafka:9092", "svc", "a\"b\\c").props();

    assertThat(props.get(SaslConfigs.SASL_JAAS_CONFIG))
      .isEqualTo("org.apache.kafka.common.security.scram.ScramLoginModule required username=\"svc\" password=\"a\\\"b\\\\c\";");
  }

  @Test
  @DisplayName("문자열로 찍어도 비밀번호는 나오지 않는다")
  void toStringHidesPassword() {
    String text = new KafkaConnection("kafka:9092", "user-service", "s3cret").toString();

    assertThat(text).contains("kafka:9092", "user-service").doesNotContain("s3cret");
  }
}
