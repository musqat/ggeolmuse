package com.muscat.marketdata.config;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration READ_TIMEOUT = Duration.ofSeconds(15);
  private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
    "(KHTML, like Gecko) Chrome/127.0 Safari/537.36";

  @Bean
  public RestClient restClient() {
    return restClientBuilder().build();
  }

  // 외부 API 호출의 연결 · 읽기 제한 시간
  public static SimpleClientHttpRequestFactory requestFactory() {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(CONNECT_TIMEOUT);
    factory.setReadTimeout(READ_TIMEOUT);
    return factory;
  }

  // 시세 · 환율 API 호출의 제한 시간과 모든 요청에 덮어쓰는 브라우저 헤더
  public static RestClient.Builder restClientBuilder() {
    return RestClient.builder()
      .requestFactory(requestFactory())
      .requestInterceptor((request, body, execution) -> {
        HttpHeaders headers = request.getHeaders();
        headers.set(HttpHeaders.USER_AGENT, USER_AGENT);
        headers.set(HttpHeaders.ACCEPT, "application/json, text/plain, */*");
        headers.set(HttpHeaders.ACCEPT_LANGUAGE, "en-US,en;q=0.9");
        headers.set(HttpHeaders.CONNECTION, "keep-alive");
        headers.set(HttpHeaders.ACCEPT_ENCODING, "identity");
        return execution.execute(request, body);
      });
  }
}
