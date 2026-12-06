package com.muscat.marketdata.datasource.yf.client;

import com.muscat.marketdata.domain.service.support.CollectionStats;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.zip.GZIPInputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class YahooFinanceClient {

  @Value("${yahoo.finance.base-url:https://query1.finance.yahoo.com}")
  private String baseUrl;
  @Value("${yahoo.finance.user-agent:Mozilla/5.0 (Market Data Service)}")
  private String userAgent;
  private static final String CHART_BASE_PATH = "/v8/finance/chart/";
  private static final String QUERY_PARAMS = "?interval=1d&events=div,splits&includeAdjustedClose=true";
  private static final ZoneId MARKET_TIMEZONE = ZoneId.of("America/New_York");
  private static final byte GZIP_MAGIC_BYTE_1 = (byte) 0x1F;
  private static final byte GZIP_MAGIC_BYTE_2 = (byte) 0x8B;
  private static final int MAX_PREVIEW_LENGTH = 200;
  private static final Duration REUSE_WINDOW = Duration.ofMinutes(1);

  private final RestTemplate restTemplate;
  private final CollectionStats collectionStats;
  // 같은 스레드가 같은 차트를 곧바로 다시 부르면(캔들 뒤 배당) 받은 응답 · 404 를 다시 씀
  private final ThreadLocal<LastChart> lastChart = new ThreadLocal<>();
  private Clock clock = Clock.systemUTC();

  private record LastChart(String url, String content, Instant fetchedAt) {
  }

  // ===== Public API =====
  // 404 는 빈 문자열, 그 밖에 받지 못한 것은 YahooUnavailableException(실패는 다시 쓰지 않음)
  public String getDailyChartRaw(String symbol, LocalDate fromDate, LocalDate toDate) {
    String url = buildChartUrl(symbol, fromDate, toDate);
    Instant now = clock.instant();
    LastChart last = lastChart.get();
    if (last != null && last.url().equals(url) && now.isBefore(last.fetchedAt().plus(REUSE_WINDOW))) {
      return last.content();
    }
    lastChart.remove();
    String content = fetchChart(symbol, url);
    lastChart.set(new LastChart(url, content, now));
    return content;
  }

  private String fetchChart(String symbol, String url) {
    log.debug("Yahoo Finance 차트 API 호출: symbol={}, url={}", symbol, url);
    ResponseEntity<byte[]> response;
    try {
      RequestEntity<Void> request = RequestEntity.get(URI.create(url)).headers(createHeaders()).build();
      response = restTemplate.exchange(request, byte[].class);
    } catch (HttpStatusCodeException e) {
      return handleStatusError(symbol, e);
    } catch (ResourceAccessException e) {
      // 연결 실패와 타임아웃(스택이 매번 같은 RestTemplate 프레임이라 메시지만)
      collectionStats.recordRequestUnreachable();
      log.warn("Yahoo Finance 차트 연결 실패: symbol={}, error={}", symbol, e.getMessage());
      throw new YahooUnavailableException(symbol, e);
    } catch (RuntimeException e) {
      log.error("Yahoo Finance 차트 API 호출 실패: symbol={}", symbol, e);
      throw new YahooUnavailableException(symbol, e);
    }

    byte[] body = response.getBody();
    if (body == null || body.length == 0) {
      log.warn("Yahoo Finance 빈 응답: symbol={}", symbol);
      throw new YahooUnavailableException(symbol);
    }
    String content;
    try {
      content = extractContent(response, body);
    } catch (IOException e) {
      log.error("응답 본문 디코딩 실패: symbol={}", symbol, e);
      throw new YahooUnavailableException(symbol, e);
    }
    requireJson(symbol, content);
    return content;
  }

  // 404 는 상장폐지 · 티커 변경이라 빈 문자열(비활성으로 돌릴 종목 이름을 INFO 로), 그 밖의 상태는 실패
  private String handleStatusError(String symbol, HttpStatusCodeException e) {
    if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
      collectionStats.recordRequestNotFound();
      log.info("Yahoo Finance 차트 404: symbol={}", symbol);
      return "";
    }
    collectionStats.recordRequestHttpError();
    log.warn("Yahoo Finance 차트 {}: symbol={}", e.getStatusCode().value(), symbol);
    throw new YahooUnavailableException(symbol, e);
  }

  // ===== 내부 메서드 =====
  // 심볼은 주소 경로용으로 인코딩(^ → %5E, . · - 는 그대로)
  private String buildChartUrl(String symbol, LocalDate fromDate, LocalDate toDate) {
    long startEpoch = fromDate.atStartOfDay(MARKET_TIMEZONE).toEpochSecond();
    long endEpoch = toDate.plusDays(1).atStartOfDay(MARKET_TIMEZONE).minusSeconds(1)
      .toEpochSecond();
    return baseUrl + CHART_BASE_PATH + UriUtils.encodePathSegment(symbol, StandardCharsets.UTF_8) + QUERY_PARAMS +
      "&period1=" + startEpoch +
      "&period2=" + endEpoch;
  }

  private HttpHeaders createHeaders() {
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
    headers.set(HttpHeaders.USER_AGENT, userAgent);
    return headers;
  }

  private String extractContent(ResponseEntity<byte[]> response, byte[] responseBody)
    throws IOException {
    String contentEncoding = response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING);
    if (isGzipContent(contentEncoding, responseBody)) {
      return decompressGzip(responseBody);
    } else {
      return new String(responseBody, StandardCharsets.UTF_8);
    }
  }

  private boolean isGzipContent(String contentEncoding, byte[] data) {
    return (contentEncoding != null && contentEncoding.equalsIgnoreCase("gzip")) ||
      (data.length > 2 && data[0] == GZIP_MAGIC_BYTE_1 && data[1] == GZIP_MAGIC_BYTE_2);
  }

  private String decompressGzip(byte[] gzipData) throws IOException {
    try (GZIPInputStream gzipStream = new GZIPInputStream(new ByteArrayInputStream(gzipData));
         InputStreamReader reader = new InputStreamReader(gzipStream, StandardCharsets.UTF_8);
         BufferedReader bufferedReader = new BufferedReader(reader)) {
      StringBuilder result = new StringBuilder();
      String line;
      while ((line = bufferedReader.readLine()) != null) {
        result.append(line);
      }
      return result.toString();
    }
  }

  // 차단 화면 같은 JSON 아닌 본문은 실패(앞부분만 로그에)
  private void requireJson(String symbol, String content) {
    if (looksLikeJson(content)) {
      return;
    }
    String trimmed = content.stripLeading();
    String preview = trimmed.length() > MAX_PREVIEW_LENGTH ?
      trimmed.substring(0, MAX_PREVIEW_LENGTH) + "..." : trimmed;
    log.warn("Yahoo Finance JSON 아님 응답: symbol={}, body={}", symbol, preview);
    throw new YahooUnavailableException(symbol);
  }

  private static boolean looksLikeJson(String content) {
    String trimmed = content.stripLeading();
    return trimmed.startsWith("{") || trimmed.startsWith("[");
  }
}
