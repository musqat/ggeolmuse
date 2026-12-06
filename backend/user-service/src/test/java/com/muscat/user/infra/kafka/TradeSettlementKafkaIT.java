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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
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
