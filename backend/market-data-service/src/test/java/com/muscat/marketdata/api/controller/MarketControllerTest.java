package com.muscat.marketdata.api.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.marketdata.common.enums.StockSort;
import com.muscat.marketdata.common.exception.GlobalExceptionHandler;
import com.muscat.marketdata.config.security.SecurityConfig;
import com.muscat.marketdata.domain.dto.OHLCPriceDto;
import com.muscat.marketdata.domain.dto.StockPriceDto;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.service.AssetService;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.FxRateService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// 띄울 클래스를 직접 고름(MarketDataApplication 의 @ComponentScan 이 슬라이스 필터를 덮어씀, 보안은 실제 설정)
@WebMvcTest(MarketController.class)
@ContextConfiguration(classes = {MarketController.class, GlobalExceptionHandler.class, SecurityConfig.class})
@ActiveProfiles("test")
@DisplayName("MarketController 공개 시세 API")
class MarketControllerTest {

  private static final String BASE = "/api/market";

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private CandleService candleService;

  @MockitoBean
  private AssetService assetService;

  @MockitoBean
  private FxRateService fxRateService;

  // 공개 경로라 디코더 호출 없음(실제 Keycloak 에 붙지 않게 막아 둠)
  @MockitoBean
  private JwtDecoder jwtDecoder;

  private static OHLCPriceDto candle(String symbol, String close) {
    return OHLCPriceDto.builder().symbol(symbol).date(LocalDate.of(2024, 3, 4)).closePrice(new BigDecimal(close))
      .available(true).build();
  }

  private static StockPriceDto price(String symbol, String current) {
    return StockPriceDto.builder().symbol(symbol).currentPrice(new BigDecimal(current)).available(true).build();
  }

  private static FxRate fx(LocalDate date, String rate) {
    return FxRate.builder().date(date).rate(new BigDecimal(rate)).build();
  }

