package com.muscat.backtest.config;

import java.math.BigDecimal;
import org.springframework.boot.jackson.JacksonComponent;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.NumberDeserializers;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

// JSON 의 BigDecimal 을 정수 16자리(시세 칸과 같음) · 소수 50자리까지만 읽음(1e100000 같은 지수 표기는 계산 · 응답이 그 자릿수로 커짐)
@JacksonComponent
public class BoundedNumberDeserializer extends StdScalarDeserializer<BigDecimal> {

  private static final int MAX_INTEGER_DIGITS = 16;
  private static final int MAX_DECIMAL_PLACES = 50;

  public BoundedNumberDeserializer() {
    super(BigDecimal.class);
  }

  @Override
  public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
    BigDecimal value = NumberDeserializers.BigDecimalDeserializer.instance.deserialize(parser, context);
    if (value != null && ((long) value.precision() - value.scale() > MAX_INTEGER_DIGITS || value.scale() > MAX_DECIMAL_PLACES)) {
      return context.reportInputMismatch(this, "정수 %d자리 · 소수 %d자리를 넘는 숫자", MAX_INTEGER_DIGITS, MAX_DECIMAL_PLACES);
    }
    return value;
  }
}
