package com.muscat.backtest.api.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.backtest.common.exception.GlobalExceptionHandler;
import com.muscat.backtest.common.metrics.BacktestMetrics;
import com.muscat.backtest.config.SecurityConfig;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse;
import com.muscat.backtest.domain.service.MaSensitivityService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@WebMvcTest(MaSensitivityController.class)
@ContextConfiguration(classes = {MaSensitivityController.class, GlobalExceptionHandler.class, SecurityConfig.class,
  BacktestMetrics.class, SimpleMeterRegistry.class})
@ActiveProfiles("test")
@DisplayName("MaSensitivityController 요청 · 응답")
class MaSensitivityControllerTest {

  private static final String PATH = "/api/analysis/strategy/ma-cross/sensitivity";
  private static final String TOKEN = "good-token";
  private static final String STRATEGY = "\"strategy\":{\"symbol\":\"AAPL\",\"startDate\":\"2024-01-01\","
    + "\"endDate\":\"2024-06-30\",\"investmentAmount\":10000000}";

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private MaSensitivityService maSensitivityService;

  @MockitoBean
  private JwtDecoder jwtDecoder;

  private ResultActions post(String body) throws Exception {
    given(jwtDecoder.decode(TOKEN)).willReturn(Jwt.withTokenValue(TOKEN).header("alg", "none").subject("user-1").build());
    return mockMvc.perform(MockMvcRequestBuilders.post(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
      .contentType(MediaType.APPLICATION_JSON).content(body));
  }

  @Test
  @DisplayName("토큰이 없으면 401 이고 실행하지 않는다")
  void withoutToken() throws Exception {
    mockMvc.perform(MockMvcRequestBuilders.post(PATH).contentType(MediaType.APPLICATION_JSON)
      .content("{" + STRATEGY + ",\"shortWindows\":[10],\"longWindows\":[50]}")).andExpect(status().isUnauthorized());

    verify(maSensitivityService, never()).run(any());
  }

  @Test
  @DisplayName("후보를 받아 격자를 돌려준다")
  void runsGrid() throws Exception {
    given(maSensitivityService.run(any())).willReturn(new MaSensitivityResponse(List.of(10), List.of(50), List.of(), null));

    post("{" + STRATEGY + ",\"shortWindows\":[10],\"longWindows\":[50]}")
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.shortWindows[0]").value(10));
  }

  @Test
  @DisplayName("한쪽 후보가 6개를 넘으면 400 이고 실행하지 않는다")
  void tooManyCandidates() throws Exception {
    post("{" + STRATEGY + ",\"shortWindows\":[2,3,4,5,6,7,8],\"longWindows\":[50]}")
      .andExpect(status().isBadRequest());

    verify(maSensitivityService, never()).run(any());
  }

  @Test
  @DisplayName("전략 설정의 종목 · 신호 종목은 앞뒤 공백을 지운 대문자로 넘기고, 모양이 틀리면 400 이고 실행하지 않는다")
  void symbol() throws Exception {
    given(maSensitivityService.run(any())).willReturn(new MaSensitivityResponse(List.of(10), List.of(50), List.of(), null));
    String windows = ",\"shortWindows\":[10],\"longWindows\":[50]}";

    post("{\"strategy\":{\"symbol\":\" aapl\",\"signalSymbol\":\"^gspc\",\"startDate\":\"2024-01-01\","
      + "\"endDate\":\"2024-06-30\",\"investmentAmount\":10000000}" + windows).andExpect(status().isOk());
    post("{\"strategy\":{\"symbol\":\"AAPL$\",\"startDate\":\"2024-01-01\","
      + "\"endDate\":\"2024-06-30\",\"investmentAmount\":10000000}" + windows).andExpect(status().isBadRequest());

    verify(maSensitivityService, times(1)).run(argThat(r -> r.getStrategy().getSymbol().equals("AAPL")
      && "^GSPC".equals(r.getStrategy().getSignalSymbol())));
  }

  @Test
  @DisplayName("2 ~ 250 밖의 기간은 400")
  void windowOutOfRange() throws Exception {
    post("{" + STRATEGY + ",\"shortWindows\":[1],\"longWindows\":[251]}")
      .andExpect(status().isBadRequest());
  }
}
