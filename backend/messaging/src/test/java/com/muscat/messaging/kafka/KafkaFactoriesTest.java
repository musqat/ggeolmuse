package com.muscat.messaging.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;

import com.muscat.messaging.event.AssetCreatedEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.CommonClientConfigs;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.serialization.Deserializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.mock.MockProducerFactory;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

@DisplayName("서비스 Kafka 설정 공통 값")
class KafkaFactoriesTest {

  private static final String BOOTSTRAP = "kafka:9092";
  // 클라이언트를 실제로 만드는 테스트용(브로커가 없어도 만들어지고 이름이 풀리는지)
  private static final String LOCAL_BOOTSTRAP = "localhost:9092";
  private static final KafkaConnection KAFKA = new KafkaConnection(BOOTSTRAP, "", "");
  private static final KafkaConnection LOCAL = new KafkaConnection(LOCAL_BOOTSTRAP, "", "");

  @Test
  @DisplayName("프로듀서는 문자열 키 · JSON 값에 acks=all · 재시도 3 · 멱등 전송이고, 서비스가 값을 더할 수 있다")
  void producerProps() {
    Map<String, Object> props = KafkaFactories.producerProps(KAFKA);
    props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG, "gzip");

    assertThat(props)
      .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, BOOTSTRAP)
      .containsEntry(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class)
      .containsEntry(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class)
      .containsEntry(ProducerConfig.ACKS_CONFIG, "all")
      .containsEntry(ProducerConfig.RETRIES_CONFIG, 3)
      .containsEntry(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true)
      .containsEntry(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5000)
      .containsEntry(ProducerConfig.COMPRESSION_TYPE_CONFIG, "gzip");
  }

  @Test
  @DisplayName("서비스 계정이 있으면 프로듀서 · 컨슈머 · DLT 템플릿 모두 SASL/SCRAM 으로 접속한다")
  void scramConnectionReachesEveryClient() {
    KafkaConnection scram = new KafkaConnection(BOOTSTRAP, "user-service", "s3cret");

    Map<String, Object> producer = KafkaFactories.producerProps(scram);
    Map<String, Object> consumer = KafkaFactories.jsonConsumerProps(scram, "g", TradeCompletedEvent.class);
    Map<String, Object> dlt = KafkaFactories.dltTemplate(scram, new SimpleMeterRegistry())
      .getProducerFactory().getConfigurationProperties();

    for (Map<String, Object> props : List.of(producer, consumer, dlt)) {
      assertThat(props)
        .containsEntry(CommonClientConfigs.SECURITY_PROTOCOL_CONFIG, "SASL_PLAINTEXT")
        .containsEntry(SaslConfigs.SASL_MECHANISM, "SCRAM-SHA-512")
        .containsKey(SaslConfigs.SASL_JAAS_CONFIG);
    }
  }

  @Test
  @DisplayName("컨슈머는 수동 커밋 · earliest 이고 값은 타입 헤더 없이 지정한 타입으로 읽는다")
  void jsonConsumerProps() {
    Map<String, Object> props =
      KafkaFactories.jsonConsumerProps(KAFKA, "user-service-trade-consumer", TradeCompletedEvent.class);

    assertThat(props)
      .containsEntry(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, BOOTSTRAP)
      .containsEntry(ConsumerConfig.GROUP_ID_CONFIG, "user-service-trade-consumer")
      .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
      .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest")
      .containsEntry(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
      .containsEntry(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class)
      .containsEntry(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, EventJsonDeserializer.class.getName())
      .containsEntry(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, TradeCompletedEvent.class.getName())
      .containsEntry(JacksonJsonDeserializer.TRUSTED_PACKAGES, "com.muscat.*")
      .containsEntry(JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false);
  }

  @Test
  @DisplayName("설정대로 만든 값 역직렬화기는 null 로 온 참거짓 칸을 false 로 읽는다")
  void jsonConsumerProps_ReadsNullPrimitiveAsDefault() {
    Map<String, Object> props =
      KafkaFactories.jsonConsumerProps(KAFKA, "market-data-asset-consumer", AssetCreatedEvent.class);
    byte[] json = "{\"symbol\":\"FQA\",\"collectData\":null}".getBytes(StandardCharsets.UTF_8);

    try (ErrorHandlingDeserializer<Object> deserializer = new ErrorHandlingDeserializer<>()) {
      deserializer.configure(props, false);
      Object read = deserializer.deserialize("market.asset.created", json);

      assertThat(read).isInstanceOf(AssetCreatedEvent.class);
      assertThat(((AssetCreatedEvent) read).getSymbol()).isEqualTo("FQA");
      assertThat(((AssetCreatedEvent) read).isCollectData()).isFalse();
    }
  }

  @Test
  @DisplayName("컨슈머 팩토리 설정으로 만든 역직렬화기가 모르는 필드가 있어도 지정한 타입으로 읽는다")
  void jsonConsumerFactory_ReadsGivenType() {
    ConsumerFactory<String, TradeCompletedEvent> factory =
      KafkaFactories.jsonConsumerFactory(KAFKA, "g", TradeCompletedEvent.class, new SimpleMeterRegistry());
    Map<String, Object> props = factory.getConfigurationProperties();
    byte[] json = """
      {"tradeId": 7, "accountId": 20, "addedLater": true}
      """.getBytes(StandardCharsets.UTF_8);

    // 컨슈머와 같은 방법으로 설정에서 생성
    try (Deserializer<?> deserializer = new ConsumerConfig(props)
      .getConfiguredInstance(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, Deserializer.class)) {
      deserializer.configure(props, false);

      assertThat(deserializer.deserialize("trading.trade.completed", json))
        .isInstanceOfSatisfying(TradeCompletedEvent.class, event -> {
          assertThat(event.getTradeId()).isEqualTo(7L);
          assertThat(event.getAccountId()).isEqualTo(20L);
        });
    }
  }

  @Test
  @DisplayName("컨테이너는 수동 커밋 · 지정한 동시성 · 넘긴 에러 핸들러로 만든다")
  void manualAckContainer() {
    ConsumerFactory<String, TradeCompletedEvent> consumerFactory =
      KafkaFactories.jsonConsumerFactory(KAFKA, "g", TradeCompletedEvent.class, new SimpleMeterRegistry());
    CommonErrorHandler errorHandler = new DefaultErrorHandler();

    ConcurrentKafkaListenerContainerFactory<String, TradeCompletedEvent> factory =
      KafkaFactories.manualAckContainer(consumerFactory, 3, errorHandler);
    ConcurrentMessageListenerContainer<String, TradeCompletedEvent> container =
      factory.createContainer("trading.trade.completed");

    assertThat(factory.getConsumerFactory()).isSameAs(consumerFactory);
    assertThat(container.getContainerProperties().getAckMode()).isEqualTo(ContainerProperties.AckMode.MANUAL);
    assertThat(container.getConcurrency()).isEqualTo(3);
    assertThat(container.getCommonErrorHandler()).isSameAs(errorHandler);
  }

  @Test
  @DisplayName("인증 · 권한 오류가 나면 소비자를 멈추지 않고 10초마다 다시 붙는다")
  void manualAckContainer_RetriesAuthExceptions() {
    ConsumerFactory<String, TradeCompletedEvent> consumerFactory =
      KafkaFactories.jsonConsumerFactory(KAFKA, "g", TradeCompletedEvent.class, new SimpleMeterRegistry());

    ConcurrentMessageListenerContainer<String, TradeCompletedEvent> container =
      KafkaFactories.manualAckContainer(consumerFactory, 1, new DefaultErrorHandler())
        .createContainer("trading.trade.completed");

    assertThat(container.getContainerProperties().getAuthExceptionRetryInterval()).isEqualTo(Duration.ofSeconds(10));
  }

  @Test
  @DisplayName("DLT 템플릿은 문자열 키로 acks=all 로 보낸다")
  void dltTemplate() {
    DefaultKafkaProducerFactory<String, Object> factory = dltFactory();

    assertThat(factory.getConfigurationProperties())
      .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, BOOTSTRAP)
      .containsEntry(ProducerConfig.ACKS_CONFIG, "all");
    assertThat(factory.getKeySerializerSupplier().get()).isInstanceOf(StringSerializer.class);
  }

  @Test
  @DisplayName("DLT 값은 못 읽은 메시지 원문(byte[])이면 그대로, 객체면 JSON 으로 쓴다")
  void dltTemplate_KeepsRawBytesAndWritesObjectsAsJson() {
    Serializer<Object> value = dltFactory().getValueSerializerSupplier().get();
    byte[] raw = "{\"userId\": broken".getBytes(StandardCharsets.UTF_8);

    assertThat(value).isNotNull();
    assertThat(value.serialize("user.account.deleted.DLT", raw)).isEqualTo(raw);
    assertThat(new String(value.serialize("user.account.deleted.DLT", Map.of("userId", "u-1")), StandardCharsets.UTF_8))
      .isEqualTo("{\"userId\":\"u-1\"}");
  }

  @SuppressWarnings("unchecked")
  private static DefaultKafkaProducerFactory<String, Object> dltFactory() {
    return (DefaultKafkaProducerFactory<String, Object>)
      KafkaFactories.dltTemplate(KAFKA, new SimpleMeterRegistry()).getProducerFactory();
  }

  @Test
  @DisplayName("컨슈머 팩토리로 만든 컨슈머는 지연 지표를 Micrometer 로 낸다")
  void consumerFactory_BindsClientMetrics() {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    ConsumerFactory<String, TradeCompletedEvent> factory = KafkaFactories.consumerFactory(
      KafkaFactories.jsonConsumerProps(LOCAL, "g", TradeCompletedEvent.class), meterRegistry);

    try (Consumer<String, TradeCompletedEvent> consumer = factory.createConsumer()) {
      assertThat(meterRegistry.find("kafka.consumer.fetch.manager.records.lag.max").meters()).isNotEmpty();
    }
  }

  @Test
  @DisplayName("JSON 컨슈머 팩토리로 만든 컨슈머도 지연 지표를 Micrometer 로 낸다")
  void jsonConsumerFactory_BindsClientMetrics() {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    ConsumerFactory<String, TradeCompletedEvent> factory =
      KafkaFactories.jsonConsumerFactory(LOCAL, "g", TradeCompletedEvent.class, meterRegistry);

    try (Consumer<String, TradeCompletedEvent> consumer = factory.createConsumer()) {
      assertThat(meterRegistry.find("kafka.consumer.fetch.manager.records.lag.max").meters()).isNotEmpty();
    }
  }

  @Test
  @DisplayName("프로듀서 팩토리로 만든 프로듀서는 전송 지표를 Micrometer 로 낸다")
  void producerFactory_BindsClientMetrics() {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    DefaultKafkaProducerFactory<String, Object> factory =
      KafkaFactories.producerFactory(KafkaFactories.producerProps(LOCAL), meterRegistry);

    assertProducerMetricsBound(factory, meterRegistry);
  }

  @Test
  @DisplayName("DLT 템플릿의 프로듀서도 전송 지표를 Micrometer 로 낸다")
  void dltTemplate_BindsClientMetrics() {
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    KafkaTemplate<String, Object> template = KafkaFactories.dltTemplate(LOCAL, meterRegistry);

    assertProducerMetricsBound((DefaultKafkaProducerFactory<String, Object>) template.getProducerFactory(),
      meterRegistry);
  }

  // 프로듀서를 하나 만들어 지표를 보고, 팩토리를 닫아 실제 프로듀서도 정리
  private static void assertProducerMetricsBound(
    DefaultKafkaProducerFactory<String, Object> factory, SimpleMeterRegistry meterRegistry) {
    factory.setPhysicalCloseTimeout(0);
    try {
      Producer<String, Object> producer = factory.createProducer();
      assertThat(producer).isNotNull();
      assertThat(meterRegistry.find("kafka.producer.record.error.total").meters()).isNotEmpty();
    } finally {
      factory.destroy();
    }
  }

  @Test
  @DisplayName("다시 해도 안 되는 메시지는 <토픽>.DLT 로 같은 키로 넘기고 kafka.dlt.records 를 올린다")
  void deadLetterErrorHandler_PublishesToDltAndCounts() {
    MockProducer<String, Object> producer =
      new MockProducer<>(true, null, new StringSerializer(), new JacksonJsonSerializer<>());
    KafkaTemplate<String, Object> dlt = new KafkaTemplate<>(new MockProducerFactory<>(() -> producer));
    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    CommonErrorHandler errorHandler = KafkaFactories.deadLetterErrorHandler(dlt, meterRegistry);
    ConsumerRecord<String, Object> record = new ConsumerRecord<>("user.account.deleted", 0, 5L, "user-1", "{}");

    // 역직렬화 실패는 다시 해도 같아 재시도 없이 넘김
    errorHandler.handleOne(new DeserializationException("bad json", new byte[0], false, null),
      record, null, mock(MessageListenerContainer.class));

    assertThat(producer.history()).extracting(ProducerRecord::topic, ProducerRecord::key)
      .containsExactly(tuple("user.account.deleted.DLT", "user-1"));
    assertThat(meterRegistry.get("kafka.dlt.records").counter().count()).isEqualTo(1.0);
  }
}
