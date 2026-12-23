package com.muscat.user.domain.account.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.entity.DividendSettlement;
import com.muscat.user.domain.account.entity.ExchangeDirection;
import com.muscat.user.domain.account.port.MarketDataPort;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.DividendSettlementRepository;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.account.service.support.IdempotencyGuard;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DisplayName("잔액을 바꾸는 일곱 가지가 남기는 내역 한 줄 · 계좌 · 거래 로그")
class LedgerRowTest {

  private static final String SUB = "kc-sub-1";
  private static final long USER_ID = 1L;
  private static final long ACCOUNT_ID = 100L;

  private final AccountRepository accountRepository = mock(AccountRepository.class);
  private final AccountHistoryRepository historyRepository = mock(AccountHistoryRepository.class);
  private final UserRepository userRepository = mock(UserRepository.class);
  private final DividendSettlementRepository settlementRepository = mock(DividendSettlementRepository.class);
  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

  private final User user = User.builder().id(USER_ID).keycloakId(SUB).email("test@example.com").nickname("테스트").build();
  // 1,300원에 1,000달러를 환전해 둔 계좌
  private final Account account = Account.builder().id(ACCOUNT_ID).user(user).accountNumber("ACC-1").accountName("계좌")
    .balanceKrw(new BigDecimal("20000000")).balanceUsd(new BigDecimal("1000.00"))
    .totalExchangedKrw(new BigDecimal("1300000")).totalExchangedUsd(new BigDecimal("1000.00"))
    .avgExchangeRate(new BigDecimal("1300.000000")).build();

  private final AccountBalanceServiceImpl balanceService = new AccountBalanceServiceImpl(accountRepository,
    historyRepository, new AccountLogger(),
    mock(MarketDataPort.class), new TransactionTemplate(mock(PlatformTransactionManager.class)),
    mock(IdempotencyGuard.class), new AppProperties());
  private final AccountLedgerServiceImpl ledgerService = new AccountLedgerServiceImpl(accountRepository, historyRepository,
    userRepository, settlementRepository, Clock.systemUTC());

  @BeforeEach
  void setUp() {
    given(accountRepository.existsById(ACCOUNT_ID)).willReturn(true);
    given(accountRepository.findByIdWithLock(ACCOUNT_ID)).willReturn(Optional.of(account));
    given(accountRepository.findByIdAndUserIdWithLock(ACCOUNT_ID, USER_ID)).willReturn(Optional.of(account));
    given(userRepository.findByKeycloakId(SUB)).willReturn(Optional.of(user));
    logs.start();
    loggers().forEach(logger -> logger.addAppender(logs));
  }

  @AfterEach
  void tearDown() {
    loggers().forEach(logger -> logger.detachAppender(logs));
  }

  @Test
  @DisplayName("입금은 원 단위로 맞춘 금액이 원화에 더해진다")
  void deposit() {
    balanceService.depositKrw(ACCOUNT_ID, USER_ID, new BigDecimal("60000000.4"), null);

    assertThat(savedRow()).isEqualTo("DEPOSIT 60000000 KRW 뒤 80000000 'KRW 입금' null→null 환율 null 낸 돈 null "
      + "변화 60000000원 0달러 DEPOSIT/null");
    assertThat(accountState()).isEqualTo("80000000원 1000.00달러 누계 1300000원 1000.00달러 평균 1300.000000");
    assertThat(messages()).containsExactly(
      "대용량 거래 - 계좌: 100, 타입: KRW_DEPOSIT, 금액: 60000000 KRW",
      "KRW 입금: 계좌=100, 금액=60000000원, 참조ID=REF");
  }