  @Test
  @DisplayName("날짜 시세는 토큰 없이 종목과 날짜를 넘겨 받는다")
  void ohlcByDate() throws Exception {
    given(candleService.getOHLCPrice("AAPL", LocalDate.of(2024, 3, 4))).willReturn(candle("AAPL", "175.1"));

    mockMvc.perform(get(BASE + "/ohlc/AAPL").param("date", "2024-03-04"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.closePrice").value(175.1));
  }

  @Test
  @DisplayName("날짜를 빼면 400 이고 서비스까지 가지 않는다")
  void ohlcMissingDate() throws Exception {
    mockMvc.perform(get(BASE + "/ohlc/AAPL"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.parameterName").value("date"));

    verify(candleService, never()).getOHLCPrice(anyString(), any());
  }

  @Test
  @DisplayName("종목 코드가 대문자 형식이 아니면 400 이고 서비스까지 가지 않는다")
  void invalidSymbol() throws Exception {
    mockMvc.perform(get(BASE + "/price/aapl"))
      .andExpect(status().isBadRequest());

    verify(candleService, never()).getCurrentPrice(anyString());
  }

  @Test
  @DisplayName("점 · 하이픈 · ^ 이 든 종목도 받는다(BRK-B · BRK.B · ^GSPC)")
  void symbolsWithDotHyphenCaret() throws Exception {
    for (String symbol : List.of("BRK-B", "BRK.B", "^GSPC")) {
      given(candleService.getCurrentPrice(symbol)).willReturn(price(symbol, "500"));

      mockMvc.perform(get(BASE + "/price/{symbol}", symbol))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.currentPrice").value(500));
    }
    given(candleService.getOHLCPrice("BRK-B", LocalDate.of(2024, 3, 4))).willReturn(candle("BRK-B", "410"));
    mockMvc.perform(get(BASE + "/ohlc/{symbol}", "BRK-B").param("date", "2024-03-04"))
      .andExpect(status().isOk());
  }

  @Test
  @DisplayName("여러 종목 현재가는 한 번에 50개까지만 받는다")
  void currentPricesLimit() throws Exception {
    String[] symbols = java.util.stream.IntStream.range(0, 51).mapToObj(i -> "S" + i).toArray(String[]::new);

    mockMvc.perform(get(BASE + "/prices").param("symbols", symbols))
      .andExpect(status().isBadRequest());

    verify(candleService, never()).getCurrentPrices(anyList());
  }

  @Test
  @DisplayName("현재가는 종목을 넘겨 받는다")
  void currentPrice() throws Exception {
    given(candleService.getCurrentPrice("AAPL")).willReturn(price("AAPL", "230"));

    mockMvc.perform(get(BASE + "/price/AAPL"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.currentPrice").value(230));
  }

  @Test
  @DisplayName("여러 종목 현재가는 서비스가 돌려준 종목만 싣는다")
  void currentPrices() throws Exception {
    given(candleService.getCurrentPrices(List.of("aapl", "NOPE"))).willReturn(Map.of("AAPL", price("AAPL", "230")));

    mockMvc.perform(get(BASE + "/prices").param("symbols", "aapl", "NOPE"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.AAPL.currentPrice").value(230))
      .andExpect(jsonPath("$.NOPE").doesNotExist());
  }

  @Test
  @DisplayName("활성 종목은 종목 코드만 담아 돌려준다")
  void activeSymbols() throws Exception {
    given(assetService.getActiveSymbols()).willReturn(List.of("AAPL", "MSFT"));

    mockMvc.perform(get(BASE + "/symbols"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[1].symbol").value("MSFT"));
  }

  @Test
  @DisplayName("이름 검색은 토큰 없이 종목 코드와 회사 이름")
  void searchSymbols() throws Exception {
    given(assetService.searchListedSymbols("apple", 20))
      .willReturn(List.of(Asset.builder().symbol("AAPL").name("Apple Inc").build()));

    mockMvc.perform(get(BASE + "/symbols/search").param("q", "apple"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].symbol").value("AAPL"))
      .andExpect(jsonPath("$[0].name").value("Apple Inc"));
  }

  @Test
  @DisplayName("이름 검색의 빈 검색어 · 20개 넘는 개수 · 50자 넘는 검색어는 400")
  void searchSymbolsRejected() throws Exception {
    mockMvc.perform(get(BASE + "/symbols/search").param("q", " "))
      .andExpect(status().isBadRequest());
    mockMvc.perform(get(BASE + "/symbols/search").param("q", "a").param("limit", "21"))
      .andExpect(status().isBadRequest());
    mockMvc.perform(get(BASE + "/symbols/search").param("q", "a".repeat(51)))
      .andExpect(status().isBadRequest());

    verifyNoInteractions(assetService);
  }

  @Test
  @DisplayName("종목 목록은 기본이 첫 페이지 50건 · 시총 내림차순 · 유형 전체")
  void stocksDefaults() throws Exception {
    given(candleService.getAllStocksWithPrices(any(), eq("desc"), eq(null), eq(StockSort.MARKET_CAP))).willReturn(new PageImpl<>(List.of(price("AAPL", "230"))));

    mockMvc.perform(get(BASE + "/stocks"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.content[0].symbol").value("AAPL"));

    verify(candleService).getAllStocksWithPrices(PageRequest.of(0, 50), "desc", null, StockSort.MARKET_CAP);
  }

  @Test
  @DisplayName("종목 목록은 페이지 · 정렬 방향 · 유형 · 정렬 기준을 그대로 넘긴다")
  void stocksWithParams() throws Exception {
    given(candleService.getAllStocksWithPrices(any(), anyString(), anyString(), any())).willReturn(new PageImpl<>(List.of()));

    mockMvc.perform(get(BASE + "/stocks").param("page", "2").param("size", "10").param("direction", "asc").param("assetType", "ETF")
        .param("sort", "dividendYield"))
      .andExpect(status().isOk());

    verify(candleService).getAllStocksWithPrices(PageRequest.of(2, 10), "asc", "ETF", StockSort.DIVIDEND_YIELD);
  }

  @Test
  @DisplayName("종목 목록의 정렬 기준이 시가총액 · 배당수익률이 아니면 400 이고 서비스를 부르지 않는다")
  void stocksUnknownSort() throws Exception {
    mockMvc.perform(get(BASE + "/stocks").param("sort", "price"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.detail").value("유효하지 않은 정렬 기준입니다"));

    verify(candleService, never()).getAllStocksWithPrices(any(), any(), any(), any());
  }

  @Test
  @DisplayName("종목 목록의 페이지 번호가 음수이거나 크기가 1~200 밖이면 400 이고 서비스를 부르지 않는다")
  void stocksPageBounds() throws Exception {
    mockMvc.perform(get(BASE + "/stocks").param("page", "-1")).andExpect(status().isBadRequest());
    mockMvc.perform(get(BASE + "/stocks").param("size", "0")).andExpect(status().isBadRequest());
    mockMvc.perform(get(BASE + "/stocks").param("size", "201")).andExpect(status().isBadRequest());

    verify(candleService, never()).getAllStocksWithPrices(any(), any(), any(), any());
  }

  @Test
  @DisplayName("한 종목 기간 시세는 토큰 없이 종목과 기간을 넘긴다")
  void range() throws Exception {
    LocalDate start = LocalDate.of(2024, 1, 1);
    LocalDate end = LocalDate.of(2024, 3, 31);
    given(candleService.getOHLCPriceRange("AAPL", start, end)).willReturn(List.of(candle("AAPL", "175.1")));

    mockMvc.perform(get(BASE + "/ohlc/AAPL/range").param("startDate", "2024-01-01").param("endDate", "2024-03-31"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].symbol").value("AAPL"))
      .andExpect(jsonPath("$[0].closePrice").value(175.1));
  }

  @Test
  @DisplayName("한 종목 기간 시세의 시작일이 종료일보다 늦으면 400 이고 서비스를 부르지 않는다")
  void rangeStartAfterEnd() throws Exception {
    mockMvc.perform(get(BASE + "/ohlc/AAPL/range").param("startDate", "2024-03-31").param("endDate", "2024-01-01"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.detail").value("유효하지 않은 날짜 범위입니다"));

    verify(candleService, never()).getOHLCPriceRange(any(), any(), any());
  }

  @Test
  @DisplayName("한 종목 기간 시세는 일수가 4만을 넘으면 400 이고 서비스를 부르지 않는다(100년은 받음)")
  void rangeTooLarge() throws Exception {
    given(candleService.getOHLCPriceRange(any(), any(), any())).willReturn(List.of());

    mockMvc.perform(get(BASE + "/ohlc/AAPL/range").param("startDate", "1900-01-01").param("endDate", "2100-01-01"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.errorCode").value("OHLC_RANGE_TOO_LARGE"));
    verify(candleService, never()).getOHLCPriceRange(any(), any(), any());

    mockMvc.perform(get(BASE + "/ohlc/AAPL/range").param("startDate", "2000-01-01").param("endDate", "2100-01-01"))
      .andExpect(status().isOk());
  }

  @Test
  @DisplayName("여러 종목 기간 시세는 종목과 기간을 넘긴다")
  void multiple() throws Exception {
    LocalDate start = LocalDate.of(2024, 1, 1);
    LocalDate end = LocalDate.of(2024, 3, 31);
    given(candleService.getMultipleOHLCPrices(List.of("AAPL", "MSFT"), start, end)).willReturn(List.of(candle("MSFT", "400")));

    mockMvc.perform(get(BASE + "/ohlc/multiple").param("symbols", "AAPL", "MSFT").param("startDate", "2024-01-01").param("endDate", "2024-03-31"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].symbol").value("MSFT"));
  }

  @Test
  @DisplayName("여러 종목 기간 시세의 시작일이 종료일보다 늦으면 400 이고 서비스를 부르지 않는다")
  void multipleStartAfterEnd() throws Exception {
    mockMvc.perform(get(BASE + "/ohlc/multiple").param("symbols", "AAPL").param("startDate", "2024-03-31").param("endDate", "2024-01-01"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.detail").value("유효하지 않은 날짜 범위입니다"));

    verify(candleService, never()).getMultipleOHLCPrices(any(), any(), any());
  }

  @Test
  @DisplayName("여러 종목 기간 시세는 종목 수 × 일수가 4만을 넘으면 400 이고 서비스를 부르지 않는다(한 종목 100년은 받음)")
  void multipleTooLarge() throws Exception {
    String[] fifty = java.util.stream.IntStream.range(0, 50).mapToObj(i -> "S" + i).toArray(String[]::new);
    given(candleService.getMultipleOHLCPrices(any(), any(), any())).willReturn(List.of());

    mockMvc.perform(get(BASE + "/ohlc/multiple").param("symbols", fifty).param("startDate", "2024-01-01").param("endDate", "2026-12-31"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.errorCode").value("OHLC_RANGE_TOO_LARGE"));
    verify(candleService, never()).getMultipleOHLCPrices(any(), any(), any());

    mockMvc.perform(get(BASE + "/ohlc/multiple").param("symbols", "AAPL").param("startDate", "2000-01-01").param("endDate", "2100-01-01"))
      .andExpect(status().isOk());
  }

  @Test
  @DisplayName("여러 종목 기간 시세의 시작일과 종료일이 같으면 그 하루를 조회한다")
  void multipleSingleDay() throws Exception {
    LocalDate day = LocalDate.of(2024, 3, 4);
    given(candleService.getMultipleOHLCPrices(List.of("AAPL"), day, day)).willReturn(List.of(candle("AAPL", "175.1")));

    mockMvc.perform(get(BASE + "/ohlc/multiple").param("symbols", "AAPL").param("startDate", "2024-03-04").param("endDate", "2024-03-04"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].closePrice").value(175.1));
  }

  @Test
  @DisplayName("일괄 환율은 토큰 없이 POST 로 받고, 날짜 문자열을 키로 돌려준다")
  void bulkFx() throws Exception {
    given(fxRateService.findByDates(List.of(LocalDate.of(2024, 3, 4), LocalDate.of(2024, 3, 5))))
      .willReturn(Map.of(LocalDate.of(2024, 3, 4), new BigDecimal("1330.5")));

    mockMvc.perform(post(BASE + "/fx/bulk").contentType(MediaType.APPLICATION_JSON).content("[\"2024-03-04\",\"2024-03-05\"]"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$['2024-03-04']").value(1330.5))
      .andExpect(jsonPath("$['2024-03-05']").doesNotExist());
  }

  @Test
  @DisplayName("일괄 환율의 날짜 형식이 틀리면 400 이고 환율을 조회하지 않는다")
  void bulkFx_MalformedDate_BadRequest() throws Exception {
    mockMvc.perform(post(BASE + "/fx/bulk").contentType(MediaType.APPLICATION_JSON).content("[\"2024-13-40\"]"))
      .andExpect(status().isBadRequest());

    verifyNoInteractions(fxRateService);
  }

  @Test
  @DisplayName("일괄 환율의 날짜가 상한보다 많으면 400 이고 환율을 조회하지 않는다")
  void bulkFx_TooManyDates_BadRequest() throws Exception {
    String body = "[" + String.join(",", java.util.Collections.nCopies(FxRateService.MAX_BULK_DATES + 1, "\"2024-03-04\"")) + "]";

    mockMvc.perform(post(BASE + "/fx/bulk").contentType(MediaType.APPLICATION_JSON).content(body))
      .andExpect(status().isBadRequest());

    verifyNoInteractions(fxRateService);
  }
}
