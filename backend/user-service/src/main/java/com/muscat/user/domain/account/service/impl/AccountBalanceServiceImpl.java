package com.muscat.user.domain.account.service.impl;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;
import static com.muscat.user.common.enums.type.CurrencyType.USD;

import com.muscat.commonlib.dto.FxRateDto;
import com.muscat.commonlib.dto.FxRateRangeDto;
import com.muscat.commonlib.exception.BaseException;
import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.commonlib.util.Amounts;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeCalculationResult;
import com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto;
import com.muscat.user.domain.account.dto.response.OrderBalanceDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.port.MarketDataPort;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.AccountBalanceService;
import com.muscat.user.domain.account.service.AccountHistoryService;
import com.muscat.user.domain.account.service.support.AccountCalculator;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.account.service.support.IdempotencyGuard;
import com.muscat.user.domain.account.service.support.LedgerReferences;
import java.math.BigDecimal;
import java.math.RoundingMode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 잔액 조회 · 입금 · 환전 · 환율(환율 조회는 DB 트랜잭션 밖, 트랜잭션은 DB 를 쓰는 곳에만)
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountBalanceServiceImpl implements AccountBalanceService {

  // 잔액 부족 오류 코드(공통 오류 코드)
  private static final String INSUFFICIENT_BALANCE_CODE = "INSUFFICIENT_BALANCE";

  private final AccountRepository accountRepository;
  private final AccountHistoryService accountHistoryService;
  private final AccountCalculator accountCalculator;
  private final AccountLogger accountLogger;
  private final MarketDataPort marketDataPort;
  private final TransactionTemplate transactionTemplate;
  private final IdempotencyGuard idempotencyGuard;
  private final AppProperties appProperties;

  // 계좌 잔액 조회 (현재 환율 기준 총 자산 포함)
  @Override
  public BalanceResponseDto getAccountBalance(Long accountId, Long userId) {
    Account account = accountRepository.findByIdAndUserId(accountId, userId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

    BigDecimal currentExchangeRate = currentRateOrFallback();

    return BalanceResponseDto.of(account, currentExchangeRate, accountCalculator);
  }

  @Override
  public OrderBalanceDto getOrderBalance(Long accountId, Long userId) {
    return accountRepository.findByIdAndUserId(accountId, userId)
      .map(OrderBalanceDto::from)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));
  }

  // KRW 입금 처리
  @Override
  public void depositKrw(Long accountId, Long userId, BigDecimal krwAmount, IdempotencyKey key) {
    runOnce(userId, key, IdempotencyKey.fingerprint("DEPOSIT_KRW", accountId, krwAmount),
      () -> {},
      () -> applyDepositKrw(accountId, userId, krwAmount));
  }

  // 잠금 · 잔액 변경 · 내역
  private void applyDepositKrw(Long accountId, Long userId, BigDecimal krwAmount) {
    Account account = accountRepository.findByIdAndUserIdWithLock(accountId, userId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

    krwAmount = Amounts.roundKrw(krwAmount);

    if (krwAmount.compareTo(new BigDecimal("50000000")) > 0) {
      accountLogger.logLargeTransaction(accountId, "KRW_DEPOSIT", krwAmount, KRW.name());
    }

    // 검증 + 상태 변경
    account.depositKrw(krwAmount);

    // 인프라 처리 (Service 책임)
    String referenceId = LedgerReferences.next(TransactionType.DEPOSIT);
    accountHistoryService.createDepositHistory(
      accountId, krwAmount, CurrencyType.KRW.name(),
      "KRW 입금", referenceId);

    accountLogger.logKrwDeposit(accountId, krwAmount, referenceId);

    log.info("KRW 입금 완료: 계좌={}, 입금액={}", accountId, Amounts.formatAmount(krwAmount, KRW.name()));
  }

  // KRW → USD 환전 처리 (수수료 없음)
  @Override
  public void exchangeKrwToUsd(Long accountId, Long userId, BigDecimal krwAmount,
                               BigDecimal exchangeRate, IdempotencyKey key) {
    runOnce(userId, key, IdempotencyKey.fingerprint("EXCHANGE_KRW_TO_USD", accountId, krwAmount, exchangeRate),
      () -> validateExchangeRate(exchangeRate),
      () -> applyKrwToUsd(accountId, userId, krwAmount, exchangeRate));
  }

  // 잠금 · 잔액 변경 · 내역 · 이벤트
  private void applyKrwToUsd(Long accountId, Long userId, BigDecimal krwAmount, BigDecimal exchangeRate) {
    Account account = accountRepository.findByIdAndUserIdWithLock(accountId, userId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));
    accountLogger.logExchangeStart(accountId, KRW.name(), USD.name(), krwAmount, exchangeRate);

    exchangeRate = Amounts.roundExchangeRate(exchangeRate);

    // 잔액 검사 실패는 오류 코드로 구분
    try {
      accountCalculator.validateExchangeRequest(account, krwAmount, KRW.name());
    } catch (BaseException e) {
      if (INSUFFICIENT_BALANCE_CODE.equals(e.getErrorCode())) {
        accountLogger.logInsufficientBalance(accountId, KRW.name(),
          krwAmount, account.getBalanceKrw());
      }
      throw e;
    }

    ExchangeCalculationResult calculation = accountCalculator.calculateExchangeWithCommission(
      account, krwAmount, KRW.name(), USD.name(), exchangeRate);

    if (krwAmount.compareTo(new BigDecimal("10000000")) > 0) {
      accountLogger.logLargeTransaction(accountId, "KRW_TO_USD", krwAmount, KRW.name());
    }

    BigDecimal totalDeduction = calculation.getTotalKrwDeduction();
    account.alignExchangeTotals();
    BigDecimal newAvgRate = accountCalculator.calculateNewAverageRate(account, krwAmount,
      exchangeRate);

    // 검증 + 상태 변경
    account.executeExchangeKrwToUsd(totalDeduction, calculation.getFinalAmount(),
      newAvgRate, krwAmount);

    String referenceId = LedgerReferences.next(TransactionType.EXCHANGE);

    accountHistoryService.createExchangeHistory(
      accountId, CurrencyType.KRW.name(), CurrencyType.USD.name(),
      krwAmount, calculation.getFinalAmount(), exchangeRate,
      String.format("KRW → USD 환전 (환율: %s)", exchangeRate),
      referenceId);

    accountLogger.logExchangeComplete(accountId, calculation, account, referenceId);

    log.info("KRW→USD 환전 완료: 계좌={}, {}, 평균환율={}",
      accountId, calculation.getSummary(), account.getAvgExchangeRate());
  }

  // USD → KRW 환전 처리
  @Override
  public void exchangeUsdToKrw(Long accountId, Long userId, BigDecimal usdAmount,
                               BigDecimal exchangeRate, IdempotencyKey key) {
    runOnce(userId, key, IdempotencyKey.fingerprint("EXCHANGE_USD_TO_KRW", accountId, usdAmount, exchangeRate),
      () -> validateExchangeRate(exchangeRate),
      () -> applyUsdToKrw(accountId, userId, usdAmount, exchangeRate));
  }

  // 잠금 · 잔액 변경 · 내역 · 이벤트
  private void applyUsdToKrw(Long accountId, Long userId, BigDecimal usdAmount, BigDecimal exchangeRate) {
    Account account = accountRepository.findByIdAndUserIdWithLock(accountId, userId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));
    accountLogger.logExchangeStart(accountId, USD.name(), KRW.name(), usdAmount, exchangeRate);

    exchangeRate = Amounts.roundExchangeRate(exchangeRate);

    try {
      accountCalculator.validateExchangeRequest(account, usdAmount, USD.name());
    } catch (BaseException e) {
      if (INSUFFICIENT_BALANCE_CODE.equals(e.getErrorCode())) {
        accountLogger.logInsufficientBalance(accountId, USD.name(),
          usdAmount, account.getBalanceUsd());
      }
      throw e;
    }

    ExchangeCalculationResult calculation = accountCalculator.calculateExchangeWithCommission(
      account, usdAmount, USD.name(), KRW.name(), exchangeRate);

    if (usdAmount.compareTo(new BigDecimal("10000")) > 0) {
      accountLogger.logLargeTransaction(accountId, "USD_TO_KRW", usdAmount, USD.name());
    }

    // 검증 + 상태 변경 + 평균환율 리셋
    account.executeExchangeUsdToKrw(usdAmount, calculation.getFinalAmount());

    if (account.getBalanceUsd().compareTo(BigDecimal.ZERO) == 0) {
      log.debug("USD 잔액 0 - 평균환율 리셋: accountId={}", accountId);
    }
    String referenceId = LedgerReferences.next(TransactionType.EXCHANGE);

    accountHistoryService.createExchangeHistory(
      accountId, CurrencyType.USD.name(), CurrencyType.KRW.name(),
      usdAmount, calculation.getBeforeCommissionAmount(), exchangeRate,
      String.format("USD → KRW 환전 (환율: %s)", exchangeRate),
      referenceId);

    accountLogger.logExchangeComplete(accountId, calculation, account, referenceId);

    log.info("USD→KRW 환전 완료: 계좌={}, {}",
      accountId, calculation.getSummary());
  }

  // 키가 있으면 끝난 요청인지 먼저 보고 트랜잭션 첫 줄에서 키를 차지(키 충돌은 먼저 끝난 요청의 결과)
  private void runOnce(Long userId, IdempotencyKey key, String fingerprint,
                       Runnable beforeTransaction, Runnable inTransaction) {
    if (key != null && idempotencyGuard.isDone(userId, key, fingerprint)) {
      return;
    }
    beforeTransaction.run();
    try {
      transactionTemplate.executeWithoutResult(status -> {
        if (key != null) {
          idempotencyGuard.claim(userId, key, fingerprint);
        }
        inTransaction.run();
      });
    } catch (DataIntegrityViolationException e) {
      if (key == null || !idempotencyGuard.isDone(userId, key, fingerprint)) {
        throw e;
      }
    }
  }

  // 현재 USD/KRW 환율(못 받거나 정상 범위 밖이면 환율 서비스 오류)
  @Override
  public BigDecimal getCurrentExchangeRate() {
    BigDecimal rate = latestValidRate();
    if (rate == null) {
      throw new AccountException(AccountResponse.EXCHANGE_RATE_SERVICE_ERROR);
    }
    return rate;
  }

  // 최신 환율, 못 받으면 설정의 고정 대체 환율
  private BigDecimal currentRateOrFallback() {
    BigDecimal rate = latestValidRate();
    if (rate != null) {
      return rate;
    }
    BigDecimal fallbackRate = appProperties.getExchangeRate().getFallbackRate();
    log.info("Fallback 환율 사용: {}", fallbackRate);
    accountLogger.logExchangeRateFallback(fallbackRate, "Market-data 서비스 연결 실패");
    return Amounts.roundExchangeRate(fallbackRate);
  }

  // market-data 의 최신 환율(못 받거나 정상 범위 밖이면 null)
  private BigDecimal latestValidRate() {
    try {
      FxRateDto response = marketDataPort.getLatestFxRate();
      log.debug("Market-data 응답: response={}, rate={}",
        response,
        response != null ? response.rate() : "null");

      if (response != null && response.rate() != null) {
        BigDecimal rate = Amounts.roundExchangeRate(response.rate());
        AppProperties.ExchangeRateSettings settings = appProperties.getExchangeRate();
        if (rate.compareTo(settings.getMinValidRate()) >= 0 && rate.compareTo(settings.getMaxValidRate()) <= 0) {
          log.info("환율 조회 성공: {} (일자: {})", rate, response.date());
          return rate;
        }
        log.warn("비정상적인 환율 감지: {}", rate);
        accountLogger.logAbnormalExchangeRate(rate, "MarketDataService에서 조회된 환율");
      }
    } catch (Exception e) {
      log.warn("환율 조회 실패: {}", e.getMessage());
    }
    return null;
  }

  // 정수 범위(최저는 내리고 최고는 올려 ±허용 비율보다 좁아지지 않게)
  @Override
  public ExchangeRateRangeDto getExchangeRateRange() {
    AppProperties.ExchangeRateSettings settings = appProperties.getExchangeRate();
    BigDecimal low = settings.getExchangeFallbackMin();
    BigDecimal high = settings.getExchangeFallbackMax();
    FxRateRangeDto stored = marketDataPort.getFxRateRange();
    if (stored != null && stored.min() != null && stored.max() != null) {
      low = stored.min().multiply(BigDecimal.ONE.subtract(settings.getExchangeTolerance()));
      high = stored.max().multiply(BigDecimal.ONE.add(settings.getExchangeTolerance()));
    } else {
      log.warn("환율 범위를 못 받아 대체 범위를 씀: {} ~ {}", low, high);
    }
    return new ExchangeRateRangeDto(low.setScale(0, RoundingMode.FLOOR), high.setScale(0, RoundingMode.CEILING));
  }

  // 환전 환율의 허용 범위 검사
  private void validateExchangeRate(BigDecimal exchangeRate) {
    ExchangeRateRangeDto range = getExchangeRateRange();
    if (exchangeRate == null || exchangeRate.compareTo(range.min()) < 0 || exchangeRate.compareTo(range.max()) > 0) {
      throw new AccountException(AccountResponse.INVALID_EXCHANGE_RATE);
    }
  }
}
