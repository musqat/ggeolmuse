package com.muscat.user.domain.account.controller;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;
import static com.muscat.user.common.enums.type.CurrencyType.USD;

import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.config.security.AuthUtil;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.dto.request.ExchangeRequestDto;
import com.muscat.user.domain.account.dto.request.KrwDepositRequestDto;
import com.muscat.user.domain.account.dto.response.AccountResponseDto;
import com.muscat.user.domain.account.dto.response.AccountSummaryDto;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.service.AccountBalanceService;
import com.muscat.user.domain.account.service.AccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Account Management", description = "계좌 관리 API")
@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
@Slf4j
@SecurityRequirement(name = "bearerAuth")
public class AccountController {

  private final AccountService accountService;
  private final AccountBalanceService accountBalanceService;
  private final AuthUtil authUtil;

  @Operation(summary = "계좌 생성", description = "새로운 계좌를 생성합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "201", description = "계좌 생성 성공"),
    @ApiResponse(responseCode = "400", description = "잘못된 요청"),
    @ApiResponse(responseCode = "401", description = "인증 실패")
  })
  @PostMapping
  public ResponseEntity<AccountResponseDto> createAccount(
    @Valid @RequestBody CreateAccountRequestDto request,
    @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {

    Long userId = authUtil.requireUserId(jwt);
    Account account = accountService.createAccount(userId, request);

    log.info("계좌 생성 요청: 사용자={}, 계좌명={}", userId, request.getAccountName());

    AccountResponseDto accountDto = AccountResponseDto.from(account);
    return ResponseEntity.status(201).body(accountDto);
  }

  @Operation(summary = "계좌 목록 조회", description = "사용자의 모든 계좌 목록을 조회합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "조회 성공"),
    @ApiResponse(responseCode = "401", description = "인증 실패")
  })
  @GetMapping
  public ResponseEntity<List<AccountSummaryDto>> getUserAccounts(
    @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {

    Long userId = authUtil.requireUserId(jwt);
    List<Account> accounts = accountService.getUserAccounts(userId);
    List<AccountSummaryDto> accountDtos = accounts.stream()
      .map(AccountSummaryDto::from)
      .toList();

    return ResponseEntity.ok(accountDtos);
  }

  @Operation(summary = "계좌 삭제", description = "계좌와 거래 내역을 삭제합니다. 잔액이 남아 있어도 삭제합니다.")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "삭제 성공"),
    @ApiResponse(responseCode = "403", description = "권한 없음"),
    @ApiResponse(responseCode = "404", description = "계좌를 찾을 수 없음"),
    @ApiResponse(responseCode = "401", description = "인증 실패")
  })
  @DeleteMapping("/{accountId}")
  public ResponseEntity<Void> deleteAccount(
    @Parameter(description = "계좌 ID") @PathVariable Long accountId,
    @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {

    Long userId = authUtil.requireUserId(jwt);
    accountService.deleteAccount(accountId, userId);

    log.info("계좌 삭제 요청: 사용자={}, 계좌={}", userId, accountId);

    return ResponseEntity.ok().build();
  }

  @Operation(summary = "계좌 잔액 조회", description = "특정 계좌의 잔액을 조회합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "조회 성공"),
    @ApiResponse(responseCode = "404", description = "계좌를 찾을 수 없음"),
    @ApiResponse(responseCode = "401", description = "인증 실패")
  })
  @GetMapping("/{accountId}/balance")
  public ResponseEntity<BalanceResponseDto> getAccountBalance(
    @Parameter(description = "계좌 ID") @PathVariable Long accountId,
    @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {

    Long userId = authUtil.requireUserId(jwt);
    BalanceResponseDto balance = accountBalanceService.getAccountBalance(accountId, userId);

    return ResponseEntity.ok(balance);
  }

  @Operation(summary = "KRW 입금", description = "계좌에 한국원을 입금합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "입금 성공(같은 중복 요청 키로 다시 온 요청도 200)"),
    @ApiResponse(responseCode = "400", description = "잘못된 요청 또는 중복 요청 키 모양 오류"),
    @ApiResponse(responseCode = "404", description = "계좌를 찾을 수 없음"),
    @ApiResponse(responseCode = "401", description = "인증 실패"),
    @ApiResponse(responseCode = "422", description = "같은 중복 요청 키로 다른 요청")
  })
  @PostMapping("/{accountId}/deposit")
  public ResponseEntity<Void> depositKrw(
    @Parameter(description = "계좌 ID") @PathVariable Long accountId,
    @Valid @RequestBody KrwDepositRequestDto request,
    @Parameter(description = "중복 요청 키(하루 안의 같은 키는 한 번만 처리)")
    @RequestHeader(name = IdempotencyKey.HEADER, required = false) String idempotencyKey,
    @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {

    IdempotencyKey key = IdempotencyKey.parse(idempotencyKey, () -> new AccountException(AccountResponse.INVALID_IDEMPOTENCY_KEY));
    Long userId = authUtil.requireUserId(jwt);
    accountBalanceService.depositKrw(accountId, userId, request.getKrwAmount(), key);

    log.info("KRW 입금 요청: 사용자={}, 계좌={}, 금액={}원",
      userId, accountId, request.getKrwAmount());

    return ResponseEntity.ok().build();
  }

  @Operation(summary = "환전", description = "KRW와 USD 간 환전을 수행합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "환전 성공(같은 중복 요청 키로 다시 온 요청도 200)"),
    @ApiResponse(responseCode = "400", description = "잘못된 요청, 지원하지 않는 통화 또는 중복 요청 키 모양 오류"),
    @ApiResponse(responseCode = "404", description = "계좌를 찾을 수 없음"),
    @ApiResponse(responseCode = "401", description = "인증 실패"),
    @ApiResponse(responseCode = "422", description = "같은 중복 요청 키로 다른 요청")
  })
  @PostMapping("/{accountId}/exchange")
  public ResponseEntity<Void> exchangeCurrency(
    @Parameter(description = "계좌 ID") @PathVariable Long accountId,
    @Valid @RequestBody ExchangeRequestDto request,
    @Parameter(description = "중복 요청 키(하루 안의 같은 키는 한 번만 처리)")
    @RequestHeader(name = IdempotencyKey.HEADER, required = false) String idempotencyKey,
    @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {

    IdempotencyKey key = IdempotencyKey.parse(idempotencyKey, () -> new AccountException(AccountResponse.INVALID_IDEMPOTENCY_KEY));
    Long userId = authUtil.requireUserId(jwt);

    if (KRW.is(request.getFromCurrency()) && USD.is(request.getToCurrency())) {
      accountBalanceService.exchangeKrwToUsd(accountId, userId, request.getOriginalAmount(),
        request.getExchangeRate(), key);
    } else if (USD.is(request.getFromCurrency()) && KRW.is(request.getToCurrency())) {
      accountBalanceService.exchangeUsdToKrw(accountId, userId, request.getOriginalAmount(),
        request.getExchangeRate(), key);
    } else {
      throw new AccountException(AccountResponse.INVALID_CURRENCY);
    }

    log.info("환전 요청: 사용자={}, 계좌={}, {} {} → {} (환율: {})",
      userId, accountId, request.getOriginalAmount(), request.getFromCurrency(),
      request.getToCurrency(), request.getExchangeRate());

    return ResponseEntity.ok().build();
  }

  @Operation(summary = "현재 환율 조회", description = "실시간 USD/KRW 환율을 조회합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "환율 조회 성공"),
    @ApiResponse(responseCode = "503", description = "외부 서비스 연결 실패")
  })
  @GetMapping("/exchange-rates/current")
  public ResponseEntity<BigDecimal> getCurrentExchangeRate() {
    log.debug("현재 환율 조회 요청");

    BigDecimal currentRate = accountBalanceService.getCurrentExchangeRate();

    return ResponseEntity.ok(currentRate);
  }

  @Operation(summary = "환전 가능 환율 범위", description = "환전에 쓸 수 있는 환율 범위(저장된 환율의 최저 −5% ~ 최고 +5%)를 조회합니다")
  @ApiResponses(value = {
    @ApiResponse(responseCode = "200", description = "범위 조회 성공")
  })
  @GetMapping("/exchange-rates/range")
  public ResponseEntity<ExchangeRateRangeDto> getExchangeRateRange() {
    return ResponseEntity.ok(accountBalanceService.getExchangeRateRange());
  }
}
