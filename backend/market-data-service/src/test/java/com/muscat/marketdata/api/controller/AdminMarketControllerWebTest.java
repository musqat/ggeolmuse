package com.muscat.marketdata.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.muscat.commonlib.filter.AdminAuditFilter;
import com.muscat.marketdata.common.enums.FxCollectMode;
import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.common.enums.SymbolScanKind;
import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.GlobalExceptionHandler;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.config.security.AdminAccessConfig;
import com.muscat.marketdata.config.security.SecurityConfig;
import com.muscat.marketdata.datasource.common.SymbolCollector;
import com.muscat.marketdata.domain.dto.AssetSummaryDto;
import com.muscat.marketdata.domain.dto.admin.AssetListStatus;
import com.muscat.marketdata.domain.entity.AdminJobRun;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.CandleRefreshResult;
import com.muscat.marketdata.domain.model.FxCollectProgress;
import com.muscat.marketdata.domain.model.FxCollectStatus;
import com.muscat.marketdata.domain.model.SymbolScanResult;
import com.muscat.marketdata.domain.service.AssetPriceBatchUpdater;
import com.muscat.marketdata.domain.service.AssetService;
import com.muscat.marketdata.domain.service.CandleRefreshService;
import com.muscat.marketdata.domain.service.FxCollectionService;
import com.muscat.marketdata.domain.service.SymbolScanService;
import com.muscat.marketdata.infra.client.UserServiceClient;
import com.muscat.marketdata.infra.client.dto.AdminRoleDto;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 관리자 경로는 Keycloak realm 역할 admin 이 권한 admin 으로 바뀐 토큰만(실제 보안 설정 · 변환기)
@WebMvcTest(AdminMarketController.class)
@ContextConfiguration(classes = {AdminMarketController.class, GlobalExceptionHandler.class, SecurityConfig.class,
  AdminAccessConfig.class})
@ActiveProfiles("test")
@DisplayName("AdminMarketController 관리자 API")
class AdminMarketControllerWebTest {

  private static final String BASE = "/api/admin/market";

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private AssetService assetService;

  @MockitoBean
  private SymbolScanService scanService;

  @MockitoBean
  private CandleRefreshService candleRefreshService;

  @MockitoBean
  private FxCollectionService fxCollectionService;

  @MockitoBean
  private AssetPriceBatchUpdater priceBatchUpdater;

  @MockitoBean
  private SymbolCollector symbolCollector;

  @MockitoBean
  private AdminJobRunner jobRunner;

  @MockitoBean
  private JwtDecoder jwtDecoder;

  @MockitoBean
  private UserServiceClient userServiceClient;

  @BeforeEach
  void decodeTokens() {
    given(jwtDecoder.decode("admin-token")).willReturn(token("admin-token", "admin"));
    given(jwtDecoder.decode("user-token")).willReturn(token("user-token", "user"));
  }

  @BeforeEach
  void activeAdmin() {
    given(userServiceClient.getAdminRole(anyString())).willReturn(new AdminRoleDto(true));
  }

  // 실행기가 받은 일을 요청 안에서 바로 실행
  @BeforeEach
  void runJobsInline() {
    given(jobRunner.submit(any(), any())).willAnswer(invocation -> {
      invocation.<Runnable>getArgument(1).run();
      return true;
    });
  }

  private static Jwt token(String value, String role) {
    return Jwt.withTokenValue(value).header("alg", "none").subject("user-1")
      .claim("realm_access", Map.of("roles", List.of(role))).build();
  }

  private ResultActions asAdmin(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"));
  }

  private ResultActions asAdminJson(MockHttpServletRequestBuilder request, String body) throws Exception {
    return asAdmin(request.contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).name(symbol + " Inc.").country("US").currency("USD").assetType("EQUITY").build();
  }

