package com.muscat.user.infra.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.messaging.event.TradeSettledEvent;
import com.muscat.messaging.kafka.KafkaConnection;
import com.muscat.messaging.kafka.KafkaFactories;
import com.muscat.user.common.enums.type.SettlementStatus;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.TradeSettlement;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.TradeSettlementRepository;
import com.muscat.user.domain.account.service.impl.AccountServiceImpl;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.infra.client.MarketDataServiceClientWrapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// 내장 Kafka 로 체결 이벤트를 보내면 user-service 가 Postgres 잔액에 반영하고 정산 완료 이벤트를 발행(실제 리스너 · 프로듀서)
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(partitions = 1, topics = {"trading.trade.completed", "user.trade.settled", "user.trade.rejected",
  "trading.trade.completed.DLT"})
@ActiveProfiles("test")
@DisplayName("체결 이벤트 → 잔액 정산 → 정산 완료 이벤트(Kafka · Postgres)")
class TradeSettlementKafkaIT {

  private static final String KEYCLOAK_ID = "keycloak-kafka-it";

  @Value("${spring.embedded.kafka.brokers}")
  private String brokers;

  @Autowired
  private AccountServiceImpl accountService;

  @Autowired
  private AccountRepository accountRepository;

  @Autowired
  private AccountHistoryRepository accountHistoryRepository;

  @Autowired
  private TradeSettlementRepository tradeSettlementRepository;

  @Autowired
  private UserRepository userRepository;

  @MockitoBean
  private MarketDataServiceClientWrapper marketDataServiceClientWrapper;

  @AfterEach
  void tearDown() {
    tradeSettlementRepository.deleteAll();
    accountHistoryRepository.deleteAll();
    accountRepository.deleteAll();
    userRepository.deleteAll();
  }

  @Test
  @DisplayName("매도 체결을 받으면 달러 잔액을 늘리고 APPLIED 로 남긴 뒤 같은 체결의 정산 완료를 발행한다")
  void sellSettlesAndPublishes() throws Exception {
    User user = userRepository.save(User.builder().email("kafka-it@example.com").passwordHash("encoded")
      .nickname("카프카 정산").keycloakId(KEYCLOAK_ID).build());
    CreateAccountRequestDto request = new CreateAccountRequestDto();
    request.setAccountName("카프카 계좌");
    request.setCommissionRate(new BigDecimal("0.001"));
    Account account = accountService.createAccount(user.getId(), request);

    KafkaConnection kafka = new KafkaConnection(brokers, "", "");
    KafkaTemplate<String, Object> producer =
      new KafkaTemplate<>(KafkaFactories.producerFactory(KafkaFactories.producerProps(kafka), new SimpleMeterRegistry()));
    TradeCompletedEvent sell = TradeCompletedEvent.builder().eventId("evt-9001").tradeId(9001L).userId(KEYCLOAK_ID)
      .accountId(account.getId()).symbol("AAPL").tradeType(TradeCompletedEvent.TradeType.SELL)
      .quantity(BigDecimal.ONE).price(new BigDecimal("50.00")).totalAmount(new BigDecimal("50.00")).currency("USD")
      .fee(BigDecimal.ZERO).build();

    try (Consumer<String, TradeSettledEvent> settled = KafkaFactories.<String, TradeSettledEvent>consumerFactory(
      fromEarliest(KafkaFactories.jsonConsumerProps(kafka, "kafka-it-settled", TradeSettledEvent.class)),
      new SimpleMeterRegistry()).createConsumer()) {
      settled.subscribe(List.of("user.trade.settled"));
      settled.poll(Duration.ofMillis(500));

      producer.send("trading.trade.completed", String.valueOf(account.getId()), sell).get();

      Optional<TradeSettledEvent> published = pollFor(settled, 9001L, Duration.ofSeconds(30));
      assertThat(published).as("정산 완료 이벤트").isPresent();
      assertThat(published.get().getAccountId()).isEqualTo(account.getId());
      assertThat(published.get().getUserId()).isEqualTo(KEYCLOAK_ID);
    }

    assertThat(tradeSettlementRepository.findById(9001L)).get()
      .extracting(TradeSettlement::getStatus).isEqualTo(SettlementStatus.APPLIED);
    assertThat(accountRepository.findById(account.getId()).orElseThrow().getBalanceUsd()).isEqualByComparingTo("50.00");
  }

  @Test
  @DisplayName("못 읽는 체결 메시지는 재시도 없이 DLT 로 넘기고 값은 받은 바이트 그대로 남긴다")
  void unreadableMessageKeepsRawBytesInDlt() throws Exception {
    KafkaConnection kafka = new KafkaConnection(brokers, "", "");
    Map<String, Object> producerProps = kafka.props();
    producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
    producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    KafkaTemplate<String, byte[]> producer = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(producerProps));
    byte[] raw = "{\"tradeId\": 9002, broken".getBytes(StandardCharsets.UTF_8);

    Map<String, Object> consumerProps = kafka.props();
    consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, "kafka-it-dlt");
    consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
    try (Consumer<String, byte[]> dlt = new DefaultKafkaConsumerFactory<String, byte[]>(consumerProps).createConsumer()) {
      dlt.subscribe(List.of("trading.trade.completed.DLT"));
      dlt.poll(Duration.ofMillis(500));

      producer.send("trading.trade.completed", "broken-9002", raw).get();

      Optional<byte[]> dead = Optional.empty();
      Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
      while (dead.isEmpty() && Instant.now().isBefore(deadline)) {
        for (ConsumerRecord<String, byte[]> record : dlt.poll(Duration.ofMillis(500))) {
          if ("broken-9002".equals(record.key())) {
            dead = Optional.of(record.value());
          }
        }
      }
      assertThat(dead).as("DLT 메시지").isPresent();
      assertThat(dead.get()).isEqualTo(raw);
    }
  }

  private static Map<String, Object> fromEarliest(Map<String, Object> props) {
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    return props;
  }

  private static Optional<TradeSettledEvent> pollFor(Consumer<String, TradeSettledEvent> consumer, long tradeId,
                                                     Duration timeout) {
    Instant deadline = Instant.now().plus(timeout);
    while (Instant.now().isBefore(deadline)) {
      for (ConsumerRecord<String, TradeSettledEvent> record : consumer.poll(Duration.ofMillis(500))) {
        if (record.value() != null && Long.valueOf(tradeId).equals(record.value().getTradeId())) {
          return Optional.of(record.value());
        }
      }
    }
    return Optional.empty();
  }
}
