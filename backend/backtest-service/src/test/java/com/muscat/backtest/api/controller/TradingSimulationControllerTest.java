package com.muscat.backtest.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.backtest.common.exception.GlobalExceptionHandler;
import com.muscat.backtest.common.metrics.BacktestMetrics;
import com.muscat.backtest.config.BoundedNumberDeserializer;
import com.muscat.backtest.config.SecurityConfig;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.service.TradingSimulationService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TradingSimulationController.class)
@ContextConfiguration(classes = {TradingSimulationController.class, GlobalExceptionHandler.class, SecurityConfig.class,
  BoundedNumberDeserializer.class, BacktestMetrics.class, SimpleMeterRegistry.class})
@ActiveProfiles("test")
@DisplayName("TradingSimulationController 요청 · 응답")
class TradingSimulationControllerTest {

  private static final String BASE = "/api/trading-simulation";
  private static final String TOKEN = "good-token";
  private static final String USER = "user-1";
  private static final String EMAIL = "user@example.com";

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private MeterRegistry meterRegistry;

  @BeforeEach
  void clearMetrics() {
    meterRegistry.clear();
  }

  @MockitoBean
  private TradingSimulationService tradingSimulationService;

  // 실제 보안 설정의 디코더 대체(이 토큰만 사용자로 풀림)
  @MockitoBean
  private JwtDecoder jwtDecoder;

  @BeforeEach
  void decodeToken() {
    given(jwtDecoder.decode(TOKEN)).willReturn(Jwt.withTokenValue(TOKEN).header("alg", "none").subject(USER)
      .claim("email", EMAIL).build());
  }

  @Test
  @DisplayName("시뮬레이션은 토큰 없이 실행되고 종목 · 매수일 · 투자금을 그대로 넘긴다")
  void simulation() throws Exception {
    given(tradingSimulationService.runSimulation(any())).willReturn(SimulationResponse.builder()
      .symbol("AAPL").totalReturnPercent(new BigDecimal("52.38")).build());

    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\",\"investmentAmount\":1000000}"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalReturnPercent").value(52.38));

    verify(tradingSimulationService).runSimulation(argThat((SimulationRequest r) -> r.getSymbol().equals("AAPL")
      && r.getPurchaseDate().equals(LocalDate.of(2023, 1, 2)) && r.getInvestmentAmount().intValue() == 1000000));
    assertThat(meterRegistry.get("backtest.run").tags("kind", "simulation", "outcome", "success").timer().count())
      .isEqualTo(1);
  }

