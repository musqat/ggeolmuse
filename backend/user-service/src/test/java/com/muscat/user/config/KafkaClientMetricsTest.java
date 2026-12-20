package com.muscat.user.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.messaging.kafka.KafkaConnection;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Kafka 클라이언트 지표")
class KafkaClientMetricsTest {

  private static final KafkaConnection LOCAL_KAFKA = new KafkaConnection("localhost:9092", "", "");

  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

  @Test
  @DisplayName("프로듀서 팩토리마다 전송 지표 리스너가 있다")
  void everyProducerFactoryHasMetricsListener() throws Exception {
    List<ProducerFactory<?, ?>> factories = new ArrayList<>();
    for (Object bean : beans(producerConfig(), consumerConfig())) {
      if (bean instanceof ProducerFactory<?, ?> factory) {
        factories.add(factory);
      } else if (bean instanceof KafkaTemplate<?, ?> template) {
        factories.add(template.getProducerFactory());
      }
    }

    assertThat(factories).isNotEmpty().allSatisfy(factory ->
      assertThat(factory.getListeners()).hasAtLeastOneElementOfType(MicrometerProducerListener.class));
  }

  @Test
  @DisplayName("프로듀서마다 브로커를 못 찾으면 5초 안에 실패한다(요청 스레드 · DB 커넥션을 60초 쥐지 않음)")
  void everyProducerFailsFastWithoutBroker() throws Exception {
    List<ProducerFactory<?, ?>> factories = new ArrayList<>();
    for (Object bean : beans(producerConfig())) {
      if (bean instanceof ProducerFactory<?, ?> factory) {
        factories.add(factory);
      }
    }

    assertThat(factories).isNotEmpty().allSatisfy(factory ->
      assertThat(factory.getConfigurationProperties()).containsEntry(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5000));
  }

  @Test
  @DisplayName("컨슈머 팩토리마다 지연 지표 리스너가 있다")
  void everyConsumerFactoryHasMetricsListener() throws Exception {
    List<ConsumerFactory<?, ?>> factories = new ArrayList<>();
    for (Object bean : beans(consumerConfig())) {
      if (bean instanceof ConsumerFactory<?, ?> factory) {
        factories.add(factory);
      } else if (bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> container) {
        factories.add(container.getConsumerFactory());
      }
    }

    assertThat(factories).isNotEmpty().allSatisfy(factory ->
      assertThat(factory.getListeners()).hasAtLeastOneElementOfType(MicrometerConsumerListener.class));
  }

  private KafkaProducerConfig producerConfig() {
    KafkaProducerConfig config = new KafkaProducerConfig(meterRegistry, LOCAL_KAFKA);
    return config;
  }

  private KafkaConsumerConfig consumerConfig() {
    KafkaConsumerConfig config = new KafkaConsumerConfig(meterRegistry, LOCAL_KAFKA);
    ReflectionTestUtils.setField(config, "applicationName", "user-service");
    return config;
  }

  // 설정 클래스의 인자 없는 @Bean 메서드가 만드는 객체 전부
  private static List<Object> beans(Object... configs) throws Exception {
    List<Object> beans = new ArrayList<>();
    for (Object config : configs) {
      for (Method method : config.getClass().getDeclaredMethods()) {
        if (method.isAnnotationPresent(Bean.class) && method.getParameterCount() == 0) {
          beans.add(method.invoke(config));
        }
      }
    }
    return beans;
  }
}
