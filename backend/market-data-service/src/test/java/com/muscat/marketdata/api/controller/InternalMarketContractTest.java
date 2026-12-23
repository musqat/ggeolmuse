package com.muscat.marketdata.api.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.commonlib.dto.FxRateRangeDto;
import com.muscat.commonlib.security.ServiceSecurity;
import com.muscat.marketdata.common.exception.GlobalExceptionHandler;
import com.muscat.marketdata.config.security.SecurityConfig;
import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.dto.OHLCPriceDto;
import com.muscat.marketdata.domain.dto.SplitDto;
import com.muscat.marketdata.domain.dto.StockPriceDto;
import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.DividendService;
import com.muscat.marketdata.domain.service.FxRateService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

// 내부 API 응답이 backend/contracts/market-internal 의 고정 파일과 칸 · 값까지 같은지(부르는 쪽 테스트가 같은 파일을 읽음)
@WebMvcTest(InternalMarketController.class)
@ContextConfiguration(classes = {InternalMarketController.class, GlobalExceptionHandler.class, SecurityConfig.class})
@ActiveProfiles("test")
@DisplayName("market-data 내부 API 계약(주는 쪽)")
class InternalMarketContractTest {

  private static final Path CONTRACTS = Path.of("..", "contracts", "market-internal");
  private static final RequestPostProcessor BACKTEST = caller(ServiceSecurity.BACKTEST_CALLER);
  private static final RequestPostProcessor TRADE = caller(ServiceSecurity.TRADE_CALLER);
  private static final RequestPostProcessor USER = caller(ServiceSecurity.USER_CALLER);

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private CandleService candleService;

  @MockitoBean
  private DividendService dividendService;

  @MockitoBean
  private FxRateService fxRateService;

  @MockitoBean
  private org.springframework.security.oauth2.jwt.JwtDecoder jwtDecoder;

  private static RequestPostProcessor caller(String client) {
    return jwt().jwt(j -> j.claim("azp", client)).authorities(new SimpleGrantedAuthority(ServiceSecurity.SERVICE_ROLE));
  }

  private static String contract(String file) throws Exception {
    return Files.readString(CONTRACTS.resolve(file));
  }

