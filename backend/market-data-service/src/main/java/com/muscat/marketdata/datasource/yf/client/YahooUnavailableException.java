package com.muscat.marketdata.datasource.yf.client;

import org.springframework.web.client.RestClientException;

// 야후 차트를 받지 못한 것(404 밖의 HTTP 오류 · 연결 실패 · 빈 본문 · JSON 아닌 본문 · 풀 수 없는 gzip)
public class YahooUnavailableException extends RestClientException {

  public YahooUnavailableException(String symbol) {
    super("Yahoo Finance 차트를 받지 못함: " + symbol);
  }

  public YahooUnavailableException(String symbol, Throwable cause) {
    super("Yahoo Finance 차트를 받지 못함: " + symbol, cause);
  }
}