  @Test
  @DisplayName("토큰이 없으면 401, admin 역할이 없으면 403 이고 서비스까지 가지 않는다")
  void requiresAdmin() throws Exception {
    mockMvc.perform(get(BASE + "/assets/search").param("keyword", "Apple")).andExpect(status().isUnauthorized());
    mockMvc.perform(get(BASE + "/assets/search").param("keyword", "Apple")
      .header(HttpHeaders.AUTHORIZATION, "Bearer user-token")).andExpect(status().isForbidden());

    verify(assetService, never()).searchSymbols("Apple");
  }

  @Test
  @DisplayName("토큰에 admin 역할이 남아 있어도 user-service 가 관리자가 아니라고 하면 403 ADMIN_ROLE_REQUIRED, 서비스 호출 없음")
  void demotedAdmin_Rejected() throws Exception {
    // 역할 조회 결과는 사용자마다 30초 기억하므로 앞 테스트가 관리자로 기억한 user-1 과 다른 사용자
    given(jwtDecoder.decode("demoted-token")).willReturn(Jwt.withTokenValue("demoted-token").header("alg", "none")
      .subject("demoted-1").claim("realm_access", Map.of("roles", List.of("admin"))).build());
    given(userServiceClient.getAdminRole("demoted-1")).willReturn(new AdminRoleDto(false));

    mockMvc.perform(delete(BASE + "/assets/AAPL").header(HttpHeaders.AUTHORIZATION, "Bearer demoted-token"))
      .andExpect(status().isForbidden())
      .andExpect(jsonPath("$.errorCode").value("ADMIN_ROLE_REQUIRED"));

    verifyNoInteractions(assetService);
  }

  @ParameterizedTest
  @CsvSource({"GET, /assets/preview/{symbol}", "GET, /assets/{symbol}", "PUT, /assets/{symbol}", "DELETE, /assets/{symbol}",
    "POST, /assets/{symbol}/restore", "POST, /assets/{symbol}/update-price", "POST, /assets/{symbol}/update-market-cap"})
  @DisplayName("경로의 종목 코드가 형식에 안 맞으면 400 이고 서비스까지 가지 않는다")
  void rejectsMalformedSymbol(String method, String path) throws Exception {
    asAdminJson(request(HttpMethod.valueOf(method), BASE + path, "a b&apikey=evil"), "{\"name\":\"X\"}")
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"));

    verifyNoInteractions(assetService);
  }

  @Nested
  @DisplayName("종목 조회")
  class ReadTests {

    @Test
    @DisplayName("키워드 검색은 목록과 같은 칸 이름으로 최신 종가 · 날짜를 준다")
    void search() throws Exception {
      Asset apple = asset("AAPL");
      apple.updateLatestClose(new BigDecimal("277.89"), LocalDate.of(2026, 12, 7));
      given(assetService.searchSymbols("Apple")).willReturn(List.of(apple));

      asAdmin(get(BASE + "/assets/search").param("keyword", "Apple")).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].name").value("AAPL Inc."))
        .andExpect(jsonPath("$[0].currentPrice").value(277.89))
        .andExpect(jsonPath("$[0].latestDataDate").value("2026-12-07"));
    }

