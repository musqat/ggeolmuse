package com.muscat.user.domain.account.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import com.muscat.commonlib.dto.FxRateDto;
import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.ExchangeDirection;
import com.muscat.user.domain.account.port.AccountEventPort;
import com.muscat.user.domain.account.port.MarketDataPort;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.DividendSettlementRepository;
import com.muscat.user.domain.account.service.support.LedgerReconciler;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// 쓰기 경로마다 남긴 원장 변화의 합이 잔액과 맞는지(Flyway 로 만든 Postgres 테이블)
@SpringBootTest(properties = {
  "spring.jpa.hibernate.ddl-auto=validate",
  "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect"
})
@ActiveProfiles("test")
@Testcontainers
@DisplayName("계좌 원장 대조 (TestContainers)")
class AccountLedgerIT {

  @Container
  @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  private static final String KEYCLOAK_ID = "keycloak-ledger-user";

  @Autowired
  private AccountServiceImpl accountService;

  @Autowired
  private AccountBalanceServiceImpl accountBalanceService;

  @Autowired
  private AccountLedgerServiceImpl accountLedgerService;

  @Autowired
  private AccountRepository accountRepository;

  @Autowired
  private AccountHistoryRepository accountHistoryRepository;

  @Autowired
  private DividendSettlementRepository dividendSettlementRepository;

  @Autowired
  private UserRepository userRepository;

  @Autowired
  private LedgerReconciler ledgerReconciler;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @MockitoBean
  private MarketDataPort marketDataPort;

  @MockitoBean
  private AccountEventPort accountEventPort;

  private Long userId;
  private Account account;

  @BeforeEach
  void setUp() {
    User user = userRepository.save(User.builder()
      .email("ledger@example.com").passwordHash("encodedPassword").nickname("원장 사용자")
      .keycloakId(KEYCLOAK_ID).build());
    userId = user.getId();
    CreateAccountRequestDto request = new CreateAccountRequestDto();
    request.setAccountName("원장 계좌");
    request.setCommissionRate(BigDecimal.ZERO);
    account = accountService.createAccount(userId, request);
    given(marketDataPort.getLatestFxRate()).willReturn(new FxRateDto(LocalDate.of(2026, 12, 15), new BigDecimal("1300"), "YAHOO_FINANCE"));
  }

  @AfterEach
  void tearDown() {
    dividendSettlementRepository.deleteAll();
    accountHistoryRepository.deleteAll();
    accountRepository.deleteAll();
    userRepository.deleteAll();
  }

  @Test
  @DisplayName("입금 · 환전 · 매수 · 매도 · 배당 뒤 계좌마다 시작 잔액 + 변화 합이 잔액과 같아 대조에서 어긋난 계좌가 없다")
  void everyWritePathKeepsLedger() {
    accountBalanceService.depositKrw(account.getId(), userId, new BigDecimal("300000"), null);
    accountBalanceService.exchange(account.getId(), userId, ExchangeDirection.KRW_TO_USD,
      new BigDecimal("1300000"), new BigDecimal("1300"), null);
    accountLedgerService.processTradeEvent(trade(11L, TradeCompletedEvent.TradeType.BUY, "400.00"));
    accountLedgerService.processTradeEvent(trade(12L, TradeCompletedEvent.TradeType.SELL, "150.25"));
    accountLedgerService.applyDividendPayout(payout("3.40"));
    accountBalanceService.exchange(account.getId(), userId, ExchangeDirection.USD_TO_KRW,
      new BigDecimal("100.00"), new BigDecimal("1300"), null);

    Account after = accountRepository.findById(account.getId()).orElseThrow();
    BigDecimal usdChanges = jdbcTemplate.queryForObject(
      "SELECT SUM(delta_usd) FROM account_history WHERE account_id = ?", BigDecimal.class, account.getId());
    assertThat(after.getLedgerOpeningUsd().add(usdChanges)).isEqualByComparingTo(after.getBalanceUsd());
    assertThat(ledgerReconciler.reconcile()).isZero();
  }

  @Test
  @DisplayName("같은 체결을 두 번 반영하면 출처 제약 위반으로 두 번째 반영이 되돌려진다")
  void sameTradeTwiceViolatesSource() {
    accountBalanceService.exchange(account.getId(), userId, ExchangeDirection.KRW_TO_USD,
      new BigDecimal("650000"), new BigDecimal("1300"), null);
    accountLedgerService.processTradeEvent(trade(21L, TradeCompletedEvent.TradeType.BUY, "100.00"));

    assertThatThrownBy(() -> accountLedgerService.processTradeEvent(trade(21L, TradeCompletedEvent.TradeType.BUY, "100.00")))
      .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(accountRepository.findById(account.getId()).orElseThrow().getBalanceUsd()).isEqualByComparingTo("400.00");
  }

  @Test
  @DisplayName("내역 없이 잔액을 바꾸면 대조에서 그 계좌를 찾는다")
  void balanceWithoutHistoryIsFound() {
    jdbcTemplate.update("UPDATE account SET balance_usd = balance_usd + 5 WHERE id = ?", account.getId());

    assertThat(ledgerReconciler.reconcile()).isEqualTo(1);
    assertThat(accountRepository.findLedgerGaps()).singleElement().satisfies(gap -> {
      assertThat(gap.accountId()).isEqualTo(account.getId());
      assertThat(gap.gapUsd()).isEqualByComparingTo("5");
      assertThat(gap.gapKrw()).isZero();
    });
  }

  private TradeCompletedEvent trade(Long tradeId, TradeCompletedEvent.TradeType type, String total) {
    return TradeCompletedEvent.builder()
      .userId(KEYCLOAK_ID).tradeId(tradeId).accountId(account.getId()).symbol("AAPL").tradeType(type)
      .quantity(BigDecimal.ONE).price(new BigDecimal(total)).totalAmount(new BigDecimal(total)).currency("USD")
      .fee(BigDecimal.ZERO).build();
  }

  private DividendPayoutEvent payout(String netAmount) {
    return DividendPayoutEvent.builder()
      .userId(KEYCLOAK_ID).accountId(account.getId()).symbol("AAPL").exDate(LocalDate.of(2026, 11, 9))
      .dividendPerShare(new BigDecimal("0.34")).quantity(BigDecimal.TEN).grossAmount(new BigDecimal(netAmount))
      .taxAmount(BigDecimal.ZERO).netAmount(new BigDecimal(netAmount)).currency("USD").build();
  }
}
