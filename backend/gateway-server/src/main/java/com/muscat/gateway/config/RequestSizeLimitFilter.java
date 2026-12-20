package com.muscat.gateway.config;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 게이트웨이가 받는 요청 본문 크기 상한(인증 · 라우팅 전에 길이 머리나 모은 조각 본문으로 판정) */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestSizeLimitFilter implements WebFilter {

  static final long MAX_BYTES = 1024 * 1024;

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    HttpHeaders headers = exchange.getRequest().getHeaders();
    if (headers.getContentLength() > MAX_BYTES) {
      return reject(exchange);
    }
    if (headers.getContentLength() >= 0 || !headers.containsHeader(HttpHeaders.TRANSFER_ENCODING)) {
      return chain.filter(exchange);
    }
    return DataBufferUtils.join(exchange.getRequest().getBody(), (int) MAX_BYTES)
        .map(body -> withBody(exchange, body))
        .defaultIfEmpty(exchange)
        .onErrorResume(DataBufferLimitException.class, e -> reject(exchange).then(Mono.empty()))
        .flatMap(chain::filter);
  }

  private static Mono<Void> reject(ServerWebExchange exchange) {
    exchange.getResponse().setStatusCode(HttpStatus.CONTENT_TOO_LARGE);
    return exchange.getResponse().setComplete();
  }

  /** 모은 본문을 길이 머리와 함께 다시 넘기는 교환(조각 전송 머리는 뺌) */
  private static ServerWebExchange withBody(ServerWebExchange exchange, DataBuffer body) {
    ServerHttpRequest mutated = exchange.getRequest().mutate()
        .headers(h -> {
          h.remove(HttpHeaders.TRANSFER_ENCODING);
          h.setContentLength(body.readableByteCount());
        })
        .build();
    ServerHttpRequest request = new ServerHttpRequestDecorator(mutated) {
      @Override
      public Flux<DataBuffer> getBody() {
        return Flux.just(body);
      }
    };
    return exchange.mutate().request(request).build();
  }
}