    @Test
    @DisplayName("미리보기 · 단건 조회는 있으면 200, 없으면 404")
    void previewAndGet() throws Exception {
      given(assetService.previewSymbol("AAPL")).willReturn(Optional.of(asset("AAPL")));
      given(assetService.previewSymbol("NOPE")).willReturn(Optional.empty());
      given(assetService.getAsset("AAPL")).willReturn(Optional.of(asset("AAPL")));
      given(assetService.getAsset("NOPE")).willReturn(Optional.empty());

      asAdmin(get(BASE + "/assets/preview/AAPL")).andExpect(status().isOk());
      asAdmin(get(BASE + "/assets/preview/NOPE")).andExpect(status().isNotFound());
      asAdmin(get(BASE + "/assets/AAPL")).andExpect(status().isOk()).andExpect(jsonPath("$.country").value("US"));
      asAdmin(get(BASE + "/assets/NOPE")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("요약은 기본이 상장 탭 첫 페이지 20건 · 종목 코드 오름차순이고 페이지 정보를 함께 준다")
    void summaryDefaults() throws Exception {
      given(assetService.getAllAssetSummaries(any(), any(AssetListStatus.class))).willReturn(
        new PageImpl<>(List.of(AssetSummaryDto.builder().symbol("AAPL").inactiveReason(InactiveReason.ADMIN_DELETED).build()),
          PageRequest.of(0, 20), 41));

      asAdmin(get(BASE + "/assets/summary"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].symbol").value("AAPL"))
        .andExpect(jsonPath("$.content[0].inactiveReason").value("ADMIN_DELETED"))
        .andExpect(jsonPath("$.totalElements").value(41))
        .andExpect(jsonPath("$.totalPages").value(3))
        .andExpect(jsonPath("$.first").value(true));

      verify(assetService).getAllAssetSummaries(PageRequest.of(0, 20, Sort.by(Sort.Direction.ASC, "symbol")), AssetListStatus.LISTED);
    }

    @ParameterizedTest(name = "page={0} size={1}")
    @CsvSource({"0, 10000", "0, 101", "0, 0", "-1, 20"})
    @DisplayName("요약 크기가 1 ~ 100 밖이거나 페이지가 음수면 400 이고 서비스까지 가지 않는다")
    void summaryOutOfRange(String page, String size) throws Exception {
      asAdmin(get(BASE + "/assets/summary").param("page", page).param("size", size))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"));

      verify(assetService, never()).getAllAssetSummaries(any(), any(AssetListStatus.class));
    }

    @Test
    @DisplayName("요약은 정렬 방향 · 기준 · 목록 탭을 그대로 넘긴다")
    void summaryParams() throws Exception {
      given(assetService.getAllAssetSummaries(any(), any(AssetListStatus.class))).willReturn(new PageImpl<>(List.of()));

      asAdmin(get(BASE + "/assets/summary").param("page", "1").param("size", "5").param("sortBy", "marketCap")
        .param("direction", "DESC").param("status", "EXCLUDED")).andExpect(status().isOk());

      verify(assetService).getAllAssetSummaries(PageRequest.of(1, 5, Sort.by(Sort.Direction.DESC, "marketCap")), AssetListStatus.EXCLUDED);
    }

    @Test
    @DisplayName("모르는 목록 탭은 400 이고 서비스까지 가지 않는다")
    void summaryUnknownStatus() throws Exception {
      asAdmin(get(BASE + "/assets/summary").param("status", "GONE"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"));

      verify(assetService, never()).getAllAssetSummaries(any(), any(AssetListStatus.class));
    }
  }

  @Nested
  @DisplayName("종목 쓰기")
  class WriteTests {

    @Test
    @DisplayName("종목 추가는 201 이고 수집 여부에 따라 안내가 다르며, 이미 있는 종목이면 공통 오류 응답으로 409 와 이유를 준다")
    void createAsset() throws Exception {
      given(assetService.createAsset(eq("AAPL"), any(), any(), any(), any(), eq(true), eq(LocalDate.of(2023, 1, 1)), any(), eq(true)))
        .willReturn(asset("AAPL"));
      given(assetService.createAsset(eq("MSFT"), any(), any(), any(), any(), eq(false), any(), any(), eq(false)))
        .willReturn(asset("MSFT"));
      given(assetService.createAsset(eq("DUP"), any(), any(), any(), any(), anyBoolean(), any(), any(), anyBoolean()))
        .willThrow(new MarketDataException(MarketDataResponse.ASSET_ALREADY_EXISTS));

      asAdminJson(post(BASE + "/assets"), "{\"symbol\":\"AAPL\",\"collectData\":true,\"fromDate\":\"2023-01-01\",\"includeDividends\":true}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.message").value("심볼이 추가되었고 데이터 수집이 시작되었습니다."));
      asAdminJson(post(BASE + "/assets"), "{\"symbol\":\"MSFT\"}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.message").value("심볼이 추가되었습니다."));
      asAdminJson(post(BASE + "/assets"), "{\"symbol\":\"DUP\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value("이미 등록된 종목입니다"));
    }

    @Test
    @DisplayName("이름 수정은 200, 없는 종목은 404, 빈 이름은 400 과 이유를 준다")
    void updateName() throws Exception {
      given(assetService.updateAssetName("AAPL", "Apple")).willReturn(asset("AAPL"));
      given(assetService.updateAssetName("NOPE", "X")).willThrow(new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND));
      given(assetService.updateAssetName("AAPL", "")).willThrow(new MarketDataException(MarketDataResponse.ASSET_NAME_REQUIRED));

      asAdminJson(put(BASE + "/assets/AAPL"), "{\"name\":\"Apple\"}").andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("종목 이름이 수정되었습니다."));
      asAdminJson(put(BASE + "/assets/NOPE"), "{\"name\":\"X\"}").andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value("종목을 찾을 수 없습니다"));
      asAdminJson(put(BASE + "/assets/AAPL"), "{\"name\":\"\"}").andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("종목 이름이 비어 있습니다"));
    }