  @Test
  @DisplayName("현재가 응답은 price.json 과 같다")
  void price() throws Exception {
    given(candleService.getCurrentPrice("AAPL")).willReturn(applePrice());

    mockMvc.perform(get("/api/internal/market/price/AAPL").with(BACKTEST))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("price.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("기간 캔들 응답은 ohlc-range.json 과 같다")
  void ohlcRange() throws Exception {
    given(candleService.getOHLCPriceRange("AAPL", LocalDate.of(2026, 11, 27), LocalDate.of(2026, 11, 30))).willReturn(List.of(
      candle(LocalDate.of(2026, 11, 27), "227.13", "231.05", "226.41", "230.12", 51234000L),
      candle(LocalDate.of(2026, 11, 30), "230.25", "232.48", "229.07", "231.66", 48112000L)));

    mockMvc.perform(get("/api/internal/market/ohlc/AAPL/range").with(BACKTEST)
        .param("startDate", "2026-11-27").param("endDate", "2026-11-30"))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("ohlc-range.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("배당 이력 응답은 dividend.json 과 같다")
  void dividends() throws Exception {
    given(dividendService.getDividendHistory("AAPL", null, null)).willReturn(List.of(DividendDto.builder()
      .symbol("AAPL").exDate(LocalDate.of(2026, 11, 10)).paymentDate(LocalDate.of(2026, 11, 13))
      .recordDate(LocalDate.of(2026, 11, 10)).amount(new BigDecimal("0.26")).currency("USD").source("Yahoo").build()));

    mockMvc.perform(get("/api/internal/market/dividend/AAPL").with(BACKTEST))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("dividend.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("최신 환율 응답은 fx.json 과 같다")
  void fx() throws Exception {
    given(fxRateService.getLatestRate()).willReturn(Optional.of(FxRate.builder()
      .date(LocalDate.of(2026, 11, 30)).rate(new BigDecimal("1468.5")).currencyPair("USD/KRW").build()));

    mockMvc.perform(get("/api/internal/market/fx/latest").with(BACKTEST))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("fx.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("하루 캔들 응답은 ohlc.json 과 같다")
  void ohlc() throws Exception {
    given(candleService.getOHLCPrice("AAPL", LocalDate.of(2026, 11, 27))).willReturn(OHLCPriceDto.builder()
      .symbol("AAPL").date(LocalDate.of(2026, 11, 27)).openPrice(new BigDecimal("227.13")).highPrice(new BigDecimal("231.05"))
      .lowPrice(new BigDecimal("226.41")).closePrice(new BigDecimal("230.12")).adjustedClose(new BigDecimal("229.87"))
      .volume(51234000L).currency("USD").available(true).build());

    mockMvc.perform(get("/api/internal/market/ohlc/AAPL").with(TRADE).param("date", "2026-11-27"))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("ohlc.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("여러 종목 현재가 응답은 prices.json 과 같다")
  void prices() throws Exception {
    given(candleService.getCurrentPrices(List.of("AAPL"))).willReturn(Map.of("AAPL", applePrice()));

    mockMvc.perform(get("/api/internal/market/prices").with(TRADE).param("symbols", "AAPL"))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("prices.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("분할 응답은 splits.json 과 같다")
  void splits() throws Exception {
    given(candleService.getSplits("NVDA", LocalDate.of(2024, 1, 2)))
      .willReturn(List.of(new SplitDto(LocalDate.of(2024, 6, 10), new BigDecimal("10"))));

    mockMvc.perform(get("/api/internal/market/splits/NVDA").with(TRADE).param("startDate", "2024-01-02"))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("splits.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("날짜별 환율 응답은 fx-bulk.json 과 같다")
  void fxBulk() throws Exception {
    LocalDate friday = LocalDate.of(2026, 11, 27);
    LocalDate monday = LocalDate.of(2026, 11, 30);
    given(fxRateService.findByDates(List.of(friday, monday)))
      .willReturn(Map.of(friday, new BigDecimal("1465.2"), monday, new BigDecimal("1468.5")));

    mockMvc.perform(post("/api/internal/market/fx/bulk").with(TRADE)
        .contentType(MediaType.APPLICATION_JSON).content("[\"2026-11-27\",\"2026-11-30\"]"))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("fx-bulk.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("환율 최저 · 최고 응답은 fx-range.json 과 같다")
  void fxRange() throws Exception {
    given(fxRateService.getRange()).willReturn(Optional.of(new FxRateRangeDto(new BigDecimal("1053.37"),
      LocalDate.of(2018, 4, 3), new BigDecimal("1554.4"), LocalDate.of(2026, 7, 2))));

    mockMvc.perform(get("/api/internal/market/fx/range").with(USER))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("fx-range.json"), JsonCompareMode.STRICT));
  }

  private static StockPriceDto applePrice() {
    return StockPriceDto.builder()
      .symbol("AAPL").name("Apple Inc.").currentPrice(new BigDecimal("230.12")).previousClose(new BigDecimal("228.47"))
      .changePercent(new BigDecimal("0.72")).volume(51234000L).date(LocalDate.of(2026, 11, 30)).currency("USD")
      .available(true).active(true).marketCap(3500000000000L).assetType("STOCK").dividendYieldPercent(new BigDecimal("0.45"))
      .build();
  }

  private static OHLCPriceDto candle(LocalDate date, String open, String high, String low, String close, long volume) {
    return OHLCPriceDto.builder().symbol("AAPL").date(date).openPrice(new BigDecimal(open)).highPrice(new BigDecimal(high))
      .lowPrice(new BigDecimal(low)).closePrice(new BigDecimal(close)).adjustedClose(new BigDecimal(close)).volume(volume)
      .currency("USD").available(true).build();
  }
}
