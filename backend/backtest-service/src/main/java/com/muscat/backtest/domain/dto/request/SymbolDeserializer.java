package com.muscat.backtest.domain.dto.request;

import java.util.Locale;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

// SymbolDeserializer: 요청 JSON 의 종목 코드를 앞뒤 공백을 지운 대문자로 읽음
public class SymbolDeserializer extends StdScalarDeserializer<String> {

  // 종목 코드 모양이 틀린 요청에 돌려주는 문구
  public static final String MESSAGE = "종목 코드는 영문 · 숫자 · 마침표 · 하이픈 · ^ 로 16자까지 넣어 주세요";

  public SymbolDeserializer() {
    super(String.class);
  }

  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    String text = StringDeserializer.instance.deserialize(parser, context);
    return text == null ? null : text.trim().toUpperCase(Locale.ROOT);
  }
}
