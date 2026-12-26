package com.muscat.user.domain.account.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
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
  }

  @Nested
  @DisplayName("거래 완료 이벤트 처리 테스트")
  class ProcessTradeEventTests {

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
    @DisplayName("달러 잔액보다 큰 매수는 거절하고 잔액 · 이력을 그대로 둔다")
    void processTradeEvent_InsufficientBalance_Rejected() {
      Account account = usdAccount(20L, testUser, "1000.00");
      given(accountRepository.findByIdWithLock(20L)).willReturn(Optional.of(account));

      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(buyEvent(20L, "2000.00")))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INSUFFICIENT_USD_BALANCE.getMessage());
      assertThat(account.getBalanceUsd()).isEqualByComparingTo("1000.00");
      verifyNoInteractions(accountHistoryRepository);
    }

    @Test
    @DisplayName("체결 금액이 0 이면 거절한다")
    void processTradeEvent_ZeroAmount_Rejected() {
      Account account = usdAccount(20L, testUser, "1000.00");
      given(accountRepository.findByIdWithLock(20L)).willReturn(Optional.of(account));

      assertThatThrownBy(() -> accountLedgerService.processTradeEvent(buyEvent(20L, "0.00")))
        .isInstanceOf(AccountException.class)
        .hasMessage(AccountResponse.INVALID_DEPOSIT_AMOUNT.getMessage());
      verifyNoInteractions(accountHistoryRepository);
    }

    @Test
    @DisplayName("매수는 잔액에서 빼고 매도는 더하며, 매수 · 매도 이력으로 남긴다")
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
      assertThat(account.getBalanceUsd()).isEqualByComparingTo("959.98");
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
