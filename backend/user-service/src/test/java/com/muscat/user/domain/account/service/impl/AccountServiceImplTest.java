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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.commonlib.dto.FxRateDto;
import com.muscat.commonlib.dto.FxRateRangeDto;
import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeCalculationResult;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.port.MarketDataPort;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.AccountHistoryService;
import com.muscat.user.domain.account.service.support.AccountCalculator;
import com.muscat.user.domain.account.service.support.AccountDeletionPublisher;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.account.service.support.IdempotencyGuard;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
@DisplayName("AccountService 단위 테스트")
class AccountServiceImplTest {

  private static final String SUB = "kc-sub-1";

  @Mock
  private AccountRepository accountRepository;

  @Mock
  private AccountHistoryRepository accountHistoryRepository;

  @Mock
  private UserRepository userRepository;

  @Mock
  private AccountHistoryService accountHistoryService;

  @Mock
  private AccountCalculator accountCalculator;

  @Mock
  private AccountLogger accountLogger;

  @Mock
  private MarketDataPort marketDataPort;

  @Mock
  private AccountDeletionPublisher accountDeletionPublisher;

  @Mock
  private com.muscat.user.domain.account.repository.DividendSettlementRepository dividendSettlementRepository;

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
  private AccountServiceImpl accountService;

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
  @DisplayName("계좌 생성 테스트")
  class CreateAccountTests {

    @Test
    @DisplayName("같은 이름 확인을 지나 동시에 저장돼 유일 제약에 걸려도 중복 계좌명으로 답한다")
    void createAccount_NameRace_Duplicate() {
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("신규계좌");
      request.setCommissionRate(new BigDecimal("0.001"));
      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(accountRepository.existsByUserIdAndAccountName(userId, "신규계좌")).willReturn(false);
      given(accountRepository.save(any(Account.class))).willAnswer(invocation -> invocation.getArgument(0));
      org.mockito.BDDMockito.willThrow(new org.springframework.dao.DataIntegrityViolationException("dup",
          new org.hibernate.exception.ConstraintViolationException("dup", new java.sql.SQLException("dup", "23505"), "ux_account_user_name")))
        .given(accountRepository).flush();

      assertThatThrownBy(() -> accountService.createAccount(userId, request))
        .isInstanceOf(AccountException.class)
        .hasFieldOrPropertyWithValue("errorCode", "DUPLICATE_ACCOUNT_NAME");
    }

