package com.muscat.messaging.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.messaging.event.AccountDeletedEvent;
import com.muscat.messaging.event.AssetCreatedEvent;
import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.DividendUpdatedEvent;
import com.muscat.messaging.event.EmailSendEvent;
import com.muscat.messaging.event.StockSplitEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.messaging.event.TradeRejectedEvent;
import com.muscat.messaging.event.TradeSettledEvent;
import com.muscat.messaging.event.UserDeletedEvent;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.kafka.support.JacksonMapperUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 이벤트마다 발행 모양 그대로의 JSON(contracts/events)을 소비 쪽이 다 읽고, 발행 쪽이 같은 모양으로 쓰는지
@DisplayName("이벤트 JSON 계약")
class EventContractTest {

  // Kafka JSON 직렬화기(발행)와 같은 설정
  private static final ObjectMapper PRODUCER = JacksonMapperUtils.enhancedJsonMapper();

  static Stream<Class<?>> events() {
    return Stream.of(AccountDeletedEvent.class, AssetCreatedEvent.class, DividendPayoutEvent.class, DividendUpdatedEvent.class,
      EmailSendEvent.class, StockSplitEvent.class, TradeCompletedEvent.class, TradeRejectedEvent.class,
      TradeSettledEvent.class, UserDeletedEvent.class);
  }

  private static JsonNode fixture(Class<?> type) throws Exception {
    try (InputStream in = EventContractTest.class.getResourceAsStream("/contracts/events/" + type.getSimpleName() + ".json")) {
      assertThat(in).as("고정 파일 contracts/events/%s.json", type.getSimpleName()).isNotNull();
      return PRODUCER.readTree(in);
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("events")
  @DisplayName("소비 쪽은 고정 파일의 칸을 하나도 빠뜨리지 않고 읽는다")
  void consumerReadsEveryField(Class<?> type) throws Exception {
    Object event = EventJsonDeserializer.MAPPER.treeToValue(fixture(type), type);

    List<String> empty = new ArrayList<>();
    for (Class<?> c = type; c != Object.class; c = c.getSuperclass()) {
      for (Field field : c.getDeclaredFields()) {
        if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
          continue;
        }
        field.setAccessible(true);
        if (field.get(event) == null) {
          empty.add(field.getName());
        }
      }
    }
    assertThat(empty).as("읽은 뒤 비어 있는 칸").isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("events")
  @DisplayName("발행 쪽은 읽은 이벤트를 고정 파일과 같은 칸 이름 · 값 모양으로 쓴다")
  void producerWritesSameShape(Class<?> type) throws Exception {
    JsonNode expected = fixture(type);
    Object event = EventJsonDeserializer.MAPPER.treeToValue(expected, type);

    JsonNode written = PRODUCER.readTree(PRODUCER.writeValueAsString(event));
    assertThat(written.equals(expected)).as("쓴 JSON %s, 고정 파일 %s", written, expected).isTrue();
  }
}
