package com.muscat.commonlib.logging;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.slf4j.Marker;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
@Slf4j
public class StructuredLogger {

  private final ObjectMapper objectMapper;

  public void logStructured(@Nullable Marker marker, String action, Map<String, Object> data) {
    // 공통 정보 추가
    Map<String, Object> enrichedData = new HashMap<>(data);
    enrichedData.putIfAbsent("timestamp", LocalDateTime.now());
    enrichedData.putIfAbsent("action", action);

    try {
      String jsonLog = objectMapper.writeValueAsString(enrichedData);
      log.info(marker, "STRUCTURED_EVENT action={} data={}", action, jsonLog);
    } catch (JacksonException e) {
      log.error("구조화 로그 생성 실패: action={}", action, e);
      log.info(marker, "STRUCTURED_EVENT action={} data={}", action, enrichedData.toString());
    }
  }

  public void logStructured(String action, Map<String, Object> data) {
    logStructured(null, action, data);
  }
}
