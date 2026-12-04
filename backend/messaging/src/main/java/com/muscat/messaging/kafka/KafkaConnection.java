package com.muscat.messaging.kafka;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.common.config.SaslConfigs;

/**
 * Kafka 브로커 주소와 서비스 계정(사용자 이름이 비면 인증 없는 평문 접속).
 */
public record KafkaConnection(String bootstrapServers, String username, String password) {

  private static final String MECHANISM = "SCRAM-SHA-512";
  private static final String LOGIN_MODULE = "org.apache.kafka.common.security.scram.ScramLoginModule";

  // 프로듀서 · 컨슈머 공통 접속 설정
  public Map<String, Object> props() {
    Map<String, Object> props = new HashMap<>();
    props.put(CommonClientConfigs.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    if (username == null || username.isBlank()) {
      return props;
    }
    props.put(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SASL_PLAINTEXT");
    props.put(SaslConfigs.SASL_MECHANISM, MECHANISM);
    props.put(SaslConfigs.SASL_JAAS_CONFIG,
      LOGIN_MODULE + " required username=\"" + quoted(username) + "\" password=\"" + quoted(password) + "\";");
    return props;
  }

  // JAAS 따옴표 값 안의 역슬래시 · 따옴표
  private static String quoted(String value) {
    return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  @Override
  public String toString() {
    return "KafkaConnection[bootstrapServers=" + bootstrapServers + ", username=" + username + "]";
  }
}
