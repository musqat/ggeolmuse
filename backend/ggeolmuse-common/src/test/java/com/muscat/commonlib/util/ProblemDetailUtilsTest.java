package com.muscat.commonlib.util;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

@DisplayName("오류 응답 본문")
class ProblemDetailUtilsTest {

  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  @Test
  @DisplayName("요청의 트레이스가 있으면 traceId 를 싣는다")
  void carriesTraceId() {
    SpanContext context = SpanContext.create(TRACE_ID, "00f067aa0ba902b7", TraceFlags.getSampled(), TraceState.getDefault());

    ProblemDetail problem;
    try (Scope ignored = Span.wrap(context).makeCurrent()) {
      problem = ProblemDetailUtils.createProblem(HttpStatus.NOT_FOUND, "없음", "NOT_FOUND", "/api/x");
    }

    assertThat(problem.getProperties()).containsEntry("traceId", TRACE_ID);
  }

  @Test
  @DisplayName("트레이스가 없으면 traceId 를 싣지 않는다")
  void noTraceWithoutSpan() {
    ProblemDetail problem = ProblemDetailUtils.createProblem(HttpStatus.NOT_FOUND, "없음", "NOT_FOUND", "/api/x");

    assertThat(problem.getProperties()).doesNotContainKey("traceId").containsKeys("errorCode", "timestamp");
  }
}
