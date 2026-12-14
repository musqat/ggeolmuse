package com.muscat.gateway.config;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** 게이트웨이가 받는 요청 본문 크기 상한(인증 · 라우팅 전에 본문 길이 머리로 판정) */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestSizeLimitFilter implements WebFilter {

  static final long MAX_BYTES = 1024 * 1024;

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    if (exchange.getRequest().getHeaders().getContentLength() > MAX_BYTES) {
      exchange.getResponse().setStatusCode(HttpStatus.CONTENT_TOO_LARGE);
      return exchange.getResponse().setComplete();
    }
    return chain.filter(exchange);
  }
}
