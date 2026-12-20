package com.muscat.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class RequestSizeLimitFilterTest {

  private static final int CHUNK = 64 * 1024;

  private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter();
  private final AtomicBoolean passed = new AtomicBoolean();
  private final WebFilterChain chain = exchange -> {
    passed.set(true);
    return Mono.empty();
  };

  private final AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
  private final WebFilterChain capture = exchange -> {
    forwarded.set(exchange);
    return Mono.empty();
  };

  private MockServerWebExchange post(long contentLength) {
    return MockServerWebExchange.from(MockServerHttpRequest.post("/api/analysis/strategy").contentLength(contentLength));
  }

  /** 길이 머리 없이 조각으로 보내는 본문(한 조각 64KB) */
  private MockServerWebExchange chunked(long size) {
    Flux<DataBuffer> body = Flux.range(0, (int) ((size + CHUNK - 1) / CHUNK))
        .map(i -> DefaultDataBufferFactory.sharedInstance.wrap(new byte[(int) Math.min(CHUNK, size - (long) i * CHUNK)]));
    return MockServerWebExchange.from(MockServerHttpRequest.post("/api/analysis/strategy")
        .header(HttpHeaders.TRANSFER_ENCODING, "chunked").body(body));
  }

  @Test
  @DisplayName("길이 머리 없는 조각 본문이 1MB 를 넘으면 413 으로 끊고 뒤로 넘기지 않는다")
  void chunkedOverLimit_PayloadTooLarge() {
    MockServerWebExchange exchange = chunked(RequestSizeLimitFilter.MAX_BYTES + 1);

    filter.filter(exchange, chain).block();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(passed).isFalse();
  }

  @Test
  @DisplayName("길이 머리 없는 조각 본문이 1MB 이하이면 길이 머리를 붙여 본문 그대로 넘긴다")
  void chunkedAtLimit_PassesWholeBody() {
    MockServerWebExchange exchange = chunked(RequestSizeLimitFilter.MAX_BYTES);

    filter.filter(exchange, capture).block();

    assertThat(exchange.getResponse().getStatusCode()).isNull();
    HttpHeaders headers = forwarded.get().getRequest().getHeaders();
    assertThat(headers.getContentLength()).isEqualTo(RequestSizeLimitFilter.MAX_BYTES);
    assertThat(headers.containsHeader(HttpHeaders.TRANSFER_ENCODING)).isFalse();
    Long bytes = forwarded.get().getRequest().getBody().map(DataBuffer::readableByteCount).reduce(0L, Long::sum).block();
    assertThat(bytes).isEqualTo(RequestSizeLimitFilter.MAX_BYTES);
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
