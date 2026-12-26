package com.muscat.user.domain.account.entity;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import com.muscat.commonlib.util.Amounts;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.domain.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "account")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Account {

  public static final BigDecimal DEFAULT_SLIPPAGE_RATE = new BigDecimal("0.001");

  // 가입 때 만드는 기본 계좌의 수수료율(0.25%)
  public static final BigDecimal DEFAULT_COMMISSION_RATE = new BigDecimal("0.0025");

  // 가입 때 만드는 기본 계좌 이름
  public static final String DEFAULT_ACCOUNT_NAME = "기본 계좌";

  // 원화 잔액 상한(내역의 거래 후 잔액 칸이 정수 13자리)
  private static final BigDecimal MAX_BALANCE_KRW = new BigDecimal("9999999999999");

  // 달러 잔액 상한(잔액 칸이 정수 13자리 · 소수 2자리)
  private static final BigDecimal MAX_BALANCE_USD = new BigDecimal("9999999999999.99");

  // 두 환전 누계의 비율과 평균 환율이 어긋났다고 보는 차이(1%)
  private static final BigDecimal TOTALS_TOLERANCE = new BigDecimal("0.01");

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "user_id", nullable = false)
  private User user;

  @Column(name = "account_number", unique = true, nullable = false, length = 20)
  private String accountNumber;

  @Column(name = "account_name", nullable = false, length = 50)
  private String accountName;

  // KRW 잔액
  @Column(name = "balance_krw", precision = 15, scale = 0, nullable = false)
  @Builder.Default
  private BigDecimal balanceKrw = BigDecimal.ZERO;

  // USD 잔액
  @Column(name = "balance_usd", precision = 15, scale = 2, nullable = false)
  @Builder.Default
  private BigDecimal balanceUsd = BigDecimal.ZERO;

  // 원장 시작 원화(개설 초기 원화, 잔액 = 시작 + 내역 변화 합)
  @Column(name = "ledger_opening_krw", precision = 15, scale = 2, nullable = false)
  @Builder.Default
  private BigDecimal ledgerOpeningKrw = BigDecimal.ZERO;

  // 원장 시작 달러
  @Column(name = "ledger_opening_usd", precision = 15, scale = 2, nullable = false)
  @Builder.Default
  private BigDecimal ledgerOpeningUsd = BigDecimal.ZERO;

  // 총 환전된 KRW 금액 (평균 환율 계산용)
  @Column(name = "total_exchanged_krw", precision = 15, scale = 0, nullable = false)
  @Builder.Default
  private BigDecimal totalExchangedKrw = BigDecimal.ZERO;

  // 총 환전으로 받은 USD 금액 (평균 환율 계산용)
  @Column(name = "total_exchanged_usd", precision = 15, scale = 2, nullable = false)
  @Builder.Default
  private BigDecimal totalExchangedUsd = BigDecimal.ZERO;

  // 내 평균 환율 (KRW → USD 환전 시 가중평균)
  @Column(name = "avg_exchange_rate", precision = 10, scale = 6, nullable = false)
  @Builder.Default
  private BigDecimal avgExchangeRate = BigDecimal.ZERO;

  // 수수료율 (0.01 = 1%)
  @Column(name = "commission_rate", precision = 6, scale = 5, nullable = false)
  @Builder.Default
  private BigDecimal commissionRate = BigDecimal.ZERO;

  // 슬리피지율 (0.001 = 0.1%)
  @Column(name = "slippage_rate", precision = 6, scale = 5, nullable = false)
  @Builder.Default
  private BigDecimal slippageRate = DEFAULT_SLIPPAGE_RATE;

  @CreationTimestamp
  private LocalDateTime createdAt;

  @UpdateTimestamp
  private LocalDateTime updatedAt;

  // 낡은 상태로 덮어쓰는 갱신을 막는 버전
  @Version
  private Long version;

  @Override
  public String toString() {
    return String.format("Account[id=%d, number=%s, name=%s, krw=%s, usd=%s]",
      id, accountNumber, accountName, balanceKrw, balanceUsd);
  }

  public BigDecimal balanceOf(CurrencyType currency) {
    return switch (currency) {
      case KRW -> balanceKrw;
      case USD -> balanceUsd;
    };
  }

  // 원화로 환산한 총 자산(달러 잔액이 0 이면 환율을 보지 않음)
  public BigDecimal totalValueInKrw(BigDecimal exchangeRate) {
    if (this.balanceUsd.signum() == 0) {
      return Amounts.roundKrw(this.balanceKrw);
    }
    if (exchangeRate == null || exchangeRate.signum() <= 0) {
      throw new BusinessException(CommonResponse.INVALID_EXCHANGE_RATE);
    }
    return Amounts.roundKrw(this.balanceKrw.add(Amounts.roundKrw(this.balanceUsd.multiply(exchangeRate))));
  }

  // KRW 입금
  public BalanceChange depositKrw(BigDecimal amount) {
    Amounts.validatePositiveAmount(amount);
    this.balanceKrw = krwBalanceAfter(amount);
    return BalanceChange.krw(amount);
  }

  // USD 잔액 조정(거래 서비스 전용: 양수 · 음수 모두 가능, 빼서 마이너스가 되거나 더해서 상한을 넘으면 거절)
  public BalanceChange adjustUsdBalance(BigDecimal amount) {
    BigDecimal newBalance = usdBalanceAfter(amount);

    if (amount.signum() < 0 && newBalance.compareTo(BigDecimal.ZERO) < 0) {
      throw new AccountException(
        AccountResponse.INSUFFICIENT_USD_BALANCE
      );
    }

    this.balanceUsd = newBalance;
    return BalanceChange.usd(amount);
  }

  // 배당 몫 조정(반환으로 잔액이 마이너스가 되어도 막지 않음)
  public BalanceChange applyDividendAdjustment(BigDecimal amount) {
    this.balanceUsd = this.balanceUsd.add(amount);
    return BalanceChange.usd(amount);
  }

  // 환전(최소 금액 → 잔액 → 최대 금액 순서로 검증)
  public BalanceChange exchange(ExchangeDirection direction, BigDecimal amount, BigDecimal exchangeRate) {
    String from = direction.getFrom().name();
    Amounts.validateMinimumExchangeAmount(amount, from);
    Amounts.validateSufficientBalance(balanceOf(direction.getFrom()), amount, from);
    BigDecimal received = direction.convert(amount, exchangeRate);

    return switch (direction) {
      case KRW_TO_USD -> exchangeKrwToUsd(amount, received);
      case USD_TO_KRW -> exchangeUsdToKrw(amount, received);
    };
  }

  // 새 평균이 정상 환율 범위 밖이면 이번 환전 금액으로 두 누계 다시 시작
  private BalanceChange exchangeKrwToUsd(BigDecimal krw, BigDecimal usd) {
    BigDecimal newBalanceUsd = usdBalanceAfter(usd);
    alignExchangeTotals();
    BigDecimal totalKrw = this.totalExchangedKrw.add(krw);
    BigDecimal totalUsd = this.totalExchangedUsd.add(usd);
    boolean restart = !Amounts.isExchangeRateInRange(ratio(totalKrw, totalUsd));

    this.balanceKrw = this.balanceKrw.subtract(krw);
    this.balanceUsd = newBalanceUsd;
    this.totalExchangedKrw = restart ? krw : totalKrw;
    this.totalExchangedUsd = restart ? usd : totalUsd;
    this.avgExchangeRate = ratio(this.totalExchangedKrw, this.totalExchangedUsd);
    return new BalanceChange(krw.negate(), usd);
  }

  // 평균 환율과 1% 넘게 어긋난 환전 누계 맞춤(평균 환율 0 이면 두 누계 0, 아니면 달러 누계 = 원화 누계 / 평균 환율)
  void alignExchangeTotals() {
    if (this.avgExchangeRate.signum() == 0) {
      this.totalExchangedKrw = BigDecimal.ZERO;
      this.totalExchangedUsd = BigDecimal.ZERO;
      return;
    }
    if (this.totalExchangedUsd.signum() > 0 && ratio(this.totalExchangedKrw, this.totalExchangedUsd)
      .subtract(this.avgExchangeRate).abs()
      .compareTo(this.avgExchangeRate.multiply(TOTALS_TOLERANCE)) <= 0) {
      return;
    }
    this.totalExchangedUsd = Amounts.roundUsd(
      this.totalExchangedKrw.divide(this.avgExchangeRate, 10, Amounts.ROUND_MODE));
  }

  // 남은 달러 잔액 비율만큼 두 환전 누계 축소, 달러 잔액이 0 이면 평균 환율도 0
  private BalanceChange exchangeUsdToKrw(BigDecimal usd, BigDecimal krw) {
    BigDecimal newBalanceKrw = krwBalanceAfter(krw);
    BigDecimal usdBefore = this.balanceUsd;
    this.balanceUsd = this.balanceUsd.subtract(usd);
    this.balanceKrw = newBalanceKrw;

    BigDecimal remaining = this.balanceUsd.divide(usdBefore, 10, Amounts.ROUND_MODE);
    this.totalExchangedKrw = Amounts.roundKrw(this.totalExchangedKrw.multiply(remaining));
    this.totalExchangedUsd = Amounts.roundUsd(this.totalExchangedUsd.multiply(remaining));
    if (this.balanceUsd.signum() == 0) {
      this.avgExchangeRate = BigDecimal.ZERO;
    }
    return new BalanceChange(krw, usd.negate());
  }

  // 원화가 들어온 뒤의 잔액(상한을 넘으면 거절)
  private BigDecimal krwBalanceAfter(BigDecimal incoming) {
    BigDecimal balance = this.balanceKrw.add(incoming);
    if (balance.compareTo(MAX_BALANCE_KRW) > 0) {
      throw new AccountException(AccountResponse.KRW_BALANCE_LIMIT_EXCEEDED);
    }
    return balance;
  }

  // 달러가 들어오거나 나간 뒤의 잔액(상한을 넘으면 거절)
  private BigDecimal usdBalanceAfter(BigDecimal change) {
    BigDecimal balance = this.balanceUsd.add(change);
    if (balance.compareTo(MAX_BALANCE_USD) > 0) {
      throw new AccountException(AccountResponse.USD_BALANCE_LIMIT_EXCEEDED);
    }
    return balance;
  }

  // 원화 / 달러 환율(소수 6자리)
  private static BigDecimal ratio(BigDecimal krw, BigDecimal usd) {
    return Amounts.roundExchangeRate(krw.divide(usd, 10, Amounts.ROUND_MODE));
  }
}
