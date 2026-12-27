package com.muscat.trade.api.controller;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.domain.dto.request.TradeRequestDto;
import com.muscat.trade.domain.dto.request.TradingCapacityRequestDto;
import com.muscat.trade.domain.dto.response.TradeResponseDto;
import com.muscat.trade.domain.dto.response.TradingCapacityResponseDto;
import com.muscat.trade.domain.service.TradingCapacityService;
import com.muscat.trade.domain.service.TradingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trade")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "거래 관리", description = "주식 매수/매도 및 거래 가능 수량 계산 API")
public class TradingController {

  private final TradingService tradingService;
  private final TradingCapacityService tradingCapacityService;

  @Operation(
    summary = "주식 매수",
    description = "지정된 계좌에서 주식을 매수합니다. 체결가는 거래일의 시가 · 고가 · 저가 · 종가 또는 직접 입력한 가격입니다. "
      + "체결은 잔액 정산이 끝날 때까지 PENDING 이고, 정산되면 보유에 들어갑니다."
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "매수 성공(같은 중복 요청 키로 다시 온 주문은 처음 체결의 지금 상태)",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = TradeResponseDto.class),
        examples = @ExampleObject(
          value = """
            {
              "id": 12345,
              "symbol": "AAPL",
              "tradeType": "BUY",
              "quantity": 10,
              "price": 238.15,
              "totalAmount": 2381.50,
              "tradeDate": "2024-09-18",
              "accountId": 1,
              "status": "PENDING"
            }
            """
        )
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청, 지수 심볼, 잔액 부족 또는 중복 요청 키 모양 오류",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    ),
    @ApiResponse(
      responseCode = "404",
      description = "계좌 또는 종목을 찾을 수 없음",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    ),
    @ApiResponse(
      responseCode = "422",
      description = "같은 중복 요청 키로 다른 주문, 미래 날짜 또는 휴일",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    )
  })
  @PostMapping("/buy")
  public ResponseEntity<TradeResponseDto> buyStock(
    @Parameter(description = "JWT 토큰에서 추출되는 사용자 ID", hidden = true)
    @AuthenticationPrincipal Jwt jwt,
    @Parameter(description = "매수 요청 정보", required = true)
    @Valid @RequestBody TradeRequestDto request,
    @Parameter(description = "중복 요청 키(하루 안의 같은 키는 처음 체결 하나)")
    @RequestHeader(name = IdempotencyKey.HEADER, required = false) String idempotencyKey) {

    IdempotencyKey key = IdempotencyKey.parse(idempotencyKey, () -> new TradeException(TradeResponse.INVALID_IDEMPOTENCY_KEY));
    String userId = jwt.getSubject();

    log.info("매수 요청: userId={}, accountId={}, symbol={}, quantity={}, tradeDate={}",
      userId, request.getAccountId(), request.getSymbol(), request.getQuantity(),
      request.getTradeDate());

    TradeResponseDto trade = tradingService.placeOrder(request.toCommand(userId, TradeType.BUY, key));

    return ResponseEntity.ok(trade);
  }

  @Operation(
    summary = "주식 매도",
    description = "지정된 계좌에서 보유한 주식을 매도합니다. 체결가는 거래일의 시가 · 고가 · 저가 · 종가 또는 직접 입력한 가격입니다."
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "매도 성공(같은 중복 요청 키로 다시 온 주문은 처음 체결의 지금 상태)",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = TradeResponseDto.class),
        examples = @ExampleObject(
          value = """
            {
              "id": 12346,
              "symbol": "AAPL",
              "tradeType": "SELL",
              "quantity": 5,
              "price": 238.15,
              "totalAmount": 1190.75,
              "tradeDate": "2024-09-18",
              "accountId": 1,
              "status": "COMPLETED"
            }
            """
        )
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청, 지수 심볼, 보유 수량 부족 또는 중복 요청 키 모양 오류",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    ),
    @ApiResponse(
      responseCode = "404",
      description = "계좌 또는 종목을 찾을 수 없음",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    ),
    @ApiResponse(
      responseCode = "422",
      description = "같은 중복 요청 키로 다른 주문, 미래 날짜 또는 휴일",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    )
  })
  @PostMapping("/sell")
  public ResponseEntity<TradeResponseDto> sellStock(
    @Parameter(description = "JWT 토큰에서 추출되는 사용자 ID", hidden = true)
    @AuthenticationPrincipal Jwt jwt,
    @Parameter(description = "매도 요청 정보", required = true)
    @Valid @RequestBody TradeRequestDto request,
    @Parameter(description = "중복 요청 키(하루 안의 같은 키는 처음 체결 하나)")
    @RequestHeader(name = IdempotencyKey.HEADER, required = false) String idempotencyKey) {

    IdempotencyKey key = IdempotencyKey.parse(idempotencyKey, () -> new TradeException(TradeResponse.INVALID_IDEMPOTENCY_KEY));
    String userId = jwt.getSubject();

    log.info("매도 요청: userId={}, accountId={}, symbol={}, quantity={}, tradeDate={}",
      userId, request.getAccountId(), request.getSymbol(), request.getQuantity(),
      request.getTradeDate());

    TradeResponseDto trade = tradingService.placeOrder(request.toCommand(userId, TradeType.SELL, key));

    return ResponseEntity.ok(trade);
  }


  @Operation(
    summary = "매수 가능 수량 계산",
    description = "현재 계좌 잔액으로 매수 가능한 주식 수량을 계산합니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "매수 가능 수량 계산 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = TradingCapacityResponseDto.class),
        examples = @ExampleObject(
          value = """
            {
              "symbol": "AAPL",
              "currentPrice": 238.15,
              "availableQuantity": 42,
              "totalAmount": 10002.30,
              "accountBalance": 10000.00,
              "tradeDate": "2024-09-18"
            }
            """
        )
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    ),
    @ApiResponse(
      responseCode = "404",
      description = "계좌 또는 종목을 찾을 수 없음",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    )
  })
  @PostMapping("/can-buy")
  public ResponseEntity<TradingCapacityResponseDto> calculateBuyingCapacity(
    @Parameter(description = "JWT 토큰에서 추출되는 사용자 ID", hidden = true)
    @AuthenticationPrincipal Jwt jwt,
    @Parameter(description = "매수 가능 수량 계산 요청 정보", required = true)
    @Valid @RequestBody TradingCapacityRequestDto request) {

    String userId = jwt.getSubject();

    log.info("매수 가능 수량 계산 요청: userId={}, accountId={}, symbol={}, tradeDate={}",
      userId, request.getAccountId(), request.getSymbol(), request.getTradeDate());

    TradingCapacityResponseDto result = tradingCapacityService.calculateBuyingCapacity(userId, request);

    return ResponseEntity.ok(result);
  }

  @Operation(
    summary = "매도 가능 수량 계산",
    description = "현재 보유한 주식 중 매도 가능한 수량을 계산합니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "매도 가능 수량 계산 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = TradingCapacityResponseDto.class),
        examples = @ExampleObject(
          value = """
            {
              "symbol": "AAPL",
              "currentPrice": 238.15,
              "availableQuantity": 25,
              "totalAmount": 5953.75,
              "holdingQuantity": 25,
              "tradeDate": "2024-09-18"
            }
            """
        )
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    ),
    @ApiResponse(
      responseCode = "404",
      description = "계좌 또는 종목을 찾을 수 없음",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    )
  })
  @PostMapping("/can-sell")
  public ResponseEntity<TradingCapacityResponseDto> calculateSellingCapacity(
    @Parameter(description = "JWT 토큰에서 추출되는 사용자 ID", hidden = true)
    @AuthenticationPrincipal Jwt jwt,
    @Parameter(description = "매도 가능 수량 계산 요청 정보", required = true)
    @Valid @RequestBody TradingCapacityRequestDto request) {

    String userId = jwt.getSubject();

    log.info("매도 가능 수량 계산 요청: userId={}, accountId={}, symbol={}, tradeDate={}",
      userId, request.getAccountId(), request.getSymbol(), request.getTradeDate());

    TradingCapacityResponseDto result = tradingCapacityService.calculateSellingCapacity(userId, request);

    return ResponseEntity.ok(result);
  }

}
