package com.muscat.user.domain.account.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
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
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("체결 정산 · 달러 잔액 변경 단위 테스트")
class AccountLedgerServiceImplTest {

  private static final String SUB = "kc-sub-1";

  @Mock
  private AccountRepository accountRepository;

  @Mock
  private AccountHistoryRepository accountHistoryRepository;

  @Mock
  private UserRepository userRepository;

  @Mock
  private com.muscat.user.domain.account.repository.DividendSettlementRepository dividendSettlementRepository;

  @InjectMocks
  private AccountLedgerServiceImpl accountLedgerService;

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
      accountLedgerService.updateUsdBalance(accountId, userId, sellAmount, TransactionType.TRADE_SELL, "주식 매도");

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
      accountLedgerService.updateUsdBalance(accountId, userId, buyAmount, TransactionType.TRADE_BUY, "주식 매수");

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

      accountLedgerService.updateUsdBalance(accountId, userId, new BigDecimal("12.34"), TransactionType.DIVIDEND,
        "AAPL 입금");
      accountLedgerService.updateUsdBalance(accountId, userId, new BigDecimal("500.00"), TransactionType.TRADE_SELL,
        "배당금 받은 종목 매도");
      accountLedgerService.updateUsdBalance(accountId, userId, new BigDecimal("-100.00"), TransactionType.TRADE_BUY,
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
        accountLedgerService.updateUsdBalance(accountId, userId, excessiveAmount, TransactionType.TRADE_BUY, "주식 매수")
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
        accountLedgerService.updateUsdBalance(accountId, userId, BigDecimal.ZERO, TransactionType.TRADE_BUY, "테스트")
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
        accountLedgerService.updateUsdBalance(accountId, userId, new BigDecimal("100"), TransactionType.TRADE_SELL, "테스트")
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
      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(event))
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
      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(event))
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
      accountLedgerService.processTradeEvent(buyEvent(20L, "90.02"));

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

      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(buyEvent(null, "90.02")))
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

      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(event))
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
      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(buyEvent(30L, "90.02")))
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
      accountLedgerService.processTradeEvent(tradeEvent(20L, "BUY", "90.02"));
      accountLedgerService.processTradeEvent(tradeEvent(20L, "SELL", "50.00"));

      // then
      ArgumentCaptor<AccountHistory> saved = ArgumentCaptor.forClass(AccountHistory.class);
      verify(accountHistoryRepository, times(2)).save(saved.capture());
      assertThat(saved.getAllValues()).extracting(AccountHistory::getTransactionType)
        .containsExactly(TransactionType.TRADE_BUY, TransactionType.TRADE_SELL);
    }
  }

  @Nested
  @DisplayName("실패 · 경계 경로")
  class FailureAndBoundaryTests {

    @Test
    @DisplayName("매매 · 배당이 아닌 종류로는 USD 잔액을 바꾸지 않는다")
    void updateUsdBalance_OtherType_Rejected() {
      ReflectionTestUtils.setField(testAccount, "balanceUsd", new BigDecimal("100"));

      assertThatThrownBy(() -> accountLedgerService.updateUsdBalance(accountId, userId, new BigDecimal("10"),
        TransactionType.DEPOSIT, "입금"))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INVALID_TRANSACTION_TYPE.getMessage());

      assertThat(testAccount.getBalanceUsd()).isEqualByComparingTo("100");
      verifyNoInteractions(accountHistoryRepository);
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
}
