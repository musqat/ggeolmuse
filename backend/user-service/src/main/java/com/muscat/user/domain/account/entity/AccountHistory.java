package com.muscat.user.domain.account.entity;

import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.enums.type.LedgerSource;
import com.muscat.user.common.enums.type.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "account_history")
@Getter
@AllArgsConstructor
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountHistory {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  // 계좌
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "account_id", nullable = false)
  private Account account;

  // 거래 유형
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private TransactionType transactionType;

  // 거래 금액
  @Column(nullable = false, precision = 15, scale = 2)
  private BigDecimal amount;

  // 통화
  @Column(length = 3)
  private String currency;

  // 거래 후 잔액
  @Column(precision = 15, scale = 2)
  private BigDecimal balanceAfter;

  // 거래 설명
  @Column(length = 500)
  private String description;

  // 참조 ID
  @Column(length = 100)
  private String referenceId;

  // 생성일시
  @CreationTimestamp
  @Column(nullable = false, updatable = false)
  private LocalDateTime createdAt;

  // 환전 원래 통화
  @Column(length = 3)
  private String fromCurrency;

  // 환전 변환 통화
  @Column(length = 3)
  private String toCurrency;

  // 환율
  @Column(precision = 10, scale = 6)
  private BigDecimal exchangeRate;

  // 환전 전 금액
  @Column(precision = 15, scale = 2)
  private BigDecimal originalAmount;

  // 원화 잔액 변화(부호 있음)
  @Column(nullable = false, precision = 15, scale = 2)
  @Builder.Default
  private BigDecimal deltaKrw = BigDecimal.ZERO;

  // 달러 잔액 변화(부호 있음)
  @Column(nullable = false, precision = 15, scale = 2)
  @Builder.Default
  private BigDecimal deltaUsd = BigDecimal.ZERO;

  // 출처 종류
  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private LedgerSource sourceType;

  // 출처 번호(체결 ID 등, 같은 출처는 한 번만)
  @Column(length = 100)
  private String sourceId;

  // 원화 입금 한 줄
  public static AccountHistory deposit(Account account, BalanceChange change, String referenceId) {
    return AccountHistory.builder()
      .account(account)
      .transactionType(TransactionType.DEPOSIT)
      .amount(change.deltaKrw())
      .currency(CurrencyType.KRW.name())
      .balanceAfter(account.getBalanceKrw())
      .description("KRW 입금")
      .referenceId(referenceId)
      .deltaKrw(change.deltaKrw())
      .deltaUsd(change.deltaUsd())
      .sourceType(LedgerSource.DEPOSIT)
      .build();
  }

  // 환전 한 줄(줄어든 통화가 낸 돈, 늘어난 통화가 받은 돈)
  public static AccountHistory exchange(Account account, BalanceChange change, BigDecimal exchangeRate, String referenceId) {
    boolean paidKrw = change.deltaKrw().signum() < 0;
    CurrencyType from = paidKrw ? CurrencyType.KRW : CurrencyType.USD;
    CurrencyType to = paidKrw ? CurrencyType.USD : CurrencyType.KRW;
    return AccountHistory.builder()
      .account(account)
      .transactionType(TransactionType.EXCHANGE)
      .amount(paidKrw ? change.deltaUsd() : change.deltaKrw())
      .currency(to.name())
      .balanceAfter(paidKrw ? account.getBalanceUsd() : account.getBalanceKrw())
      .description(String.format("%s → %s 환전 (환율: %s)", from, to, exchangeRate))
      .referenceId(referenceId)
      .fromCurrency(from.name())
      .toCurrency(to.name())
      .exchangeRate(exchangeRate)
      .originalAmount((paidKrw ? change.deltaKrw() : change.deltaUsd()).negate())
      .deltaKrw(change.deltaKrw())
      .deltaUsd(change.deltaUsd())
      .sourceType(LedgerSource.EXCHANGE)
      .build();
  }

  // 체결 · 배당 한 줄(출처 번호는 체결 ID, 배당이면 null)
  public static AccountHistory usdChange(Account account, BalanceChange change, TransactionType type,
                                         String description, String sourceId, String referenceId) {
    boolean trade = type == TransactionType.TRADE_BUY || type == TransactionType.TRADE_SELL;
    return AccountHistory.builder()
      .account(account)
      .transactionType(type)
      .amount(change.deltaUsd().abs())
      .currency(CurrencyType.USD.name())
      .balanceAfter(account.getBalanceUsd())
      .description(description)
      .referenceId(referenceId)
      .deltaKrw(change.deltaKrw())
      .deltaUsd(change.deltaUsd())
      .sourceType(trade ? LedgerSource.TRADE : LedgerSource.DIVIDEND)
      .sourceId(sourceId)
      .build();
  }
}