    @Test
    @DisplayName("삭제 · 복구는 204, 없는 종목은 404")
    void deleteAndRestore() throws Exception {
      willThrow(new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND)).given(assetService).deleteAsset("NOPE");
      willThrow(new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND)).given(assetService).restoreAsset("NOPE");

      asAdmin(delete(BASE + "/assets/AAPL")).andExpect(status().isNoContent());
      asAdmin(delete(BASE + "/assets/NOPE")).andExpect(status().isNotFound());
      asAdmin(post(BASE + "/assets/AAPL/restore")).andExpect(status().isNoContent());
      asAdmin(post(BASE + "/assets/NOPE/restore")).andExpect(status().isNotFound());
      verify(assetService).deleteAsset("AAPL");
      verify(assetService).restoreAsset("AAPL");
    }

    @Test
    @DisplayName("일괄 삭제는 요청 수와 실제로 비활성화한 수를 따로 준다")
    void bulkDelete() throws Exception {
      given(assetService.deleteAssets(List.of("AAPL", "NOPE"))).willReturn(1);

      asAdminJson(post(BASE + "/assets/bulk-delete"), "{\"symbols\":[\"AAPL\",\"NOPE\"]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requested").value(2))
        .andExpect(jsonPath("$.deleted").value(1))
        .andExpect(jsonPath("$.message").value("1개 종목이 비활성화되었습니다."));
      asAdminJson(post(BASE + "/assets/bulk-delete"), "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requested").value(0));
    }

    @Test
    @DisplayName("일괄 복구는 요청 수와 실제로 되살린 수를 따로 준다")
    void bulkRestore() throws Exception {
      given(assetService.restoreAssets(List.of("PFF", "NOPE"))).willReturn(1);

      asAdminJson(post(BASE + "/assets/bulk-restore"), "{\"symbols\":[\"PFF\",\"NOPE\"]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requested").value(2))
        .andExpect(jsonPath("$.restored").value(1))
        .andExpect(jsonPath("$.message").value("1개 종목을 되살렸습니다."));
      asAdminJson(post(BASE + "/assets/bulk-restore"), "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requested").value(0));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
      "{}",
      "{\"symbol\":\"  \"}",
      "{\"symbol\":\"AA PL\"}",
      "{\"symbol\":\"ABCDEFGHIJKLMNOPQ\"}",
      "{\"symbol\":\"AAPL\",\"country\":\"KORE\"}",
      "{\"symbol\":\"AAPL\",\"currency\":\"DOLLAR\"}",
      "{\"symbol\":\"AAPL\",\"assetType\":\"EQUITY-EQUITY-EQUITY\"}",
      "{\"symbol\":\"AAPL\",\"fromDate\":\"2024-01-02\",\"toDate\":\"2024-01-01\"}"})
    @DisplayName("종목 추가 본문의 종목 코드가 없거나 형식 밖이거나, 나라 · 통화 · 종류가 칸 길이를 넘거나, 기간이 거꾸로면 400 이고 서비스까지 가지 않는다")
    void createAsset_Invalid(String body) throws Exception {
      asAdminJson(post(BASE + "/assets"), body).andExpect(status().isBadRequest());

      verifyNoInteractions(assetService);
    }

    @Test
    @DisplayName("종목 추가 · 이름 수정의 이름이 256자를 넘으면 400 이고 서비스까지 가지 않는다")
    void nameTooLong() throws Exception {
      String name = "a".repeat(257);

      asAdminJson(post(BASE + "/assets"), "{\"symbol\":\"AAPL\",\"name\":\"" + name + "\"}")
        .andExpect(status().isBadRequest());
      asAdminJson(put(BASE + "/assets/AAPL"), "{\"name\":\"" + name + "\"}").andExpect(status().isBadRequest());

      verifyNoInteractions(assetService);
    }

    @Test
    @DisplayName("일괄 삭제 · 재수집 목록에 빈 종목 코드가 있으면 400 이고 서비스까지 가지 않는다")
    void blankSymbolInList() throws Exception {
      asAdminJson(post(BASE + "/assets/bulk-delete"), "{\"symbols\":[\"AAPL\",null]}").andExpect(status().isBadRequest());
      asAdminJson(post(BASE + "/candles/refresh"), "{\"symbols\":[\"AAPL\",\" \"]}").andExpect(status().isBadRequest());

      verifyNoInteractions(assetService, candleRefreshService);
    }

    @Test
    @DisplayName("재수집 종목이 한 번에 200개를 넘으면 400 이고 서비스까지 가지 않는다")
    void refreshTooMany() throws Exception {
      String symbols = String.join(",", Collections.nCopies(201, "\"AAPL\""));

      asAdminJson(post(BASE + "/candles/refresh"), "{\"symbols\":[" + symbols + "]}").andExpect(status().isBadRequest());

      verifyNoInteractions(candleRefreshService);
    }
  }

  @Nested
  @DisplayName("가격 · 시총 갱신")
  class UpdateTests {

    @Test
    @DisplayName("가격 갱신은 성공 200, 시세 예외는 그 코드의 상태와 이유, 그 밖 500")
    void updatePrice() throws Exception {
      willThrow(new MarketDataException(MarketDataResponse.PRICE_DATA_NOT_FOUND)).given(assetService).updateAssetPrice("EMPTY");
      willThrow(new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND)).given(assetService).updateAssetPrice("NOPE");
      willThrow(new MarketDataException(MarketDataResponse.DATA_SOURCE_UNAVAILABLE)).given(assetService).updateAssetPrice("BUSY");
      willThrow(new RuntimeException("boom")).given(assetService).updateAssetPrice("BOOM");

      asAdmin(post(BASE + "/assets/AAPL/update-price")).andExpect(status().isOk())
        .andExpect(jsonPath("$.message").value("종목 가격 데이터가 업데이트되었습니다: AAPL"));
      asAdmin(post(BASE + "/assets/EMPTY/update-price")).andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value("가격 데이터를 찾을 수 없습니다"));
      asAdmin(post(BASE + "/assets/NOPE/update-price")).andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value("종목을 찾을 수 없습니다"));
      asAdmin(post(BASE + "/assets/BUSY/update-price")).andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.detail").value("시세 공급원이 설정되지 않았습니다"));
      asAdmin(post(BASE + "/assets/BOOM/update-price")).andExpect(status().isInternalServerError());
    }

    @Test
    @DisplayName("시총 갱신은 성공 200, 없는 종목 404, 시총을 못 받으면 502, 그 밖 500")
    void updateMarketCap() throws Exception {
      willThrow(new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND)).given(assetService).updateAssetMarketCap("NOPE");
      willThrow(new MarketDataException(MarketDataResponse.MARKET_CAP_UNAVAILABLE)).given(assetService).updateAssetMarketCap("BUSY");
      willThrow(new RuntimeException("boom")).given(assetService).updateAssetMarketCap("BOOM");

      asAdmin(post(BASE + "/assets/AAPL/update-market-cap")).andExpect(status().isOk());
      asAdmin(post(BASE + "/assets/NOPE/update-market-cap")).andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value("종목을 찾을 수 없습니다"));
      asAdmin(post(BASE + "/assets/BUSY/update-market-cap")).andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.detail").value("시가총액을 가져오지 못했습니다"));
      asAdmin(post(BASE + "/assets/BOOM/update-market-cap")).andExpect(status().isInternalServerError());
    }

    @Test
    @DisplayName("전체 시총 · 전체 캔들 · 신규 종목 수집은 바로 200 을 주고 뒤에서 돈다")
    void backgroundJobs() throws Exception {
      asAdmin(post(BASE + "/update/market-cap")).andExpect(status().isOk());
      asAdmin(post(BASE + "/update/candles")).andExpect(status().isOk());
      asAdmin(post(BASE + "/update/symbols")).andExpect(status().isOk());

      verify(assetService, timeout(2000)).updateAllMarketCaps();
      verify(priceBatchUpdater, timeout(2000)).updateAllPrices();
      verify(symbolCollector, timeout(2000)).collectNewlyListedDaily();
    }

    @Test
    @DisplayName("전체 갱신이 이미 돌고 하나가 기다리면 세 버튼 모두 409 와 안내를 준다")
    void busy() throws Exception {
      willReturn(false).given(jobRunner).submit(any(), any());

      for (String path : List.of("/update/market-cap", "/update/candles", "/update/symbols")) {
        asAdmin(post(BASE + path)).andExpect(status().isConflict())
          .andExpect(jsonPath("$.errorCode").value("ADMIN_JOB_BUSY"))
          .andExpect(jsonPath("$.detail").value("이미 다른 전체 갱신이 진행 중입니다. 끝난 뒤 다시 시도해 주세요"));
      }
      verify(assetService, never()).updateAllMarketCaps();
    }
  }

  @Nested
  @DisplayName("분할 탐색 · 캔들 재수집")
  class CandleTests {

    @Test
    @DisplayName("분할 탐색 결과가 없으면 진행 여부만, 있으면 결과를 준다")
    void unadjusted() throws Exception {
      given(scanService.isRunning(SymbolScanKind.SPLITS)).willReturn(true);
      given(scanService.getLast(SymbolScanKind.SPLITS)).willReturn(null, SymbolScanResult.builder().from(LocalDate.of(2020, 1, 1))
        .count(2).symbols(List.of("NVDA", "AVGO")).finishedAt(Instant.parse("2026-10-01T00:00:00Z")).tookMillis(1500).build());

      asAdmin(get(BASE + "/candles/unadjusted")).andExpect(status().isOk())
        .andExpect(jsonPath("$.running").value(true))
        .andExpect(jsonPath("$.symbols").doesNotExist());
      asAdmin(get(BASE + "/candles/unadjusted")).andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(2))
        .andExpect(jsonPath("$.symbols[1]").value("AVGO"))
        .andExpect(jsonPath("$.finishedAt").value("2026-10-01T00:00:00Z"));
    }

    @Test
    @DisplayName("빈 구간 탐색 결과가 없으면 진행 여부만, 있으면 결과를 준다")
    void gaps() throws Exception {
      given(scanService.isRunning(SymbolScanKind.GAPS)).willReturn(false);
      given(scanService.getLast(SymbolScanKind.GAPS)).willReturn(null, SymbolScanResult.builder().from(LocalDate.of(2024, 12, 22))
        .count(1).symbols(List.of("BXP")).finishedAt(Instant.parse("2026-12-22T00:00:00Z")).tookMillis(800).build());

      asAdmin(get(BASE + "/candles/gaps")).andExpect(status().isOk())
        .andExpect(jsonPath("$.running").value(false))
        .andExpect(jsonPath("$.symbols").doesNotExist());
      asAdmin(get(BASE + "/candles/gaps")).andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(1))
        .andExpect(jsonPath("$.symbols[0]").value("BXP"))
        .andExpect(jsonPath("$.from").value("2024-12-22"));
    }

    @Test
    @DisplayName("빈 구간 탐색 시작은 202 이고 시작일을 주지 않으면 서비스가 정한 기본 기간으로 찾는다")
    void gapScanStart() throws Exception {
      asAdmin(post(BASE + "/candles/gaps/scan")).andExpect(status().isAccepted());
      asAdmin(post(BASE + "/candles/gaps/scan").param("from", "2020-01-01")).andExpect(status().isAccepted());

      verify(scanService).start(SymbolScanKind.GAPS, null);
      verify(scanService).start(SymbolScanKind.GAPS, LocalDate.of(2020, 1, 1));
    }

    @Test
    @DisplayName("분할 탐색 시작은 202 이고 시작일을 주지 않으면 1970-01-01 부터 찾는다")
    void scanStart() throws Exception {
      asAdmin(post(BASE + "/candles/unadjusted/scan")).andExpect(status().isAccepted())
        .andExpect(jsonPath("$.from").value("1970-01-01"));

      verify(scanService).start(SymbolScanKind.SPLITS, LocalDate.of(1970, 1, 1));
    }

    @Test
    @DisplayName("재수집은 요청 종목 · 시작일을 서비스에 넘기고 결과를 그대로 준다")
    void refresh() throws Exception {
      LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));
      given(candleRefreshService.refresh(List.of(" aapl ", "DEAD", "gone"), LocalDate.of(2020, 1, 1)))
        .willReturn(new CandleRefreshResult(3, 1, List.of("GONE"), LocalDate.of(2020, 1, 1), today));

      asAdminJson(post(BASE + "/candles/refresh"), "{\"symbols\":[\" aapl \",\"DEAD\",\"gone\"],\"from\":\"2020-01-01\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requested").value(3))
        .andExpect(jsonPath("$.published").value(1))
        .andExpect(jsonPath("$.notFound[0]").value("GONE"))
        .andExpect(jsonPath("$.from").value("2020-01-01"))
        .andExpect(jsonPath("$.to").value(today.toString()));

      verify(candleRefreshService).refresh(List.of(" aapl ", "DEAD", "gone"), LocalDate.of(2020, 1, 1));
    }

    @Test
    @DisplayName("재수집 본문이 비면 종목 · 시작일 없이 넘기고 서비스가 준 기본값을 돌려준다")
    void refreshDefaults() throws Exception {
      given(candleRefreshService.refresh(null, null))
        .willReturn(new CandleRefreshResult(0, 0, List.of(), LocalDate.of(1970, 1, 1), LocalDate.of(2026, 10, 20)));
      asAdminJson(post(BASE + "/candles/refresh"), "{}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requested").value(0))
        .andExpect(jsonPath("$.from").value("1970-01-01"));

      verify(candleRefreshService).refresh(null, null);
    }

    @Test
    @DisplayName("전체 재수집 기록을 조회하면 마지막 실행 시각과 건수를, 기록이 없으면 빈 값을 준다")
    void lastRefreshAll() throws Exception {
      given(candleRefreshService.lastRefreshAll())
        .willReturn(Optional.of(new AdminJobRun("candle-refresh-all", LocalDateTime.of(2026, 10, 1, 9, 0), 10432)))
        .willReturn(Optional.empty());

      asAdmin(get(BASE + "/candles/refresh-all")).andExpect(status().isOk())
        .andExpect(jsonPath("$.published").value(10432))
        .andExpect(jsonPath("$.lastRunAt").value("2026-10-01T09:00:00"));
      asAdmin(get(BASE + "/candles/refresh-all")).andExpect(status().isOk())
        .andExpect(jsonPath("$.published").value(0));
    }

    @Test
    @DisplayName("전체 재수집은 서비스가 남긴 기록을 돌려준다")
    void refreshAll() throws Exception {
      given(candleRefreshService.refreshAll())
        .willReturn(new AdminJobRun("candle-refresh-all", LocalDateTime.of(2026, 10, 1, 9, 0), 2));

      asAdmin(post(BASE + "/candles/refresh-all")).andExpect(status().isOk())
        .andExpect(jsonPath("$.published").value(2))
        .andExpect(jsonPath("$.lastRunAt").value("2026-10-01T09:00:00"));

      verify(candleRefreshService).refreshAll();
    }
  }

  @Nested
  @DisplayName("환율 수집")
  class FxCollectTests {

    private FxCollectStatus fxStatus() {
      return new FxCollectStatus(3, List.of(LocalDate.of(2026, 6, 25)), true,
        FxCollectProgress.builder().mode(FxCollectMode.MISSING)
          .startedAt(LocalDateTime.of(2026, 10, 25, 3, 0)).total(3).processed(1).filled(1).build());
    }

    @Test
    @DisplayName("상태는 빈 날 수 · 최근 빈 날 · 진행을 준다")
    void statusShape() throws Exception {
      given(fxCollectionService.status()).willReturn(fxStatus());

      asAdmin(get(BASE + "/fx/collect")).andExpect(status().isOk())
        .andExpect(jsonPath("$.missingCount").value(3))
        .andExpect(jsonPath("$.missingDates[0]").value("2026-06-25"))
        .andExpect(jsonPath("$.running").value(true))
        .andExpect(jsonPath("$.mode").value("MISSING"))
        .andExpect(jsonPath("$.processed").value(1))
        .andExpect(jsonPath("$.startedAt").value("2026-10-25T03:00:00"));
    }

    @Test
    @DisplayName("빠진 날 채우기 · 전체 받기는 202 와 상태를 주고 그 모드로 시작한다")
    void start() throws Exception {
      given(fxCollectionService.start(any())).willReturn(true);
      given(fxCollectionService.status()).willReturn(fxStatus());

      asAdmin(post(BASE + "/fx/collect").param("mode", "missing")).andExpect(status().isAccepted())
        .andExpect(jsonPath("$.running").value(true));
      asAdmin(post(BASE + "/fx/collect").param("mode", "all")).andExpect(status().isAccepted());

      verify(fxCollectionService).start(FxCollectMode.MISSING);
      verify(fxCollectionService).start(FxCollectMode.ALL);
    }

    @Test
    @DisplayName("이미 돌고 있으면 409 와 안내를 주고, 모르는 모드는 400 이고 시작하지 않는다")
    void busyOrUnknownMode() throws Exception {
      given(fxCollectionService.start(any())).willReturn(false);

      asAdmin(post(BASE + "/fx/collect").param("mode", "missing")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("FX_COLLECT_IN_PROGRESS"))
        .andExpect(jsonPath("$.detail").value("이미 환율 수집이 진행 중입니다. 끝난 뒤 다시 시도해 주세요"));
      asAdmin(post(BASE + "/fx/collect").param("mode", "everything")).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("INVALID_FX_COLLECT_MODE"));

      verify(fxCollectionService).start(FxCollectMode.MISSING);
    }

    @Test
    @DisplayName("관리자가 아니면 막고 시작하지 않는다")
    void requiresAdmin() throws Exception {
      mockMvc.perform(post(BASE + "/fx/collect")).andExpect(status().isUnauthorized());
      mockMvc.perform(post(BASE + "/fx/collect").header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
        .andExpect(status().isForbidden());

      verify(fxCollectionService, never()).start(any());
    }
  }

  @Test
  @DisplayName("보안 체인이 막은 관리자 쓰기 요청도 기록에 남긴다")
  void rejectedWrite_Audited() throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger(AdminAuditFilter.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      mockMvc.perform(post(BASE + "/assets/bulk-delete")).andExpect(status().isUnauthorized());
      mockMvc.perform(post(BASE + "/assets/bulk-delete").header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
        .andExpect(status().isForbidden());
    } finally {
      logger.detachAppender(appender);
    }

    assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
      "관리자 요청: actor=anonymous POST /api/admin/market/assets/bulk-delete status=401 보안 체인에서 막음",
      "관리자 요청: actor=user-1 POST /api/admin/market/assets/bulk-delete status=403 보안 체인에서 막음");
  }
}
