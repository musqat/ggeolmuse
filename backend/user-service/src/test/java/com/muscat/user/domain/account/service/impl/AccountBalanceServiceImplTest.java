package com.muscat.user.domain.account.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.commonlib.dto.FxRateDto;
import com.muscat.commonlib.dto.FxRateRangeDto;
import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeCalculationResult;
import com.muscat.user.domain.account.dto.response.OrderBalanceDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.port.MarketDataPort;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.AccountHistoryService;
import com.muscat.user.domain.account.service.support.AccountCalculator;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.account.service.support.IdempotencyGuard;
import com.muscat.user.domain.user.entity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("잔액 조회 · 입금 · 환전 · 환율 단위 테스트")
class AccountBalanceServiceImplTest {

  private static final String SUB = "kc-sub-1";

  @Mock
  private AccountRepository accountRepository;

  @Mock
  private AccountHistoryService accountHistoryService;

  @Mock
  private AccountCalculator accountCalculator;

  @Mock
  private AccountLogger accountLogger;

  @Mock
  private MarketDataPort marketDataPort;

  @Mock
  private IdempotencyGuard idempotencyGuard;

  @org.mockito.Spy
  private org.springframework.transaction.support.TransactionTemplate transactionTemplate =
    new org.springframework.transaction.support.TransactionTemplate(
      org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class));

  // 기본값이 첫 원화 100만 · 환율 1000 ~ 2000 · 대신 1350 · 허용 5% · 대신 범위 1000 ~ 1650
  @Spy
  private AppProperties appProperties = new AppProperties();

  @InjectMocks
  private AccountBalanceServiceImpl accountBalanceService;

  private Long userId;
  private Long accountId;
  private User testUser;
  private Account testAccount;

  @BeforeEach
  void setUp() {
    userId = 1L;
    accountId = 100L;

    testUser = User.builder()
      .id(userId)
      .keycloakId(SUB)
      .email("test@example.com")
      .nickname("testuser")
      .build();

    testAccount = Account.builder()
      .id(accountId)
      .user(testUser)
      .accountNumber("ACC1234567890")
      .accountName("테스트계좌")
      .balanceKrw(new BigDecimal("1000000"))
      .balanceUsd(BigDecimal.ZERO)
      .avgExchangeRate(BigDecimal.ZERO)
      .totalExchangedKrw(BigDecimal.ZERO)
      .commissionRate(new BigDecimal("0.001"))
      .build();

  }

  @Nested
  @DisplayName("KRW 입금 테스트")
  class DepositKrwTests {

    @Test
    @DisplayName("KRW 입금이 정상 처리된다")
    void depositKrw_Success() {
      // given
      BigDecimal depositAmount = new BigDecimal("500000");
      BigDecimal initialBalance = testAccount.getBalanceKrw();

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(testAccount));

      // when
      accountBalanceService.depositKrw(accountId, userId, depositAmount);

      // then
      assertThat(testAccount.getBalanceKrw())
        .isEqualByComparingTo(initialBalance.add(depositAmount));

      verify(accountHistoryService).createDepositHistory(
        eq(accountId), eq(depositAmount), eq("KRW"), anyString(), anyString());
      verify(accountLogger).logKrwDeposit(eq(accountId), eq(depositAmount), anyString());
    }

    @Test
    @DisplayName("계좌가 없으면 예외가 발생한다")
    void depositKrw_AccountNotFound_ThrowsException() {
      // given
      BigDecimal depositAmount = new BigDecimal("500000");

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() ->
        accountBalanceService.depositKrw(accountId, userId, depositAmount)
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
    }
  }

  @Nested
  @DisplayName("중복 요청 키가 트랜잭션 안에서 부딪힘")
  class IdempotencyConflictTests {

    private final IdempotencyKey key = new IdempotencyKey("3f2b8c1e-9d4a-4e6f-8a7b-1c2d3e4f5a6b");
    private final BigDecimal amount = new BigDecimal("500000");

    @Test
    @DisplayName("다른 요청이 같은 키를 먼저 커밋했으면 그 결과로 보고 잔액을 건드리지 않는다")
    void claimConflict_OtherRequestCommitted_TreatedAsDone() {
      String fingerprint = IdempotencyKey.fingerprint("DEPOSIT_KRW", accountId, amount);
      given(idempotencyGuard.isDone(userId, key, fingerprint)).willReturn(false, true);
      doThrow(new DataIntegrityViolationException("uk_idempotency_keys_user_key"))
        .when(idempotencyGuard).claim(userId, key, fingerprint);

      accountBalanceService.depositKrw(accountId, userId, amount, key);

      verify(accountRepository, never()).findByIdAndUserIdWithLock(any(), any());
    }

    @Test
    @DisplayName("키 기록이 없는 제약 위반은 그대로 낸다")
    void constraintViolation_WithoutRecord_Rethrown() {
      String fingerprint = IdempotencyKey.fingerprint("DEPOSIT_KRW", accountId, amount);
      given(idempotencyGuard.isDone(userId, key, fingerprint)).willReturn(false, false);
      doThrow(new DataIntegrityViolationException("ux_acct_hist_reference"))
        .when(idempotencyGuard).claim(userId, key, fingerprint);

      assertThatThrownBy(() -> accountBalanceService.depositKrw(accountId, userId, amount, key))
        .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("키가 없으면 키 기록을 보지 않는다")
    void noKey_GuardUntouched() {
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.of(testAccount));

      accountBalanceService.depositKrw(accountId, userId, amount, null);

      verifyNoInteractions(idempotencyGuard);
    }
  }

  @Nested
  @DisplayName("환전 테스트")
  class ExchangeTests {

    @Test
    @DisplayName("KRW to USD 환전이 정상 처리된다")
    void exchangeKrwToUsd_Success() {
      // given
      BigDecimal krwAmount = new BigDecimal("1000000");
      BigDecimal exchangeRate = new BigDecimal("1300.00"); // 소수점 2자리
      BigDecimal expectedUsd = krwAmount.divide(exchangeRate, 2, java.math.RoundingMode.HALF_UP);

      ExchangeCalculationResult calculation = new ExchangeCalculationResult(
        krwAmount,              // requestAmount
        exchangeRate,           // exchangeRate
        "KRW",                  // fromCurrency
        "USD",                  // toCurrency
        expectedUsd,            // beforeCommissionAmount
        BigDecimal.ZERO,        // commissionAmount
        expectedUsd             // finalAmount
      );

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(testAccount));
      doNothing().when(accountCalculator).validateExchangeRequest(testAccount, krwAmount, "KRW");
      // any()를 사용하여 반올림된 exchangeRate도 매칭
      given(accountCalculator.calculateExchangeWithCommission(
        eq(testAccount), eq(krwAmount), eq("KRW"), eq("USD"), any(BigDecimal.class)))
        .willReturn(calculation);
      given(accountCalculator.calculateNewAverageRate(eq(testAccount), eq(krwAmount),
        any(BigDecimal.class)))
        .willReturn(exchangeRate);

      // when
      accountBalanceService.exchangeKrwToUsd(accountId, userId, krwAmount, exchangeRate);

      // then
      assertThat(testAccount.getBalanceKrw()).isLessThan(new BigDecimal("1000000"));
      assertThat(testAccount.getBalanceUsd()).isGreaterThan(BigDecimal.ZERO);
      assertThat(testAccount.getAvgExchangeRate()).isEqualByComparingTo(exchangeRate);
      assertThat(testAccount.getTotalExchangedKrw()).isEqualByComparingTo(krwAmount);
      assertThat(testAccount.getTotalExchangedUsd()).isEqualByComparingTo(expectedUsd);

      verify(accountHistoryService).createExchangeHistory(
        eq(accountId), eq("KRW"), eq("USD"), any(), any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("잔액이 부족하면 예외가 발생한다")
    void exchangeKrwToUsd_InsufficientBalance_ThrowsException() {
      // given
      BigDecimal krwAmount = new BigDecimal("2000000"); // 초과 금액
      BigDecimal exchangeRate = new BigDecimal("1300");

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(testAccount));
      doThrow(new AccountException(AccountResponse.INSUFFICIENT_BALANCE))
        .when(accountCalculator).validateExchangeRequest(testAccount, krwAmount, "KRW");

      // when & then
      assertThatThrownBy(() ->
        accountBalanceService.exchangeKrwToUsd(accountId, userId, krwAmount, exchangeRate)
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INSUFFICIENT_BALANCE.getMessage());
    }
  }

  @Nested
  @DisplayName("환율 조회 테스트")
  class GetExchangeRateTests {

    @Test
    @DisplayName("정상적으로 최신 환율을 조회한다")
    void getCurrentExchangeRate_Success() {
      // given
      FxRateDto fxRate = new FxRateDto(LocalDate.now(), new BigDecimal("1320.50"), "KOREAEXIM");

      given(marketDataPort.getLatestFxRate()).willReturn(fxRate);

      // when
      BigDecimal rate = accountBalanceService.getCurrentExchangeRate();

      // then
      assertThat(rate).isEqualByComparingTo(new BigDecimal("1320.50"));
      verify(marketDataPort).getLatestFxRate();
    }

    @Test
    @DisplayName("환율을 못 받으면 고정 환율 대신 환율 서비스 오류를 낸다")
    void getCurrentExchangeRate_Failure_Throws() {
      // given
      given(marketDataPort.getLatestFxRate())
        .willThrow(new RuntimeException("Service unavailable"));

      // when & then
      assertThatThrownBy(() -> accountBalanceService.getCurrentExchangeRate())
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.EXCHANGE_RATE_SERVICE_ERROR.getMessage());
    }

    @Test
    @DisplayName("시세 서비스가 환율을 비워 주면(재시도까지 실패) 환율 서비스 오류를 낸다")
    void getCurrentExchangeRate_NoRate_Throws() {
      // given
      given(marketDataPort.getLatestFxRate()).willReturn(null);

      // when & then
      assertThatThrownBy(() -> accountBalanceService.getCurrentExchangeRate())
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.EXCHANGE_RATE_SERVICE_ERROR.getMessage());
    }

    @Test
    @DisplayName("받은 환율이 정상 범위 밖이면 고정 환율 대신 환율 서비스 오류를 낸다")
    void getCurrentExchangeRate_AbnormalRate_Throws() {
      // given
      FxRateDto fxRate = new FxRateDto(LocalDate.now(), new BigDecimal("5000"), "KOREAEXIM"); // 비정상

      given(marketDataPort.getLatestFxRate()).willReturn(fxRate);

      // when & then
      assertThatThrownBy(() -> accountBalanceService.getCurrentExchangeRate())
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.EXCHANGE_RATE_SERVICE_ERROR.getMessage());
      verify(accountLogger).logAbnormalExchangeRate(any(BigDecimal.class), anyString());
    }

    @Test
    @DisplayName("잔액 화면의 원화 환산은 환율을 못 받아도 고정 환율로 보여 준다")
    void getAccountBalance_RateFailure_UsesFallbackForDisplay() {
      // given
      given(accountRepository.findByIdAndUserId(accountId, userId)).willReturn(Optional.of(testAccount));
      given(marketDataPort.getLatestFxRate())
        .willThrow(new RuntimeException("Service unavailable"));

      // when
      BalanceResponseDto result = accountBalanceService.getAccountBalance(accountId, userId);

      // then
      assertThat(result).isNotNull();
      verify(accountLogger).logExchangeRateFallback(any(BigDecimal.class), anyString());
    }
  }

  @Nested
  @DisplayName("환전 환율 범위 (저장된 환율 최저 −5% ~ 최고 +5%)")
  class ExchangeRateRangeTests {

    // 최저 1053.37 · 최고 1554.40 → ×0.95 · ×1.05 = 1000.70 · 1632.12 → 최저 내림 · 최고 올림으로 1000 ~ 1633
    @BeforeEach
    void storedRange() {
      given(marketDataPort.getFxRateRange()).willReturn(new FxRateRangeDto(
        new BigDecimal("1053.37"), LocalDate.of(2018, 4, 3), new BigDecimal("1554.40"), LocalDate.of(2026, 7, 2)));
    }

    @Test
    @DisplayName("범위 밖이거나 비면 계좌를 보기 전에 환율 오류로 거절한다")
    void outOfRange_RejectedBeforeAccountLookup() {
      for (String rate : new String[]{"1", "999.99", "1633.01"}) {
        assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal(rate)))
          .isInstanceOf(AccountException.class)
          .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);
        assertThatThrownBy(() -> accountBalanceService.exchangeUsdToKrw(accountId, userId, new BigDecimal("10"), new BigDecimal(rate)))
          .isInstanceOf(AccountException.class)
          .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);
      }
      assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), null))
        .isInstanceOf(AccountException.class);
      verify(accountRepository, never()).findByIdAndUserIdWithLock(any(), any());
    }

    @Test
    @DisplayName("경계값과 역대 최고를 넘은 새 환율(1600)은 통과해 계좌 조회로 넘어간다")
    void insideRange_PassesToAccountLookup() {
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.empty());

      for (String rate : new String[]{"1000", "1633", "1600"}) {
        assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal(rate)))
          .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
        assertThatThrownBy(() -> accountBalanceService.exchangeUsdToKrw(accountId, userId, new BigDecimal("10"), new BigDecimal(rate)))
          .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
      }
    }

    @Test
    @DisplayName("환전 창에 보여 줄 범위도 같은 정수 범위다")
    void range_IsIntegerRange() {
      assertThat(accountBalanceService.getExchangeRateRange())
        .isEqualTo(new com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto(new BigDecimal("1000"), new BigDecimal("1633")));
    }

    @Test
    @DisplayName("범위를 못 받으면 설정의 대체 범위(1000 ~ 1650)로 본다")
    void rangeUnavailable_UsesFallbackRange() {
      given(marketDataPort.getFxRateRange()).willReturn(null);
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.empty());

      assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal("999.99")))
        .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);
      assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal("1650")))
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
    }
  }

  @Nested
  @DisplayName("USD 환전 테스트")
  class ExchangeUsdToKrwTests {

    @Test
    @DisplayName("USD to KRW 환전이 정상 처리된다")
    void exchangeUsdToKrw_Success() {
      // given
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("1000.00"));
      BigDecimal usdAmount = new BigDecimal("500.00");
      BigDecimal exchangeRate = new BigDecimal("1300.00");
      BigDecimal expectedKrw = usdAmount.multiply(exchangeRate);

      ExchangeCalculationResult calculation = new ExchangeCalculationResult(
        usdAmount,              // requestAmount
        exchangeRate,           // exchangeRate
        "USD",                  // fromCurrency
        "KRW",                  // toCurrency
        expectedKrw,            // beforeCommissionAmount
        BigDecimal.ZERO,        // commissionAmount
        expectedKrw             // finalAmount
      );

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(testAccount));
      doNothing().when(accountCalculator).validateExchangeRequest(testAccount, usdAmount, "USD");
      given(accountCalculator.calculateExchangeWithCommission(
        eq(testAccount), eq(usdAmount), eq("USD"), eq("KRW"), any(BigDecimal.class)))
        .willReturn(calculation);

      // when
      accountBalanceService.exchangeUsdToKrw(accountId, userId, usdAmount, exchangeRate);

      // then
      assertThat(testAccount.getBalanceUsd()).isLessThan(new BigDecimal("1000.00"));
      assertThat(testAccount.getBalanceKrw()).isGreaterThan(BigDecimal.ZERO);

      verify(accountHistoryService).createExchangeHistory(
        eq(accountId), eq("USD"), eq("KRW"), any(), any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("USD 잔액이 0이 되면 평균환율이 리셋된다")
    void exchangeUsdToKrw_AllUsd_ResetsAvgRate() {
      // given
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("1000.00"));
      ReflectionTestUtils.setField(testAccount, "avgExchangeRate", new BigDecimal("1300.00"));
      ReflectionTestUtils.setField(testAccount, "totalExchangedKrw", new BigDecimal("1300000"));
      ReflectionTestUtils.setField(testAccount, "totalExchangedUsd", new BigDecimal("1000.00"));
      BigDecimal usdAmount = new BigDecimal("1000.00"); // 전액 환전
      BigDecimal exchangeRate = new BigDecimal("1300.00");

      ExchangeCalculationResult calculation = new ExchangeCalculationResult(
        usdAmount, exchangeRate, "USD", "KRW",
        usdAmount.multiply(exchangeRate), BigDecimal.ZERO,
        usdAmount.multiply(exchangeRate)
      );

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(testAccount));
      doNothing().when(accountCalculator).validateExchangeRequest(testAccount, usdAmount, "USD");
      given(accountCalculator.calculateExchangeWithCommission(
        eq(testAccount), eq(usdAmount), eq("USD"), eq("KRW"), any(BigDecimal.class)))
        .willReturn(calculation);

      // when
      accountBalanceService.exchangeUsdToKrw(accountId, userId, usdAmount, exchangeRate);

      // then
      assertThat(testAccount.getAvgExchangeRate()).isEqualByComparingTo(BigDecimal.ZERO);
      assertThat(testAccount.getTotalExchangedKrw()).isEqualByComparingTo(BigDecimal.ZERO);
      assertThat(testAccount.getTotalExchangedUsd()).isEqualByComparingTo(BigDecimal.ZERO);
    }
  }

  @Nested
  @DisplayName("잔액 조회 테스트")
  class GetAccountBalanceTests {

    @Test
    @DisplayName("계좌 잔액을 조회한다")
    void getAccountBalance_Success() {
      // given
      BigDecimal currentRate = new BigDecimal("1320.00");
      FxRateDto fxRate = new FxRateDto(LocalDate.now(), currentRate, "KOREAEXIM");

      given(accountRepository.findByIdAndUserId(accountId, userId))
        .willReturn(Optional.of(testAccount));
      given(marketDataPort.getLatestFxRate()).willReturn(fxRate);

      // when
      BalanceResponseDto result = accountBalanceService.getAccountBalance(accountId, userId);

      // then
      assertThat(result).isNotNull();
      verify(marketDataPort).getLatestFxRate();
    }

    @Test
    @DisplayName("계좌가 없으면 예외가 발생한다")
    void getAccountBalance_AccountNotFound_ThrowsException() {
      // given
      given(accountRepository.findByIdAndUserId(accountId, userId))
        .willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() ->
        accountBalanceService.getAccountBalance(accountId, userId)
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
    }

    @Test
    @DisplayName("주문용 잔액은 환율을 조회하지 않고 달러 잔액 · 수수료율 · 슬리피지율을 돌려준다")
    void getOrderBalance_WithoutExchangeRate() {
      given(accountRepository.findByIdAndUserId(accountId, userId)).willReturn(Optional.of(testAccount));

      OrderBalanceDto result = accountBalanceService.getOrderBalance(accountId, userId);

      assertThat(result.balanceUsd()).isEqualByComparingTo(testAccount.getBalanceUsd());
      assertThat(result.commissionRate()).isEqualByComparingTo(testAccount.getCommissionRate());
      assertThat(result.slippageRate()).isEqualByComparingTo(testAccount.getSlippageRate());
      verifyNoInteractions(marketDataPort);
    }

    @Test
    @DisplayName("주문용 잔액도 남의 계좌거나 없는 계좌면 계좌 없음 예외가 난다")
    void getOrderBalance_AccountNotFound_ThrowsException() {
      given(accountRepository.findByIdAndUserId(accountId, userId)).willReturn(Optional.empty());

      assertThatThrownBy(() -> accountBalanceService.getOrderBalance(accountId, userId))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
    }
  }

  @Nested
  @DisplayName("실패 · 경계 경로")
  class FailureAndBoundaryTests {

    // Amounts.validateSufficientBalance 가 내는 예외
    private BusinessException insufficient() {
      return new BusinessException(CommonResponse.INSUFFICIENT_BALANCE);
    }

    private void lockedAccount() {
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.of(testAccount));
    }

    @Test
    @DisplayName("원화 → 달러 잔액 부족은 감사 로그를 남기고 잔액 · 이력을 건드리지 않는다")
    void krwToUsd_Insufficient_LogsAndChangesNothing() {
      lockedAccount();
      BigDecimal amount = new BigDecimal("2000000");
      doThrow(insufficient()).when(accountCalculator).validateExchangeRequest(testAccount, amount, "KRW");

      assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, amount, new BigDecimal("1300")))
        .isInstanceOf(BusinessException.class);

      verify(accountLogger).logInsufficientBalance(accountId, "KRW", amount, new BigDecimal("1000000"));
      assertThat(testAccount.getBalanceKrw()).isEqualByComparingTo("1000000");
      verifyNoInteractions(accountHistoryService);
    }

    @Test
    @DisplayName("달러 → 원화 잔액 부족도 감사 로그를 남긴다")
    void usdToKrw_Insufficient_Logs() {
      lockedAccount();
      BigDecimal amount = new BigDecimal("100");
      doThrow(insufficient()).when(accountCalculator).validateExchangeRequest(testAccount, amount, "USD");

      assertThatThrownBy(() -> accountBalanceService.exchangeUsdToKrw(accountId, userId, amount, new BigDecimal("1300")))
        .isInstanceOf(BusinessException.class);

      verify(accountLogger).logInsufficientBalance(accountId, "USD", amount, BigDecimal.ZERO);
      verifyNoInteractions(accountHistoryService);
    }

    @Test
    @DisplayName("잔액 부족이 아닌 검증 실패(최소 금액 등)는 잔액 부족 로그를 남기지 않는다")
    void otherValidationFailure_NoInsufficientLog() {
      lockedAccount();
      BigDecimal amount = new BigDecimal("100");
      doThrow(new BusinessException(CommonResponse.INSUFFICIENT_AMOUNT))
        .when(accountCalculator).validateExchangeRequest(testAccount, amount, "KRW");

      assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, amount, new BigDecimal("1300")))
        .isInstanceOf(BusinessException.class);

      verify(accountLogger, never()).logInsufficientBalance(any(), any(), any(), any());
    }

    @Test
    @DisplayName("범위 밖 환율은 계좌를 잠그기 전에 막는다")
    void rateOutOfRange_RejectedBeforeLock() {
      assertThatThrownBy(() -> accountBalanceService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), BigDecimal.ONE))
        .isInstanceOf(AccountException.class)
        .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);

      verify(accountRepository, never()).findByIdAndUserIdWithLock(any(), any());
    }

    @Test
    @DisplayName("5천만 원을 넘는 입금만 대량 거래로 기록한다")
    void largeDeposit_Logged() {
      lockedAccount();

      accountBalanceService.depositKrw(accountId, userId, new BigDecimal("10000"));
      accountBalanceService.depositKrw(accountId, userId, new BigDecimal("60000000"));

      verify(accountLogger).logLargeTransaction(eq(accountId), eq("KRW_DEPOSIT"),
        argThat(amount -> amount.compareTo(new BigDecimal("60000000")) == 0), eq("KRW"));
      verify(accountLogger, times(1)).logLargeTransaction(any(), any(), any(), any());
    }
  }
}