  @Test
  @DisplayName("원화 → 달러 환전은 낸 원화가 빠지고 받은 달러가 더해지며 평균 환율이 다시 계산된다")
  void krwToUsd() {
    balanceService.exchange(ACCOUNT_ID, USER_ID, ExchangeDirection.KRW_TO_USD,
      new BigDecimal("14000000"), new BigDecimal("1399.99999999"), null);

    assertThat(savedRow()).isEqualTo("EXCHANGE 10000.00 USD 뒤 11000.00 'KRW → USD 환전 (환율: 1400.000000)' KRW→USD "
      + "환율 1400.000000 낸 돈 14000000 변화 -14000000원 10000.00달러 EXCHANGE/null");
    assertThat(accountState()).isEqualTo("6000000원 11000.00달러 누계 15300000원 11000.00달러 평균 1390.909091");
    assertThat(messages()).containsExactly(
      "환전 시작: 계좌=100, 14000000 KRW→USD, 환율=1399.99999999",
      "대용량 거래 - 계좌: 100, 타입: KRW_TO_USD, 금액: 14000000 KRW",
      "환전 완료 - 계좌: 100, 환전: 14,000,000원 KRW → $10,000.00 USD | 환율: 1400.000000 | 수수료: 0원 KRW (0.000%), 참조ID: REF",
      "환전 후 잔액 - 계좌: 100, KRW: 6000000원, USD: $11000.00",
      "포지션 정보 - 계좌: 100, 평균환율: 1390.909091, 누적환전: 15300000원");
  }

  @Test
  @DisplayName("달러 → 원화 환전은 낸 달러가 빠지고 받은 원화가 더해지며 누계가 남은 비율만큼 준다")
  void usdToKrw() {
    balanceService.exchange(ACCOUNT_ID, USER_ID, ExchangeDirection.USD_TO_KRW,
      new BigDecimal("333.33"), new BigDecimal("1350.5"), null);

    assertThat(savedRow()).isEqualTo("EXCHANGE 450162 KRW 뒤 20450162 'USD → KRW 환전 (환율: 1350.500000)' USD→KRW "
      + "환율 1350.500000 낸 돈 333.33 변화 450162원 -333.33달러 EXCHANGE/null");
    assertThat(accountState()).isEqualTo("20450162원 666.67달러 누계 866671원 666.67달러 평균 1300.000000");
    assertThat(messages()).containsExactly(
      "환전 시작: 계좌=100, 333.33 USD→KRW, 환율=1350.5",
      "환전 완료 - 계좌: 100, 환전: $333.33 USD → 450,162원 KRW | 환율: 1350.500000 | 수수료: 0원 KRW (0.000%), 참조ID: REF",
      "환전 후 잔액 - 계좌: 100, KRW: 20450162원, USD: $666.67",
      "포지션 정보 - 계좌: 100, 평균환율: 1300.000000, 누적환전: 866671원");
  }

  @Test
  @DisplayName("매수는 체결 금액이 달러에서 빠지고 체결 ID 가 출처 번호다")
  void buy() {
    ledgerService.processTradeEvent(trade(TradeCompletedEvent.TradeType.BUY, "342.735"));

    assertThat(savedRow()).isEqualTo("TRADE_BUY 342.74 USD 뒤 657.26 '주식 매수: AAPL 1주 @ $341.88 (거래ID: 7)' null→null "
      + "환율 null 낸 돈 null 변화 0원 -342.74달러 TRADE/7");
    assertThat(accountState()).isEqualTo("20000000원 657.26달러 누계 1300000원 1000.00달러 평균 1300.000000");
  }

  @Test
  @DisplayName("매도는 체결 금액이 달러에 더해진다")
  void sell() {
    ledgerService.processTradeEvent(trade(TradeCompletedEvent.TradeType.SELL, "340.35"));

    assertThat(savedRow()).isEqualTo("TRADE_SELL 340.35 USD 뒤 1340.35 '주식 매도: AAPL 1주 @ $341.88 (거래ID: 7)' null→null "
      + "환율 null 낸 돈 null 변화 0원 340.35달러 TRADE/7");
  }