    @Test
    @DisplayName("정상적으로 계좌가 생성된다")
    void createAccount_Success() {
      // given
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("신규계좌");
      request.setCommissionRate(new BigDecimal("0.001"));

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(accountRepository.existsByUserIdAndAccountName(userId, "신규계좌"))
        .willReturn(false);
      given(accountRepository.save(any(Account.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      Account result = accountService.createAccount(userId, request);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getAccountName()).isEqualTo("신규계좌");
      assertThat(result.getBalanceKrw()).isEqualByComparingTo(new BigDecimal("1000000"));
      assertThat(result.getBalanceUsd()).isEqualByComparingTo(BigDecimal.ZERO);

      verify(accountRepository).save(any(Account.class));
      verify(accountLogger).logAccountCreation(eq(userId), any(), anyString(), any(BigDecimal.class));
    }

    @Test
    @DisplayName("가입 때 만드는 기본 계좌는 이름 '기본 계좌' · 초기 원화 · 기본 수수료율 · 슬리피지율이다")
    void createDefaultAccount() {
      given(accountRepository.save(any(Account.class))).willAnswer(invocation -> invocation.getArgument(0));

      Account result = accountService.createDefaultAccount(testUser);

      assertThat(result.getUser()).isSameAs(testUser);
      assertThat(result.getAccountName()).isEqualTo("기본 계좌");
      assertThat(result.getBalanceKrw()).isEqualByComparingTo(new BigDecimal("1000000"));
      assertThat(result.getCommissionRate()).isEqualByComparingTo(Account.DEFAULT_COMMISSION_RATE);
      assertThat(result.getSlippageRate()).isEqualByComparingTo(Account.DEFAULT_SLIPPAGE_RATE);
      verify(userRepository, never()).findById(any());
    }

    @Test
    @DisplayName("요청의 슬리피지율로 계좌를 만든다")
    void createAccount_WithSlippageRate_UsesRequestedRate() {
      // given
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("신규계좌");
      request.setCommissionRate(new BigDecimal("0.001"));
      request.setSlippageRate(new BigDecimal("0.005"));

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(accountRepository.existsByUserIdAndAccountName(userId, "신규계좌"))
        .willReturn(false);
      given(accountRepository.save(any(Account.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      Account result = accountService.createAccount(userId, request);

      // then
      assertThat(result.getSlippageRate()).isEqualByComparingTo("0.005");
    }

    @Test
    @DisplayName("슬리피지율을 비우면 기본값 0.1% 로 만든다")
    void createAccount_WithoutSlippageRate_UsesDefault() {
      // given
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("신규계좌");
      request.setCommissionRate(new BigDecimal("0.001"));

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(accountRepository.existsByUserIdAndAccountName(userId, "신규계좌"))
        .willReturn(false);
      given(accountRepository.save(any(Account.class)))
        .willAnswer(invocation -> invocation.getArgument(0));

      // when
      Account result = accountService.createAccount(userId, request);

      // then
      assertThat(result.getSlippageRate()).isEqualByComparingTo("0.001");
    }

    @Test
    @DisplayName("사용자가 없으면 예외가 발생한다")
    void createAccount_UserNotFound_ThrowsException() {
      // given
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("신규계좌");
      request.setCommissionRate(new BigDecimal("0.001"));

      given(userRepository.findById(userId)).willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() ->
        accountService.createAccount(userId, request)
      ).isInstanceOf(Exception.class);

      verify(accountRepository, never()).save(any(Account.class));
    }

    @Test
    @DisplayName("중복된 계좌명이 있으면 예외가 발생한다")
    void createAccount_DuplicateName_ThrowsException() {
      // given
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("중복계좌");
      request.setCommissionRate(new BigDecimal("0.001"));

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(accountRepository.existsByUserIdAndAccountName(userId, "중복계좌"))
        .willReturn(true);

      // when & then
      assertThatThrownBy(() ->
        accountService.createAccount(userId, request)
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.DUPLICATE_ACCOUNT_NAME.getMessage());

      verify(accountRepository, never()).save(any(Account.class));
    }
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
      accountService.depositKrw(accountId, userId, depositAmount);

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
        accountService.depositKrw(accountId, userId, depositAmount)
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

      accountService.depositKrw(accountId, userId, amount, key);

      verify(accountRepository, never()).findByIdAndUserIdWithLock(any(), any());
    }

    @Test
    @DisplayName("키 기록이 없는 제약 위반은 그대로 낸다")
    void constraintViolation_WithoutRecord_Rethrown() {
      String fingerprint = IdempotencyKey.fingerprint("DEPOSIT_KRW", accountId, amount);
      given(idempotencyGuard.isDone(userId, key, fingerprint)).willReturn(false, false);
      doThrow(new DataIntegrityViolationException("ux_acct_hist_reference"))
        .when(idempotencyGuard).claim(userId, key, fingerprint);

      assertThatThrownBy(() -> accountService.depositKrw(accountId, userId, amount, key))
        .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("키가 없으면 키 기록을 보지 않는다")
    void noKey_GuardUntouched() {
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.of(testAccount));

      accountService.depositKrw(accountId, userId, amount, null);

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
      accountService.exchangeKrwToUsd(accountId, userId, krwAmount, exchangeRate);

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
        accountService.exchangeKrwToUsd(accountId, userId, krwAmount, exchangeRate)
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
      BigDecimal rate = accountService.getCurrentExchangeRate();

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
      assertThatThrownBy(() -> accountService.getCurrentExchangeRate())
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.EXCHANGE_RATE_SERVICE_ERROR.getMessage());
    }

    @Test
    @DisplayName("시세 서비스가 환율을 비워 주면(재시도까지 실패) 환율 서비스 오류를 낸다")
    void getCurrentExchangeRate_NoRate_Throws() {
      // given
      given(marketDataPort.getLatestFxRate()).willReturn(null);

      // when & then
      assertThatThrownBy(() -> accountService.getCurrentExchangeRate())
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
      assertThatThrownBy(() -> accountService.getCurrentExchangeRate())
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
      BalanceResponseDto result = accountService.getAccountBalance(accountId, userId);

      // then
      assertThat(result).isNotNull();
      verify(accountLogger).logExchangeRateFallback(any(BigDecimal.class), anyString());
    }
  }

  @Nested
  @DisplayName("계좌 삭제 테스트")
  class DeleteAccountTests {

    @Test
    @DisplayName("잔액이 없으면 계좌가 삭제된다")
    void deleteAccount_ZeroBalance_Success() {
      // given
      Account emptyAccount = Account.builder()
        .id(accountId)
        .user(testUser)
        .accountNumber("ACC1234567890")
        .accountName("빈계좌")
        .balanceKrw(BigDecimal.ZERO)
        .balanceUsd(BigDecimal.ZERO)
        .build();

      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(emptyAccount));

      // when
      accountService.deleteAccount(accountId, userId);

      // then
      verify(accountHistoryRepository).deleteByAccount(emptyAccount);
      verify(accountRepository).delete(emptyAccount);
      // 삭제 기록은 트랜잭션 안에서, 이벤트는 트랜잭션이 끝난 뒤(커넥션을 돌려준 뒤) 보냄
      org.mockito.InOrder order = org.mockito.Mockito.inOrder(accountDeletionPublisher, accountRepository, transactionTemplate);
      order.verify(accountDeletionPublisher).record(org.mockito.ArgumentMatchers.eq(emptyAccount), org.mockito.ArgumentMatchers.anyString());
      order.verify(accountRepository).delete(emptyAccount);
      order.verify(accountDeletionPublisher).publish(accountId);
      verify(transactionTemplate).executeWithoutResult(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("잔액이 있어도 계좌가 삭제된다 (로그만 기록)")
    void deleteAccount_HasBalance_StillDeletes() {
      // given - testAccount는 잔액이 있음
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId))
        .willReturn(Optional.of(testAccount));

      // when
      accountService.deleteAccount(accountId, userId);

      // then - 잔액이 있어도 삭제됨 (정책 변경)
      verify(accountHistoryRepository).deleteByAccount(testAccount);
      verify(accountRepository).delete(testAccount);
    }

    @Test
    @DisplayName("다른 사용자의 계좌는 삭제할 수 없다")
    void deleteAccount_OtherUser_ThrowsException() {
      // given
      Long otherUserId = 999L;
      given(accountRepository.findByIdAndUserIdWithLock(accountId, otherUserId))
        .willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() ->
        accountService.deleteAccount(accountId, otherUserId)
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());

      verify(accountHistoryRepository, never()).deleteByAccount(any(Account.class));
      verify(accountRepository, never()).delete(any(Account.class));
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
        assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal(rate)))
          .isInstanceOf(AccountException.class)
          .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);
        assertThatThrownBy(() -> accountService.exchangeUsdToKrw(accountId, userId, new BigDecimal("10"), new BigDecimal(rate)))
          .isInstanceOf(AccountException.class)
          .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);
      }
      assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), null))
        .isInstanceOf(AccountException.class);
      verify(accountRepository, never()).findByIdAndUserIdWithLock(any(), any());
    }

    @Test
    @DisplayName("경계값과 역대 최고를 넘은 새 환율(1600)은 통과해 계좌 조회로 넘어간다")
    void insideRange_PassesToAccountLookup() {
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.empty());

      for (String rate : new String[]{"1000", "1633", "1600"}) {
        assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal(rate)))
          .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
        assertThatThrownBy(() -> accountService.exchangeUsdToKrw(accountId, userId, new BigDecimal("10"), new BigDecimal(rate)))
          .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
      }
    }

    @Test
    @DisplayName("환전 창에 보여 줄 범위도 같은 정수 범위다")
    void range_IsIntegerRange() {
      assertThat(accountService.getExchangeRateRange())
        .isEqualTo(new com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto(new BigDecimal("1000"), new BigDecimal("1633")));
    }

    @Test
    @DisplayName("범위를 못 받으면 설정의 대체 범위(1000 ~ 1650)로 본다")
    void rangeUnavailable_UsesFallbackRange() {
      given(marketDataPort.getFxRateRange()).willReturn(null);
      given(accountRepository.findByIdAndUserIdWithLock(accountId, userId)).willReturn(Optional.empty());

      assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal("999.99")))
        .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);
      assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), new BigDecimal("1650")))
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
      accountService.exchangeUsdToKrw(accountId, userId, usdAmount, exchangeRate);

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
      accountService.exchangeUsdToKrw(accountId, userId, usdAmount, exchangeRate);

      // then
      assertThat(testAccount.getAvgExchangeRate()).isEqualByComparingTo(BigDecimal.ZERO);
      assertThat(testAccount.getTotalExchangedKrw()).isEqualByComparingTo(BigDecimal.ZERO);
      assertThat(testAccount.getTotalExchangedUsd()).isEqualByComparingTo(BigDecimal.ZERO);
    }
  }

  @Nested
  @DisplayName("계좌 목록 조회 테스트")
  class GetUserAccountsTests {

    @Test
    @DisplayName("사용자의 모든 계좌를 조회한다")
    void getUserAccounts_Success() {
      // given
      Account account2 = Account.builder()
        .id(2L)
        .user(testUser)
        .accountNumber("ACC9876543210")
        .accountName("두번째계좌")
        .build();

      given(accountRepository.findByUserIdWithUser(userId))
        .willReturn(Arrays.asList(testAccount, account2));

      // when
      List<Account> result = accountService.getUserAccounts(userId);

      // then
      assertThat(result).hasSize(2);
      assertThat(result).containsExactly(testAccount, account2);
      verify(accountRepository).findByUserIdWithUser(userId);
    }

    @Test
    @DisplayName("계좌가 없으면 빈 리스트를 반환한다")
    void getUserAccounts_NoAccounts_ReturnsEmptyList() {
      // given
      given(accountRepository.findByUserIdWithUser(userId))
        .willReturn(new ArrayList<>());

      // when
      List<Account> result = accountService.getUserAccounts(userId);

      // then
      assertThat(result).isEmpty();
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
      BalanceResponseDto result = accountService.getAccountBalance(accountId, userId);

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
        accountService.getAccountBalance(accountId, userId)
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
    }
  }

  @Nested
  @DisplayName("USD 잔액 업데이트 테스트")
  class UpdateUsdBalanceTests {

    @Test
    @DisplayName("USD 잔액이 증가한다 (매도)")
    void updateUsdBalance_Increase_Success() {
      // given
      BigDecimal sellAmount = new BigDecimal("500.00");
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("1000.00"));

      given(accountRepository.findByIdWithLock(accountId))
        .willReturn(Optional.of(testAccount));
      given(accountRepository.save(testAccount)).willReturn(testAccount);

      // when
      accountService.updateUsdBalance(accountId, userId, sellAmount, TransactionType.TRADE_SELL, "주식 매도");

      // then
      assertThat(testAccount.getBalanceUsd())
        .isEqualByComparingTo(new BigDecimal("1500.00"));
      verify(accountHistoryRepository).save(any(AccountHistory.class));
    }

    @Test
    @DisplayName("USD 잔액이 감소한다 (매수)")
    void updateUsdBalance_Decrease_Success() {
      // given
      BigDecimal buyAmount = new BigDecimal("-500.00");
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("1000.00"));

      given(accountRepository.findByIdWithLock(accountId))
        .willReturn(Optional.of(testAccount));
      given(accountRepository.save(testAccount)).willReturn(testAccount);

      // when
      accountService.updateUsdBalance(accountId, userId, buyAmount, TransactionType.TRADE_BUY, "주식 매수");

      // then
      assertThat(testAccount.getBalanceUsd())
        .isEqualByComparingTo(new BigDecimal("500.00"));
      verify(accountHistoryRepository).save(any(AccountHistory.class));
    }

    @Test
    @DisplayName("이력 종류는 넘긴 종류를 따르고 설명 문구는 보지 않는다")
    void updateUsdBalance_UsesGivenType() {
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("1000.00"));
      given(accountRepository.findByIdWithLock(accountId)).willReturn(Optional.of(testAccount));
      given(accountRepository.save(testAccount)).willReturn(testAccount);

      accountService.updateUsdBalance(accountId, userId, new BigDecimal("12.34"), TransactionType.DIVIDEND,
        "AAPL 입금");
      accountService.updateUsdBalance(accountId, userId, new BigDecimal("500.00"), TransactionType.TRADE_SELL,
        "배당금 받은 종목 매도");
      accountService.updateUsdBalance(accountId, userId, new BigDecimal("-100.00"), TransactionType.TRADE_BUY,
        "주식 매수: AAPL 1주 @ $100 (거래ID: 2)");

      ArgumentCaptor<AccountHistory> saved = ArgumentCaptor.forClass(AccountHistory.class);
      verify(accountHistoryRepository, times(3)).save(saved.capture());
      assertThat(saved.getAllValues()).extracting(AccountHistory::getTransactionType)
        .containsExactly(TransactionType.DIVIDEND, TransactionType.TRADE_SELL, TransactionType.TRADE_BUY);
    }

    @Test
    @DisplayName("잔액 부족 시 예외가 발생한다")
    void updateUsdBalance_InsufficientBalance_ThrowsException() {
      // given
      BigDecimal excessiveAmount = new BigDecimal("-2000.00");
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("1000.00"));

      given(accountRepository.findByIdWithLock(accountId))
        .willReturn(Optional.of(testAccount));

      // when & then
      assertThatThrownBy(() ->
        accountService.updateUsdBalance(accountId, userId, excessiveAmount, TransactionType.TRADE_BUY, "주식 매수")
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INSUFFICIENT_USD_BALANCE.getMessage());

      verify(accountRepository, never()).save(any(Account.class));
    }

    @Test
    @DisplayName("금액이 0이면 예외가 발생한다")
    void updateUsdBalance_ZeroAmount_ThrowsException() {
      // given
      given(accountRepository.findByIdWithLock(accountId))
        .willReturn(Optional.of(testAccount));

      // when & then
      assertThatThrownBy(() ->
        accountService.updateUsdBalance(accountId, userId, BigDecimal.ZERO, TransactionType.TRADE_BUY, "테스트")
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INVALID_DEPOSIT_AMOUNT.getMessage());
    }

    @Test
    @DisplayName("다른 사용자의 계좌는 업데이트할 수 없다")
    void updateUsdBalance_WrongUser_ThrowsException() {
      // given
      Long otherUserId = 999L;
      User otherUser = User.builder().id(otherUserId).build();
      ReflectionTestUtils.setField(testAccount, "user", otherUser);

      given(accountRepository.findByIdWithLock(accountId))
        .willReturn(Optional.of(testAccount));

      // when & then
      assertThatThrownBy(() ->
        accountService.updateUsdBalance(accountId, userId, new BigDecimal("100"), TransactionType.TRADE_SELL, "테스트")
      ).isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_ACCESS_DENIED.getMessage());
    }
  }

  @Nested
  @DisplayName("거래 완료 이벤트 처리 테스트")
  class ProcessTradeEventTests {

    // processTradeEvent 는 예외 경우만(정상 흐름은 updateUsdBalance 를 거쳐 통합 테스트 몫)

    @BeforeEach
    void subResolvesToTestUser() {
      lenient().when(userRepository.findByKeycloakId(SUB)).thenReturn(Optional.of(testUser));
    }

    @Test
    @DisplayName("잘못된 userId 형식 시 예외 발생")
    void processTradeEvent_InvalidUserId_ThrowsException() {
      // given
      com.muscat.messaging.event.TradeCompletedEvent event =
        com.muscat.messaging.event.TradeCompletedEvent.builder()
          .userId("invalid-user-id")
          .tradeId(3L)
          .symbol("TSLA")
          .tradeType(TradeCompletedEvent.TradeType.BUY)
          .quantity(new BigDecimal("1"))
          .price(new BigDecimal("800.00"))
          .totalAmount(new BigDecimal("800.00"))
          .currency("USD")
          .build();

      // when & then
      assertThatThrownBy(() -> accountService.processTradeEvent(event))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
    }

    @Test
    @DisplayName("거래 타입이 없으면 예외 발생")
    void processTradeEvent_MissingTradeType_ThrowsException() {
      // given
      com.muscat.messaging.event.TradeCompletedEvent event =
        com.muscat.messaging.event.TradeCompletedEvent.builder()
          .userId(SUB)
          .tradeId(5L)
          .accountId(accountId)
          .symbol("AMZN")
          .tradeType(null)
          .quantity(new BigDecimal("2"))
          .price(new BigDecimal("3200.00"))
          .totalAmount(new BigDecimal("6400.00"))
          .currency("USD")
          .build();

      // when & then
      assertThatThrownBy(() -> accountService.processTradeEvent(event))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INVALID_TRANSACTION_TYPE.getMessage());
    }

    @Test
    @DisplayName("거래한 계좌의 잔액을 바꾼다")
    void processTradeEvent_UsesEventAccount() {
      // given
      Account firstAccount = usdAccount(10L, testUser, "1000.00");
      Account tradedAccount = usdAccount(20L, testUser, "1000.00");
      given(accountRepository.findByUserIdWithUser(userId))
        .willReturn(Arrays.asList(firstAccount, tradedAccount));
      given(accountRepository.findByIdWithLock(20L)).willReturn(Optional.of(tradedAccount));

      // when
      accountService.processTradeEvent(buyEvent(20L, "90.02"));

      // then
      assertThat(tradedAccount.getBalanceUsd()).isEqualByComparingTo("909.98");
      assertThat(firstAccount.getBalanceUsd()).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("계좌 ID 가 없는 이벤트는 첫 계좌가 있어도 잔액을 바꾸지 않고 계좌 없음으로 막는다")
    void processTradeEvent_NoAccountId_Rejected() {
      Account firstAccount = usdAccount(10L, testUser, "1000.00");
      lenient().when(accountRepository.findByUserIdWithUser(userId)).thenReturn(List.of(firstAccount));
      lenient().when(accountRepository.findByIdWithLock(10L)).thenReturn(Optional.of(firstAccount));

      assertThatThrownBy(() -> accountService.processTradeEvent(buyEvent(null, "90.02")))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
      assertThat(firstAccount.getBalanceUsd()).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("사용자 식별자가 DB 숫자 ID 인 이벤트는 사용자 없음으로 막는다")
    void processTradeEvent_NumericUserId_Rejected() {
      Account account = usdAccount(20L, testUser, "1000.00");
      lenient().when(accountRepository.findByIdWithLock(20L)).thenReturn(Optional.of(account));
      TradeCompletedEvent event = buyEvent(20L, "90.02");
      event.setUserId(userId.toString());

      assertThatThrownBy(() -> accountService.processTradeEvent(event))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_NOT_FOUND.getMessage());
      assertThat(account.getBalanceUsd()).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("다른 사용자의 계좌면 거절한다")
    void processTradeEvent_OtherUsersAccount_ThrowsException() {
      // given
      User otherUser = User.builder()
        .id(2L)
        .email("other@example.com")
        .nickname("other")
        .build();
      Account othersAccount = usdAccount(30L, otherUser, "1000.00");
      given(accountRepository.findByIdWithLock(30L)).willReturn(Optional.of(othersAccount));

      // when & then
      assertThatThrownBy(() -> accountService.processTradeEvent(buyEvent(30L, "90.02")))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_ACCESS_DENIED.getMessage());
      assertThat(othersAccount.getBalanceUsd()).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("매수 · 매도 체결은 매수 · 매도 이력으로 남긴다")
    void processTradeEvent_RecordsBuyAndSellType() {
      // given
      Account account = usdAccount(20L, testUser, "1000.00");
      given(accountRepository.findByIdWithLock(20L)).willReturn(Optional.of(account));

      // when
      accountService.processTradeEvent(tradeEvent(20L, "BUY", "90.02"));
      accountService.processTradeEvent(tradeEvent(20L, "SELL", "50.00"));

      // then
      ArgumentCaptor<AccountHistory> saved = ArgumentCaptor.forClass(AccountHistory.class);
      verify(accountHistoryRepository, times(2)).save(saved.capture());
      assertThat(saved.getAllValues()).extracting(AccountHistory::getTransactionType)
        .containsExactly(TransactionType.TRADE_BUY, TransactionType.TRADE_SELL);
    }
  }

  @Nested
  @DisplayName("사용자 ID로 계좌 조회 테스트")
  class FindAccountsByUserIdTests {

    @Test
    @DisplayName("사용자 ID로 계좌 목록 조회 성공")
    void findAccountsByUserId_Success() {
      // given
      List<Account> accounts = Arrays.asList(testAccount);
      given(accountRepository.findByUserIdWithUser(userId))
        .willReturn(accounts);

      // when
      List<Account> result = accountService.findAccountsByUserId(userId);

      // then
      assertThat(result).hasSize(1);
      assertThat(result.getFirst()).isEqualTo(testAccount);
      verify(accountRepository).findByUserIdWithUser(userId);
    }

    @Test
    @DisplayName("계좌가 없는 사용자 조회 시 빈 리스트 반환")
    void findAccountsByUserId_NoAccounts_ReturnsEmptyList() {
      // given
      given(accountRepository.findByUserIdWithUser(userId))
        .willReturn(new ArrayList<>());

      // when
      List<Account> result = accountService.findAccountsByUserId(userId);

      // then
      assertThat(result).isEmpty();
      verify(accountRepository).findByUserIdWithUser(userId);
    }
  }

  private Account usdAccount(Long id, User owner, String balanceUsd) {
    return Account.builder()
      .id(id)
      .user(owner)
      .accountNumber("ACC" + id)
      .accountName("계좌" + id)
      .balanceKrw(BigDecimal.ZERO)
      .balanceUsd(new BigDecimal(balanceUsd))
      .avgExchangeRate(BigDecimal.ZERO)
      .totalExchangedKrw(BigDecimal.ZERO)
      .commissionRate(BigDecimal.ZERO)
      .build();
  }

  private TradeCompletedEvent buyEvent(Long accountId, String totalAmount) {
    return tradeEvent(accountId, "BUY", totalAmount);
  }

  private TradeCompletedEvent tradeEvent(Long accountId, String tradeType, String totalAmount) {
    return TradeCompletedEvent.builder()
      .userId(SUB)
      .accountId(accountId)
      .tradeId(7L)
      .symbol("TSLL")
      .tradeType(TradeCompletedEvent.TradeType.valueOf(tradeType))
      .quantity(new BigDecimal("10"))
      .price(new BigDecimal("8.98"))
      .totalAmount(new BigDecimal(totalAmount))
      .currency("USD")
      .build();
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
    @DisplayName("원화 → 달러 잔액 부족은 감사 로그를 남기고 잔액 · 이력 · 이벤트를 건드리지 않는다")
    void krwToUsd_Insufficient_LogsAndChangesNothing() {
      lockedAccount();
      BigDecimal amount = new BigDecimal("2000000");
      doThrow(insufficient()).when(accountCalculator).validateExchangeRequest(testAccount, amount, "KRW");

      assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, amount, new BigDecimal("1300")))
        .isInstanceOf(BusinessException.class);

      verify(accountLogger).logInsufficientBalance(accountId, "KRW", amount, new BigDecimal("1000000"));
      assertThat(testAccount.getBalanceKrw()).isEqualByComparingTo("1000000");
      verifyNoInteractions(accountHistoryService, accountDeletionPublisher);
    }

    @Test
    @DisplayName("달러 → 원화 잔액 부족도 감사 로그를 남긴다")
    void usdToKrw_Insufficient_Logs() {
      lockedAccount();
      BigDecimal amount = new BigDecimal("100");
      doThrow(insufficient()).when(accountCalculator).validateExchangeRequest(testAccount, amount, "USD");

      assertThatThrownBy(() -> accountService.exchangeUsdToKrw(accountId, userId, amount, new BigDecimal("1300")))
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

      assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, amount, new BigDecimal("1300")))
        .isInstanceOf(BusinessException.class);

      verify(accountLogger, never()).logInsufficientBalance(any(), any(), any(), any());
    }

    @Test
    @DisplayName("범위 밖 환율은 계좌를 잠그기 전에 막는다")
    void rateOutOfRange_RejectedBeforeLock() {
      assertThatThrownBy(() -> accountService.exchangeKrwToUsd(accountId, userId, new BigDecimal("10000"), BigDecimal.ONE))
        .isInstanceOf(AccountException.class)
        .extracting("code").isEqualTo(AccountResponse.INVALID_EXCHANGE_RATE);

      verify(accountRepository, never()).findByIdAndUserIdWithLock(any(), any());
    }

    @Test
    @DisplayName("5천만 원을 넘는 입금만 대량 거래로 기록한다")
    void largeDeposit_Logged() {
      lockedAccount();

      accountService.depositKrw(accountId, userId, new BigDecimal("10000"));
      accountService.depositKrw(accountId, userId, new BigDecimal("60000000"));

      verify(accountLogger).logLargeTransaction(eq(accountId), eq("KRW_DEPOSIT"),
        argThat(amount -> amount.compareTo(new BigDecimal("60000000")) == 0), eq("KRW"));
      verify(accountLogger, times(1)).logLargeTransaction(any(), any(), any(), any());
    }

    @Test
    @DisplayName("매매 · 배당이 아닌 종류로는 USD 잔액을 바꾸지 않는다")
    void updateUsdBalance_OtherType_Rejected() {
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("100"));

      assertThatThrownBy(() -> accountService.updateUsdBalance(accountId, userId, new BigDecimal("10"),
        TransactionType.DEPOSIT, "입금"))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INVALID_TRANSACTION_TYPE.getMessage());

      assertThat(testAccount.getBalanceUsd()).isEqualByComparingTo("100");
      verifyNoInteractions(accountHistoryRepository, accountDeletionPublisher);
    }

    @Test
    @DisplayName("계좌번호가 열 번 모두 겹치면 계좌를 만들지 않는다")
    void accountNumberCollision_CreationFailed() {
      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(accountRepository.existsByAccountNumber(anyString())).willReturn(true);
      CreateAccountRequestDto request = new CreateAccountRequestDto();
      request.setAccountName("새 계좌");
      request.setCommissionRate(new BigDecimal("0.001"));

      assertThatThrownBy(() -> accountService.createAccount(userId, request))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.ACCOUNT_CREATION_FAILED.getMessage());

      verify(accountRepository, times(10)).existsByAccountNumber(anyString());
      verify(accountRepository, never()).save(any());
    }
  }
}
