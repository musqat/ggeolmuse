package com.muscat.user.domain.account.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.support.AccountDeletionPublisher;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("계좌 만들기 · 지우기 · 목록 단위 테스트")
class AccountServiceImplTest {

  private static final String SUB = "kc-sub-1";

  @Mock
  private AccountRepository accountRepository;

  @Mock
  private AccountHistoryRepository accountHistoryRepository;

  @Mock
  private UserRepository userRepository;

  @Mock
  private AccountLogger accountLogger;

  @Mock
  private AccountDeletionPublisher accountDeletionPublisher;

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

  @Nested
  @DisplayName("실패 · 경계 경로")
  class FailureAndBoundaryTests {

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