  @Test
  @DisplayName("배당은 이미 넣은 금액과의 차이만 더해진다")
  void dividend() {
    given(settlementRepository.findByAccountIdAndSymbolAndExDate(any(), any(), any()))
      .willReturn(Optional.of(settlement("2.03")));

    ledgerService.applyDividendPayout(payout("5.03"));

    assertThat(savedRow()).isEqualTo("DIVIDEND 3.00 USD 뒤 1003.00 '배당금 수령: AAPL (기준일: 2024-02-09, 주당: $0.24 × 10주)' "
      + "null→null 환율 null 낸 돈 null 변화 0원 3.00달러 DIVIDEND/null");
  }

  @Test
  @DisplayName("배당 반환은 잔액보다 커도 달러에서 빠진다")
  void dividendReversal() {
    given(settlementRepository.findByAccountIdAndSymbolAndExDate(any(), any(), any()))
      .willReturn(Optional.of(settlement("1500.00")));

    ledgerService.applyDividendPayout(payout("0"));

    assertThat(savedRow()).isEqualTo("DIVIDEND_REVERSAL 1500.00 USD 뒤 -500.00 '배당 반환: AAPL (기준일: 2024-02-09, "
      + "주당: $0.24 × 10주)' null→null 환율 null 낸 돈 null 변화 0원 -1500.00달러 DIVIDEND/null");
  }

  private static List<Logger> loggers() {
    return List.of((Logger) LoggerFactory.getLogger("USER_TRANSACTION"), (Logger) LoggerFactory.getLogger("USER_AUDIT"));
  }

  // 거래 · 감사 로그 문구(임의 참조 번호는 REF)
  private List<String> messages() {
    return logs.list.stream().map(event -> event.getFormattedMessage().replaceAll("참조ID([:=] ?)[A-Z]+_\\d+_[0-9A-F]{8}", "참조ID$1REF"))
      .toList();
  }

  private String savedRow() {
    ArgumentCaptor<AccountHistory> saved = ArgumentCaptor.forClass(AccountHistory.class);
    verify(historyRepository).save(saved.capture());
    AccountHistory row = saved.getValue();
    assertThat(row.getAccount()).isSameAs(account);
    assertThat(row.getReferenceId()).matches(row.getTransactionType().name() + "_\\d+_[0-9A-F]{8}");
    return "%s %s %s 뒤 %s '%s' %s→%s 환율 %s 낸 돈 %s 변화 %s원 %s달러 %s/%s".formatted(row.getTransactionType(), row.getAmount(),
      row.getCurrency(), row.getBalanceAfter(), row.getDescription(), row.getFromCurrency(), row.getToCurrency(),
      row.getExchangeRate(), row.getOriginalAmount(), row.getDeltaKrw(), row.getDeltaUsd(), row.getSourceType(),
      row.getSourceId());
  }

  private String accountState() {
    return "%s원 %s달러 누계 %s원 %s달러 평균 %s".formatted(account.getBalanceKrw(), account.getBalanceUsd(),
      account.getTotalExchangedKrw(), account.getTotalExchangedUsd(), account.getAvgExchangeRate());
  }

  private static TradeCompletedEvent trade(TradeCompletedEvent.TradeType type, String totalAmount) {
    return TradeCompletedEvent.builder().userId(SUB).accountId(ACCOUNT_ID).tradeId(7L).symbol("AAPL").tradeType(type)
      .quantity(new BigDecimal("1")).price(new BigDecimal("341.88")).totalAmount(new BigDecimal(totalAmount)).currency("USD").build();
  }

  private static DividendSettlement settlement(String amount) {
    return DividendSettlement.of(ACCOUNT_ID, "AAPL", LocalDate.of(2024, 2, 9), new BigDecimal(amount),
      LocalDateTime.of(2026, 10, 18, 9, 0));
  }

  private static DividendPayoutEvent payout(String netAmount) {
    return DividendPayoutEvent.builder().userId(SUB).accountId(ACCOUNT_ID).symbol("AAPL").exDate(LocalDate.of(2024, 2, 9))
      .dividendPerShare(new BigDecimal("0.24")).quantity(new BigDecimal("10")).netAmount(new BigDecimal(netAmount)).build();
  }
}
