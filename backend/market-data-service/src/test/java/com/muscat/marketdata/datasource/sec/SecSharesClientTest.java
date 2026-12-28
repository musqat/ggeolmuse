package com.muscat.marketdata.datasource.sec;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.muscat.marketdata.datasource.sec.SecSharesClient.IssuerShares;
import com.muscat.marketdata.datasource.sec.SecSharesClient.SharesFact;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@DisplayName("SEC 주식 수 클라이언트")
class SecSharesClientTest {

  private static final String USER_AGENT = "ggeolmuse-test ops@example.com";
  private static final String TICKERS = "https://www.sec.gov/files/company_tickers.json";
  private static final String FRAME = "https://data.sec.gov/api/xbrl/frames/dei/EntityCommonStockSharesOutstanding/shares/";
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);

  private final RestClient.Builder builder = SecSharesClient.restClientBuilder(USER_AGENT);
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final SecSharesClient client = new SecSharesClient(builder.build(), new ObjectMapper(), USER_AGENT);

  // AAPL · 클래스가 둘인 GOOGL/GOOG · 공시가 없는 NOFACT
  private static final String TICKERS_JSON = """
    {"0":{"cik_str":320193,"ticker":"AAPL","title":"Apple Inc."},
     "1":{"cik_str":1652044,"ticker":"GOOGL","title":"Alphabet Inc."},
     "2":{"cik_str":1652044,"ticker":"GOOG","title":"Alphabet Inc."},
     "3":{"cik_str":9,"ticker":"nofact","title":"No Fact"}}
    """;

  private static String frame(String rows) {
    return "{\"taxonomy\":\"dei\",\"tag\":\"EntityCommonStockSharesOutstanding\",\"data\":[" + rows + "]}";
  }

  private static String row(long cik, String end, long val) {
    return "{\"cik\":" + cik + ",\"end\":\"" + end + "\",\"val\":" + val + "}";
  }

  @Test
  @DisplayName("오늘이 든 분기부터 앞 여섯 분기까지 순간 값 프레임 이름")
  void quarters() {
    assertThat(SecSharesClient.frames(TODAY))
      .containsExactly("CY2026Q4I", "CY2026Q3I", "CY2026Q2I", "CY2026Q1I", "CY2025Q4I", "CY2025Q3I", "CY2025Q2I");
    assertThat(SecSharesClient.frames(LocalDate.of(2026, 2, 1)))
      .containsExactly("CY2026Q1I", "CY2025Q4I", "CY2025Q3I", "CY2025Q2I", "CY2025Q1I", "CY2024Q4I", "CY2024Q3I");
  }

  @ParameterizedTest
  @ValueSource(strings = {"2027-01-04", "2027-04-30"})
  @DisplayName("연 1회 공시 회사가 새 공시를 내기 전 1월 ~ 4월에도 지난 공시의 12월 말 기준 분기가 프레임에 든다")
  void annualFilerBeforeNewReport(LocalDate today) {
    assertThat(SecSharesClient.frames(today)).contains("CY2025Q4I");
  }

  @Test
  @DisplayName("회사마다 기준일이 가장 늦은 주식 수 하나를 고른다")
  void latestPerCompany() {
    List<SharesFact> facts = List.of(
      new SharesFact(320193, LocalDate.of(2026, 7, 18), 14_900_000_000L),
      new SharesFact(320193, LocalDate.of(2026, 10, 17), 14_700_000_000L),
      new SharesFact(1652044, LocalDate.of(2026, 7, 20), 12_000_000_000L));

    assertThat(SecSharesClient.latestByCik(facts))
      .containsOnly(Map.entry(320193L, facts.get(1)), Map.entry(1652044L, facts.get(2)));
  }

  @Test
  @DisplayName("일곱 분기 프레임을 합쳐 티커마다 가장 최근 주식 수를 돌려주고, 연 1회 공시 회사도 찾는다")
  void sharesByTicker() {
    server.expect(requestTo(TICKERS))
      .andExpect(header(HttpHeaders.USER_AGENT, USER_AGENT))
      .andRespond(withSuccess(TICKERS_JSON, MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2026Q4I.json"))
      .andExpect(header(HttpHeaders.USER_AGENT, USER_AGENT))
      .andRespond(withSuccess(frame(row(320193, "2026-10-17", 14_700_000_000L)), MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2026Q3I.json"))
      .andRespond(withSuccess(frame(row(320193, "2026-07-18", 14_900_000_000L) + ","
        + row(1652044, "2026-07-20", 12_000_000_000L)), MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2026Q2I.json")).andRespond(withSuccess(frame(""), MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2026Q1I.json")).andRespond(withSuccess(frame(""), MediaType.APPLICATION_JSON));
    // 연 1회 공시라 1년 전 분기에만 있는 회사
    server.expect(requestTo(FRAME + "CY2025Q4I.json"))
      .andRespond(withSuccess(frame(row(9, "2025-12-31", 500_000_000L)), MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2025Q3I.json")).andRespond(withSuccess(frame(""), MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2025Q2I.json")).andRespond(withSuccess(frame(""), MediaType.APPLICATION_JSON));

    assertThat(client.sharesByTicker(TODAY)).containsOnly(
      Map.entry("AAPL", new IssuerShares(320193, "AAPL", 14_700_000_000L, LocalDate.of(2026, 10, 17))),
      Map.entry("GOOGL", new IssuerShares(1652044, "GOOG", 12_000_000_000L, LocalDate.of(2026, 7, 20))),
      Map.entry("GOOG", new IssuerShares(1652044, "GOOG", 12_000_000_000L, LocalDate.of(2026, 7, 20))),
      Map.entry("NOFACT", new IssuerShares(9, "NOFACT", 500_000_000L, LocalDate.of(2025, 12, 31))));
    server.verify();
  }

  @Test
  @DisplayName("값이 없는 분기 프레임(404)은 건너뛰고, 주식 수가 없는 회사의 티커는 0 으로 돌려준다")
  void missingFrame() {
    server.expect(requestTo(TICKERS)).andRespond(withSuccess(TICKERS_JSON, MediaType.APPLICATION_JSON));
    server.expect(requestTo(FRAME + "CY2026Q4I.json")).andRespond(withResourceNotFound());
    server.expect(requestTo(FRAME + "CY2026Q3I.json"))
      .andRespond(withSuccess(frame(row(320193, "2026-07-18", 14_900_000_000L)), MediaType.APPLICATION_JSON));
    for (String older : List.of("CY2026Q2I", "CY2026Q1I", "CY2025Q4I", "CY2025Q3I", "CY2025Q2I")) {
      server.expect(requestTo(FRAME + older + ".json")).andRespond(withResourceNotFound());
    }

    assertThat(client.sharesByTicker(TODAY)).containsOnly(
      Map.entry("AAPL", new IssuerShares(320193, "AAPL", 14_900_000_000L, LocalDate.of(2026, 7, 18))),
      Map.entry("GOOGL", new IssuerShares(1652044, "GOOG", 0, null)),
      Map.entry("GOOG", new IssuerShares(1652044, "GOOG", 0, null)),
      Map.entry("NOFACT", new IssuerShares(9, "NOFACT", 0, null)));
    server.verify();
  }

  @Test
  @DisplayName("연락처가 든 User-Agent 설정이 없으면 SEC 를 부르지 않고 빈 결과")
  void noUserAgent() {
    RestClient.Builder blankBuilder = SecSharesClient.restClientBuilder("");
    MockRestServiceServer blankServer = MockRestServiceServer.bindTo(blankBuilder).build();
    blankServer.expect(never(), requestTo(TICKERS));

    assertThat(new SecSharesClient(blankBuilder.build(), new ObjectMapper(), " ").sharesByTicker(TODAY)).isEmpty();
    blankServer.verify();
  }
}
