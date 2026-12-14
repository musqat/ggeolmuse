package com.muscat.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

class RequestSizeLimitFilterTest {

  private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter();
  private final AtomicBoolean passed = new AtomicBoolean();
  private final WebFilterChain chain = exchange -> {
    passed.set(true);
    return Mono.empty();
  };

  private MockServerWebExchange post(long contentLength) {
    return MockServerWebExchange.from(MockServerHttpRequest.post("/api/analysis/strategy").contentLength(contentLength));
  }

  @Test
  @DisplayName("본문이 1MB 를 넘으면 413 으로 끊고 뒤로 넘기지 않는다")
  void overLimit_PayloadTooLarge() {
    MockServerWebExchange exchange = post(RequestSizeLimitFilter.MAX_BYTES + 1);

    filter.filter(exchange, chain).block();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(passed).isFalse();
  }

  @Test
  @DisplayName("본문이 1MB 이하이면 그대로 넘긴다")
  void atLimit_Passes() {
    MockServerWebExchange exchange = post(RequestSizeLimitFilter.MAX_BYTES);

    filter.filter(exchange, chain).block();

    assertThat(passed).isTrue();
    assertThat(exchange.getResponse().getStatusCode()).isNull();
  }

  @Test
  @DisplayName("본문 길이 머리가 없는 요청(GET)은 그대로 넘긴다")
  void withoutContentLength_Passes() {
    MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/market/stocks"));

    filter.filter(exchange, chain).block();

    assertThat(passed).isTrue();
  }
}
