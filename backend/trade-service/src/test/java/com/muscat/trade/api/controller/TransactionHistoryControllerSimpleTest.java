package com.muscat.trade.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.response.DividendResponseDto;
import com.muscat.trade.domain.dto.response.TransactionHistoryItem;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.repository.TradeRepository;
import com.muscat.trade.domain.service.DividendService;
import com.muscat.trade.domain.service.impl.TransactionHistoryServiceImpl;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("TransactionHistoryController 단위 테스트")
class TransactionHistoryControllerSimpleTest {

  private static final ObjectMapper MAPPER = JsonMapper.builder().findAndAddModules()
    .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS, DeserializationFeature.USE_LONG_FOR_INTS)
    .build();

  @Mock
  private TradeRepository tradeRepository;

  @Mock
  private DividendService dividendService;

  private TransactionHistoryController transactionHistoryController;

  private Jwt mockJwt;

  @BeforeEach
  void setUp() {
    transactionHistoryController = new TransactionHistoryController(
      new TransactionHistoryServiceImpl(tradeRepository, dividendService));
    mockJwt = Jwt.withTokenValue("token")
      .header("alg", "none")
      .subject("test-user-123")
      .build();
  }

  @Test
  @DisplayName("거래 내역 조회 - 매수/매도만")
  void getTransactionHistory_OnlyTrades_ReturnsHistory() {
    // Given
    Trade buyTrade = Trade.builder()
      .id(1L)
      .userId("test-user-123")
      .accountId(1L)
      .symbol("AAPL")
      .tradeType(TradeType.BUY)
      .quantity(new BigDecimal("10"))
      .price(new BigDecimal("150.00"))
      .totalAmount(new BigDecimal("1500.00"))
      .fee(new BigDecimal("1.50"))
      .tradeDate(LocalDate.of(2024, 1, 15))
      .executedAt(LocalDateTime.of(2024, 1, 15, 10, 30))
      .build();

    when(
      tradeRepository.findByUserIdOrderByExecutedAtDesc(eq("test-user-123"), any(Pageable.class)))
      .thenReturn(new PageImpl<>(List.of(buyTrade)));

    when(dividendService.getUserDividends(eq("test-user-123")))
      .thenReturn(List.of());

    // When
    ResponseEntity<List<TransactionHistoryItem>> response = transactionHistoryController.getTransactionHistory(
      mockJwt);

    // Then
    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(json(response.getBody())).hasSize(1);
    assertThat(json(response.getBody()).get(0).get("type")).isEqualTo("BUY");
    assertThat(json(response.getBody()).get(0).get("symbol")).isEqualTo("AAPL");
    assertThat(json(response.getBody()).get(0).get("status")).isEqualTo("COMPLETED");
  }

  @Test
  @DisplayName("분할로 맞춘 체결 줄에 누적 분할 비율 · 처음 수량 · 처음 체결가 포함")
  void getTransactionHistory_SplitAdjustedTrade() {
    Trade trade = Trade.builder().id(2L).userId("test-user-123").accountId(1L).symbol("NVDA")
      .tradeType(TradeType.BUY).quantity(new BigDecimal("40")).price(new BigDecimal("100.000000"))
      .totalAmount(new BigDecimal("4000.00")).tradeDate(LocalDate.of(2024, 6, 3))
      .executedAt(LocalDateTime.of(2024, 6, 3, 10, 0)).splitRatio(new BigDecimal("4"))
      .preSplitQuantity(new BigDecimal("10")).preSplitPrice(new BigDecimal("400.00")).build();
    when(tradeRepository.findByUserIdOrderByExecutedAtDesc(eq("test-user-123"), any(Pageable.class)))
      .thenReturn(new PageImpl<>(List.of(trade)));
    when(dividendService.getUserDividends(eq("test-user-123"))).thenReturn(List.of());

    Map<String, Object> row = json(transactionHistoryController.getTransactionHistory(mockJwt).getBody()).get(0);

    assertThat(new BigDecimal(row.get("splitRatio").toString())).isEqualByComparingTo("4");
    assertThat(new BigDecimal(row.get("preSplitQuantity").toString())).isEqualByComparingTo("10");
    assertThat(new BigDecimal(row.get("preSplitPrice").toString())).isEqualByComparingTo("400");
  }

  @Test
  @DisplayName("거래 내역 조회 - 배당 포함")
  void getTransactionHistory_WithDividends_ReturnsHistory() {
    // Given
    DividendResponseDto dividend = new DividendResponseDto(
      1L,                                    // id
      1L,                                    // accountId
      "AAPL",                               // symbol
      new BigDecimal("100"),                // shares
      new BigDecimal("0.25"),               // dividendPerShare
      new BigDecimal("30.00"),              // grossAmount
      new BigDecimal("5.00"),               // taxAmount
      new BigDecimal("25.00"),              // netAmount
      LocalDate.of(2024, 1, 20),            // dividendDate
      LocalDateTime.of(2024, 1, 20, 12, 0)  // processedAt
    );

    when(
      tradeRepository.findByUserIdOrderByExecutedAtDesc(eq("test-user-123"), any(Pageable.class)))
      .thenReturn(new PageImpl<>(List.of()));

    when(dividendService.getUserDividends(eq("test-user-123")))
      .thenReturn(List.of(dividend));

    // When
    ResponseEntity<List<TransactionHistoryItem>> response = transactionHistoryController.getTransactionHistory(
      mockJwt);

    // Then
    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(json(response.getBody())).hasSize(1);
    assertThat(json(response.getBody()).get(0).get("type")).isEqualTo("DIVIDEND");
    assertThat(json(response.getBody()).get(0).get("symbol")).isEqualTo("AAPL");
    assertThat(json(response.getBody()).get(0).get("totalAmount")).isEqualTo(new BigDecimal("25.00"));
    assertThat(json(response.getBody()).get(0).get("accountId")).isEqualTo(1L);
    assertThat(json(response.getBody()).get(0)).doesNotContainKey("tradeId");
  }

  @Test
  @DisplayName("거래 내역 조회 - 빈 결과")
  void getTransactionHistory_NoData_ReturnsEmptyList() {
    // Given
    when(
      tradeRepository.findByUserIdOrderByExecutedAtDesc(eq("test-user-123"), any(Pageable.class)))
      .thenReturn(new PageImpl<>(List.of()));

    when(dividendService.getUserDividends(eq("test-user-123")))
      .thenReturn(List.of());

    // When
    ResponseEntity<List<TransactionHistoryItem>> response = transactionHistoryController.getTransactionHistory(
      mockJwt);

    // Then
    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(json(response.getBody())).isEmpty();
  }

  @Test
  @DisplayName("매매와 배당을 합쳐 거래일 최신순으로 정렬한다")
  void getTransactionHistory_SortedNewestFirst() {
    Trade older = trade(1L, LocalDate.of(2024, 1, 10));
    Trade newer = trade(2L, LocalDate.of(2024, 1, 30));
    DividendResponseDto dividend = new DividendResponseDto(1L, 1L, "AAPL", new BigDecimal("100"),
      new BigDecimal("0.25"), new BigDecimal("30.00"), new BigDecimal("5.00"), new BigDecimal("25.00"),
      LocalDate.of(2024, 1, 20), LocalDateTime.of(2024, 1, 20, 12, 0));
    when(tradeRepository.findByUserIdOrderByExecutedAtDesc(eq("test-user-123"), any(Pageable.class)))
      .thenReturn(new PageImpl<>(List.of(older, newer)));
    when(dividendService.getUserDividends(eq("test-user-123"))).thenReturn(List.of(dividend));

    List<Map<String, Object>> body = json(transactionHistoryController.getTransactionHistory(mockJwt).getBody());

    assertThat(body).extracting(t -> t.get("date"))
      .containsExactly("2024-01-30", "2024-01-20", "2024-01-10");
    assertThat(body).extracting(t -> t.get("type")).containsExactly("BUY", "DIVIDEND", "BUY");
  }

  @Test
  @DisplayName("매매 · 배당 한 줄의 JSON 칸은 프론트 거래 내역 타입과 같고 배당에는 체결 칸이 없다")
  void jsonKeysPerKind() {
    DividendResponseDto dividend = new DividendResponseDto(1L, 1L, "AAPL", new BigDecimal("100"),
      new BigDecimal("0.25"), new BigDecimal("30.00"), new BigDecimal("5.00"), new BigDecimal("25.00"),
      LocalDate.of(2024, 1, 20), LocalDateTime.of(2024, 1, 20, 12, 0));
    when(tradeRepository.findByUserIdOrderByExecutedAtDesc(eq("test-user-123"), any(Pageable.class)))
      .thenReturn(new PageImpl<>(List.of(trade(1L, LocalDate.of(2024, 1, 30)))));
    when(dividendService.getUserDividends(eq("test-user-123"))).thenReturn(List.of(dividend));

    List<Map<String, Object>> body = json(transactionHistoryController.getTransactionHistory(mockJwt).getBody());

    assertThat(body.get(0)).containsOnlyKeys("type", "tradeId", "accountId", "symbol", "quantity", "price",
      "totalAmount", "fee", "date", "executedAt", "status", "cancelReason", "splitRatio", "preSplitQuantity",
      "preSplitPrice");
    assertThat(body.get(1)).containsOnlyKeys("type", "accountId", "symbol", "quantity", "price", "totalAmount",
      "grossAmount", "taxAmount", "fee", "date", "executedAt", "dividendPerShare", "shares");
    assertThat(body.get(1)).containsEntry("quantity", null).containsEntry("grossAmount", new BigDecimal("30.00"));
  }

  // 응답이 나가는 JSON 그대로(날짜는 문자열)
  private static List<Map<String, Object>> json(List<TransactionHistoryItem> items) {
    return MAPPER.convertValue(items, new TypeReference<>() {});
  }

  private static Trade trade(long id, LocalDate tradeDate) {
    return Trade.builder().id(id).userId("test-user-123").accountId(1L).symbol("AAPL").tradeType(TradeType.BUY)
      .quantity(BigDecimal.ONE).price(BigDecimal.TEN).totalAmount(BigDecimal.TEN).fee(BigDecimal.ZERO)
      .tradeDate(tradeDate).executedAt(tradeDate.atTime(10, 0)).build();
  }

}
