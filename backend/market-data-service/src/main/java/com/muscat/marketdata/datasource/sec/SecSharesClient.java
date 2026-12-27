package com.muscat.marketdata.datasource.sec;

import com.muscat.marketdata.config.HttpClientConfig;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// SEC EDGAR 공시의 보통주 발행 주식 수를 티커별로 받는 클라이언트
@Slf4j
@Component
@ConditionalOnProperty(name = "marketdata.provider", havingValue = "yahoo")
public class SecSharesClient {

  private static final String TICKERS_URL = "https://www.sec.gov/files/company_tickers.json";
  private static final String FRAME_URL =
    "https://data.sec.gov/api/xbrl/frames/dei/EntityCommonStockSharesOutstanding/shares/%s.json";
  // 이번 분기 + 앞 네 분기(20-F 같은 연 1회 공시가 한 번은 걸림)
  private static final int FRAME_COUNT = 5;

  private final RestClient restClient;
  private final ObjectMapper objectMapper;
  private final String userAgent;

  // 공시 한 건의 주식 수(end 는 표지에 적힌 기준일)
  public record SharesFact(long cik, LocalDate end, long val) {
  }

  // 티커의 발행사와 그 발행사의 대표 티커 · 보통주 수 · 그 기준일(공시에 회사 전체 주식 수가 없으면 0 · null)
  public record IssuerShares(long cik, String primary, long count, @Nullable LocalDate asOf) {
  }

  @Autowired
  public SecSharesClient(ObjectMapper objectMapper, @Value("${marketdata.sec.user-agent:}") String userAgent) {
    this(restClientBuilder(userAgent).build(), objectMapper, userAgent);
  }

  SecSharesClient(RestClient restClient, ObjectMapper objectMapper, String userAgent) {
    this.restClient = restClient;
    this.objectMapper = objectMapper;
    this.userAgent = userAgent;
  }

  // 연락처가 든 User-Agent(SEC 자동 접근 규칙, 브라우저 헤더를 덮어쓰는 공용 클라이언트와 따로)
  public static RestClient.Builder restClientBuilder(String userAgent) {
    return RestClient.builder()
      .requestFactory(HttpClientConfig.requestFactory())
      .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
      .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
  }

  // 오늘이 든 분기부터 앞 네 분기까지 순간 값 프레임(연 1회 공시 회사까지, CY2026Q4I ~ CY2025Q4I)
  static List<String> frames(LocalDate today) {
    int current = today.getYear() * 4 + (today.getMonthValue() - 1) / 3;
    List<String> frames = new ArrayList<>();
    for (int back = 0; back < FRAME_COUNT; back++) {
      int quarter = current - back;
      frames.add(String.format(Locale.ROOT, "CY%dQ%dI", quarter / 4, quarter % 4 + 1));
    }
    return frames;
  }

  // 회사(CIK)마다 기준일이 가장 늦은 공시
  static Map<Long, SharesFact> latestByCik(List<SharesFact> facts) {
    Map<Long, SharesFact> latest = new HashMap<>();
    for (SharesFact fact : facts) {
      latest.merge(fact.cik(), fact, (kept, next) -> next.end().isAfter(kept.end()) ? next : kept);
    }
    return latest;
  }

  // 티커(대문자)별 발행사 주식 수, CIK 가 같은 티커는 같은 값
  public Map<String, IssuerShares> sharesByTicker(LocalDate today) {
    if (userAgent == null || userAgent.isBlank()) {
      log.error("[SEC] marketdata.sec.user-agent 설정 없음, 주식 수 조회 생략");
      return Map.of();
    }

    Map<Long, List<String>> tickers = fetchTickers();
    List<SharesFact> facts = new ArrayList<>();
    for (String frame : frames(today)) {
      facts.addAll(fetchFrame(frame));
    }
    Map<Long, SharesFact> shares = latestByCik(facts);

    Map<String, IssuerShares> byTicker = new HashMap<>();
    tickers.forEach((cik, symbols) -> {
      SharesFact fact = shares.get(cik);
      String primary = CommonStockRule.primary(symbols);
      IssuerShares issuer = fact == null
        ? new IssuerShares(cik, primary, 0, null)
        : new IssuerShares(cik, primary, fact.val(), fact.end());
      symbols.forEach(symbol -> byTicker.put(symbol, issuer));
    });
    log.info("[SEC] 주식 수 수집: 회사 {}개, 티커 {}개", shares.size(), byTicker.size());
    return byTicker;
  }

  private Map<Long, List<String>> fetchTickers() {
    JsonNode root = objectMapper.readTree(restClient.get().uri(TICKERS_URL).retrieve().body(String.class));
    Map<Long, List<String>> tickers = new HashMap<>();
    for (JsonNode row : root) {
      String ticker = row.path("ticker").asText().toUpperCase(Locale.ROOT);
      if (!ticker.isEmpty()) {
        tickers.computeIfAbsent(row.path("cik_str").asLong(), cik -> new ArrayList<>()).add(ticker);
      }
    }
    return tickers;
  }

  // 아직 공시가 없는 분기는 404
  private List<SharesFact> fetchFrame(String frame) {
    String body;
    try {
      body = restClient.get().uri(String.format(Locale.ROOT, FRAME_URL, frame)).retrieve().body(String.class);
    } catch (HttpClientErrorException.NotFound e) {
      log.info("[SEC] 프레임 없음: {}", frame);
      return List.of();
    }

    List<SharesFact> facts = new ArrayList<>();
    for (JsonNode row : objectMapper.readTree(body).path("data")) {
      facts.add(new SharesFact(row.path("cik").asLong(), LocalDate.parse(row.path("end").asText()),
        row.path("val").asLong()));
    }
    return facts;
  }
}