  @Test
  @DisplayName("시뮬레이션은 투자금 대신 주식 수를 1,000,000 까지 받아 그대로 넘긴다")
  void simulation_Shares() throws Exception {
    given(tradingSimulationService.runSimulation(any())).willReturn(SimulationResponse.builder().symbol("AAPL").build());

    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\",\"sharesPerPurchase\":1000000}"))
      .andExpect(status().isOk());

    verify(tradingSimulationService).runSimulation(argThat((SimulationRequest r) -> r.getSharesPerPurchase() == 1_000_000
      && r.getInvestmentAmount() == null));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', value = {
    "둘 다|,\"investmentAmount\":1000000,\"sharesPerPurchase\":3",
    "둘 다 없음|",
    "주식 수 0|,\"sharesPerPurchase\":0",
    "주식 수 1000001|,\"sharesPerPurchase\":1000001"})
  @DisplayName("시뮬레이션의 투자금 · 주식 수가 둘 다 있거나 둘 다 없거나 주식 수가 1 ~ 1,000,000 밖이면 400 이고 서비스까지 가지 않는다")
  void simulation_AmountOrSharesRejected(String label, String fields) throws Exception {
    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\"" + (fields == null ? "" : fields) + "}"))
      .andExpect(status().isBadRequest());

    verify(tradingSimulationService, never()).runSimulation(any());
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"1e100000", "\"1e100000\"", "1e-100000", "10000000000000000", "0.123456789012345678901234567890123456789012345678901"})
  @DisplayName("요청의 숫자가 정수 16자리 · 소수 50자리를 넘으면 400 이고 서비스까지 가지 않는다")
  void simulation_HugeNumberRejected(String number) throws Exception {
    for (String field : List.of("investmentAmount", "purchaseFxRate", "tradingFeeRate")) {
      mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
          .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\",\"" + field + "\":" + number + "}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Malformed Request Body"));
    }

    verify(tradingSimulationService, never()).runSimulation(any());
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"999999999999", "1e11", "\"1000000\"", "1000000.5"})
  @DisplayName("1조원 미만의 투자금은 표기와 상관없이 그대로 넘긴다")
  void simulation_LargestNumber(String number) throws Exception {
    given(tradingSimulationService.runSimulation(any())).willReturn(SimulationResponse.builder().symbol("AAPL").build());

    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\",\"investmentAmount\":" + number + "}"))
      .andExpect(status().isOk());

    verify(tradingSimulationService).runSimulation(argThat((SimulationRequest r) ->
      r.getInvestmentAmount().equals(new BigDecimal(number.replace("\"", "")))));
  }

  @Test
  @DisplayName("시뮬레이션의 종목은 앞뒤 공백을 지운 대문자로 넘긴다")
  void simulation_SymbolNormalized() throws Exception {
    given(tradingSimulationService.runSimulation(any())).willReturn(SimulationResponse.builder().symbol("AAPL").build());

    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\" aapl\",\"purchaseDate\":\"2023-01-02\",\"investmentAmount\":1000000}"))
      .andExpect(status().isOk());

    verify(tradingSimulationService).runSimulation(argThat((SimulationRequest r) -> r.getSymbol().equals("AAPL")));
  }

  @ParameterizedTest(name = "\"{0}\"")
  @ValueSource(strings = {"AAPL$", "AA PL", "../AAPL", "ABCDEFGHIJKLMNOPQ"})
  @DisplayName("시뮬레이션의 종목이 대문자 · 숫자 · . ^ - 16자 밖이면 400 이고 서비스까지 가지 않는다")
  void simulation_SymbolMalformed(String symbol) throws Exception {
    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"" + symbol + "\",\"purchaseDate\":\"2023-01-02\",\"investmentAmount\":1000000}"))
      .andExpect(status().isBadRequest());

    verify(tradingSimulationService, never()).runSimulation(any());
  }

  @Test
  @DisplayName("시뮬레이션에 매수일이 없으면 400 이고 서비스까지 가지 않는다")
  void simulation_MissingPurchaseDate() throws Exception {
    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"investmentAmount\":1000000}"))
      .andExpect(status().isBadRequest());

    verify(tradingSimulationService, never()).runSimulation(any());
  }

  @Test
  @DisplayName("로그인하고 돌린 시뮬레이션의 이력 주인은 본문이 아니라 토큰의 이메일이다")
  void simulation_OwnerFromToken() throws Exception {
    given(tradingSimulationService.runSimulation(any())).willReturn(SimulationResponse.builder().symbol("AAPL").build());

    mockMvc.perform(post(BASE + "/simulation").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\",\"investmentAmount\":1000000,"
          + "\"userId\":\"victim@example.com\"}"))
      .andExpect(status().isOk());

    verify(tradingSimulationService).runSimulation(argThat((SimulationRequest r) -> USER.equals(r.getUserId())));
  }

  @Test
  @DisplayName("토큰 없이 돌린 시뮬레이션은 본문의 userId 를 버려 이력 주인이 없다")
  void simulation_AnonymousDropsBodyUser() throws Exception {
    given(tradingSimulationService.runSimulation(any())).willReturn(SimulationResponse.builder().symbol("AAPL").build());

    mockMvc.perform(post(BASE + "/simulation").contentType(MediaType.APPLICATION_JSON)
        .content("{\"symbol\":\"AAPL\",\"purchaseDate\":\"2023-01-02\",\"investmentAmount\":1000000,"
          + "\"userId\":\"victim@example.com\"}"))
      .andExpect(status().isOk());

    verify(tradingSimulationService).runSimulation(argThat((SimulationRequest r) -> r.getUserId() == null));
  }
}
