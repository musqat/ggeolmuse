package com.muscat.marketdata.datasource.yf.client;

import java.net.URI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

// NASDAQ Screener API 클라이언트
@Slf4j
@Component
@RequiredArgsConstructor
public class NasdaqScreenerClient {

  private static final String BASE_URL = "https://api.nasdaq.com/api/screener/stocks";

  private final RestClient restClient;

  public String getStocks(String exchange, String marketCap, int limit, int offset) {
    String url = buildUrl(exchange, marketCap, limit, offset);
    log.info("NASDAQ Screener API 호출: exchange={}, marketCap={}, limit={}, offset={}, url={}",
      exchange, marketCap, limit, offset, url);

    try {
      // 브라우저 Fetch 메타데이터 헤더 셋(하나라도 빠지면 응답 없이 시간 초과)
      String body = restClient.get().uri(URI.create(url))
        .header("Sec-Fetch-Site", "same-site")
        .header("Sec-Fetch-Mode", "cors")
        .header("Sec-Fetch-Dest", "empty")
        .retrieve().body(String.class);

      if (body == null || body.isEmpty()) {
        log.warn("NASDAQ Screener API 빈 응답: exchange={}", exchange);
        return "{}";
      }

      log.info("NASDAQ Screener API 응답 수신 성공: exchange={}, size={} bytes",
        exchange, body.length());
      return body;

    } catch (Exception e) {
      log.error("NASDAQ Screener API 호출 실패: exchange={}, error={}",
        exchange, e.getMessage(), e);
      return "{}";
    }
  }

  // 페이지를 돌며 전체 받기(marketCap: mega · large · mid · small · micro)
  public String getAllStocks(String exchange, String marketCap) {
    log.info("NASDAQ Screener 전체 종목 조회 시작: exchange={}", exchange);

    // 시총 필터 없이 전 종목(NASDAQ 은 marketcap 콤마 필터에 빈 결과)
    return getStocks(exchange, null, 10000, 0);
  }


  private String buildUrl(String exchange, String marketCap, int limit, int offset) {
    // download=true 는 marketcap 필터와 함께 쓰면 빈 결과라 tableonly 로 받음
    StringBuilder url = new StringBuilder(BASE_URL);
    url.append("?tableonly=true");
    url.append("&limit=").append(limit);
    url.append("&offset=").append(offset);

    if (exchange != null && !exchange.isEmpty()) {
      url.append("&exchange=").append(exchange.toUpperCase());
    }

    // 여러 값은 | 로 이음(쉼표면 0건, | 는 URI.create 가 거부해 %7C)
    if (marketCap != null && !marketCap.isEmpty()) {
      String normalized = marketCap.toLowerCase()
        .replace(",", "%7C")
        .replace("|", "%7C");
      url.append("&marketcap=").append(normalized);
    }

    return url.toString();
  }
}
