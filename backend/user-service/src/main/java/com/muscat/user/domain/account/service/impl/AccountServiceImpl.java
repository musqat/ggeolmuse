package com.muscat.user.domain.account.service.impl;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;
import static com.muscat.user.common.enums.type.CurrencyType.USD;

import com.muscat.commonlib.dto.FxRateDto;
import com.muscat.commonlib.dto.FxRateRangeDto;
import com.muscat.commonlib.exception.BaseException;
import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.commonlib.util.Amounts;
import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.enums.type.LedgerSource;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.common.exception.UniqueViolations;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.dto.response.BalanceResponseDto;
import com.muscat.user.domain.account.dto.response.ExchangeCalculationResult;
import com.muscat.user.domain.account.dto.response.ExchangeRateRangeDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.entity.DividendSettlement;
import com.muscat.user.domain.account.port.MarketDataPort;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.DividendSettlementRepository;
import com.muscat.user.domain.account.service.AccountHistoryService;
import com.muscat.user.domain.account.service.AccountService;
import com.muscat.user.domain.account.service.support.AccountCalculator;
import com.muscat.user.domain.account.service.support.AccountDeletionPublisher;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.account.service.support.IdempotencyGuard;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 계좌 · 환전 · 잔액(환율 조회는 DB 트랜잭션 밖, 트랜잭션은 DB 를 쓰는 곳에만)
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountServiceImpl implements AccountService {

  // 잔액 부족 오류 코드(공통 오류 코드)
  private static final String INSUFFICIENT_BALANCE_CODE = "INSUFFICIENT_BALANCE";

  private final AccountRepository accountRepository;
  private final AccountHistoryRepository accountHistoryRepository;
  private final UserRepository userRepository;
  private final AccountHistoryService accountHistoryService;
  private final AccountCalculator accountCalculator;
  private final AccountLogger accountLogger;
  private final MarketDataPort marketDataPort;
  private final AccountDeletionPublisher accountDeletionPublisher;
  private final DividendSettlementRepository dividendSettlementRepository;
  private final TransactionTemplate transactionTemplate;
  private final IdempotencyGuard idempotencyGuard;
  private final AppProperties appProperties;
  private final Clock clock;


  // 새 계좌 생성 (초기 KRW 잔액 설정)
  @Override
  @Transactional
  public Account createAccount(Long userId, CreateAccountRequestDto request) {
    User user = userRepository.findById(userId)
      .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));

    if (accountRepository.existsByUserIdAndAccountName(userId, request.getAccountName())) {
      throw new AccountException(AccountResponse.DUPLICATE_ACCOUNT_NAME);
    }

    // 확인과 저장 사이에 같은 이름이 먼저 들어오면 유일 제약이 막음
    try {
      return saveNewAccount(user, request.getAccountName(), request.getCommissionRate(),
        request.getSlippageRate() != null ? request.getSlippageRate() : Account.DEFAULT_SLIPPAGE_RATE);
    } catch (DataIntegrityViolationException e) {
      if (UniqueViolations.of(e, "ux_account_user_name")) {
        throw new AccountException(AccountResponse.DUPLICATE_ACCOUNT_NAME);
      }
      throw e;
    }
  }

  @Override
  @Transactional
  public Account createDefaultAccount(User user) {
    return saveNewAccount(user, Account.DEFAULT_ACCOUNT_NAME, Account.DEFAULT_COMMISSION_RATE, Account.DEFAULT_SLIPPAGE_RATE);
  }

  // 초기 원화를 넣은 새 계좌 저장
  private Account saveNewAccount(User user, String accountName, BigDecimal commissionRate, BigDecimal slippageRate) {
    Long userId = user.getId();
    BigDecimal initialKrw = appProperties.getAccount().getInitialKrwAmount();
    Account account = Account.builder()
      .user(user)
      .accountNumber(generateUniqueAccountNumber())
      .accountName(accountName)
      .balanceKrw(Amounts.roundKrw(initialKrw))
      .ledgerOpeningKrw(Amounts.roundKrw(initialKrw))
      .balanceUsd(BigDecimal.ZERO)
      .totalExchangedKrw(BigDecimal.ZERO)
      .avgExchangeRate(BigDecimal.ZERO)
      .commissionRate(commissionRate)
      .slippageRate(slippageRate)
      .build();

    Account savedAccount = accountRepository.save(account);
    accountRepository.flush();

    accountLogger.logAccountCreation(userId, savedAccount.getId(),
      savedAccount.getAccountNumber(), initialKrw);

    log.info("계좌 생성 완료: 사용자={}, 계좌번호={}, 초기금액={}",
      userId, savedAccount.getAccountNumber(), Amounts.formatAmount(initialKrw, KRW.name()));

    return savedAccount;
  }

  // 사용자의 모든 계좌 목록 조회
  @Override
  @Transactional(readOnly = true)
  public List<Account> getUserAccounts(Long userId) {
    return accountRepository.findByUserIdWithUser(userId);
  }

  // 계좌 삭제(삭제 기록은 트랜잭션 안에서 남기고 이벤트는 커넥션을 돌려준 뒤 보냄)
  @Override
  public void deleteAccount(Long accountId, Long userId) {
    transactionTemplate.executeWithoutResult(status -> {
      Account account = accountRepository.findByIdAndUserIdWithLock(accountId, userId)
        .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

      // 잔액이 있어도 지우고 잔액은 로그에 남김
      log.info("계좌 삭제 요청: accountId={}, KRW잔액={}, USD잔액={}",
        accountId, account.getBalanceKrw(), account.getBalanceUsd());

      // 계좌 거래 내역 먼저 삭제 (외래 키 제약 조건 해결)
      accountHistoryRepository.deleteByAccount(account);
      log.debug("계좌 거래 내역 삭제 완료: accountId={}", accountId);

      // trade 가 그 계좌의 체결 · 보유를 지우게 삭제 기록(계좌 행이 사라지기 전 값)
      String deletionReason = String.format("사용자 요청 (KRW: %s, USD: %s)",
        account.getBalanceKrw(), account.getBalanceUsd());
      accountDeletionPublisher.record(account, deletionReason);

      accountRepository.delete(account);

      log.info("계좌 삭제 완료: 사용자={}, 계좌ID={}, 계좌번호={}",
        userId, accountId, account.getAccountNumber());
    });
    accountDeletionPublisher.publish(accountId);
  }

  // 계좌 잔액 조회 (현재 환율 기준 총 자산 포함)
  @Override
  public BalanceResponseDto getAccountBalance(Long accountId, Long userId) {
    Account account = accountRepository.findByIdAndUserId(accountId, userId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

    BigDecimal currentExchangeRate = currentRateOrFallback();

    return BalanceResponseDto.of(account, currentExchangeRate, accountCalculator);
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

    String referenceId = generateReferenceId(TransactionType.EXCHANGE);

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
    String referenceId = generateReferenceId(TransactionType.EXCHANGE);

    accountHistoryService.createExchangeHistory(
      accountId, CurrencyType.USD.name(), CurrencyType.KRW.name(),
      usdAmount, calculation.getBeforeCommissionAmount(), exchangeRate,
      String.format("USD → KRW 환전 (환율: %s)", exchangeRate),
      referenceId);

    accountLogger.logExchangeComplete(accountId, calculation, account, referenceId);

    log.info("USD→KRW 환전 완료: 계좌={}, {}",
      accountId, calculation.getSummary());
  }

  // KRW 입금 처리
  @Override
  public void depositKrw(Long accountId, Long userId, BigDecimal krwAmount, IdempotencyKey key) {
    runOnce(userId, key, IdempotencyKey.fingerprint("DEPOSIT_KRW", accountId, krwAmount),
      () -> {},
      () -> applyDepositKrw(accountId, userId, krwAmount));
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
    String referenceId = generateReferenceId(TransactionType.DEPOSIT);
    accountHistoryService.createDepositHistory(
      accountId, krwAmount, CurrencyType.KRW.name(),
      "KRW 입금", referenceId);

    accountLogger.logKrwDeposit(accountId, krwAmount, referenceId);

    log.info("KRW 입금 완료: 계좌={}, 입금액={}", accountId, Amounts.formatAmount(krwAmount, KRW.name()));
  }

  // Trade 서비스 전용: USD 잔고 직접 업데이트
  @Override
  @Transactional
  public void updateUsdBalance(Long accountId, Long userId, BigDecimal usdAmount,
                               TransactionType type, String description) {
    requireUsdBalanceType(type);
    changeUsdBalance(validateAccountAccess(accountId, userId), usdAmount, type, description, false, null);
  }

  // 잠금으로 읽은 계좌의 USD 잔액 변경 · 내역(출처 번호는 체결 ID, 없으면 null)
  private void changeUsdBalance(Account account, BigDecimal usdAmount,
                                TransactionType type, String description, boolean allowNegative, String sourceId) {
    BigDecimal validatedAmount = validateUsdAmount(usdAmount);

    // 검증 + 상태 변경
    if (allowNegative) {
      account.applyDividendAdjustment(validatedAmount);
    } else {
      account.adjustUsdBalance(validatedAmount);
    }
    BigDecimal newBalance = account.getBalanceUsd();

    // 인프라 처리 (Service 책임)
    createTradeHistory(account, validatedAmount, newBalance, type, description, sourceId);

    log.info("USD 잔고 업데이트 완료: accountId={}, 변경금액={}, 변경후잔고={}",
      account.getId(), validatedAmount, newBalance);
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

  // 거래 완료 이벤트의 체결 금액만큼 계좌 USD 잔액 반영
  @Override
  @Transactional
  public void processTradeEvent(TradeCompletedEvent event) {
    log.info("처리 시작: TradeCompletedEvent - tradeId={}, userId={}, tradeType={}, totalAmount={}",
      event.getTradeId(), event.getUserId(), event.getTradeType(), event.getTotalAmount());

    Long userId = resolveUserId(event.getUserId());

    Long accountId = event.getAccountId();
    if (accountId == null) {
      log.error("계좌 ID 가 없는 거래 이벤트: tradeId={}, userId={}", event.getTradeId(), userId);
      throw new AccountException(AccountResponse.ACCOUNT_NOT_FOUND);
    }

    // 매수는 USD 잔액 감소(음수), 매도는 증가(양수)
    BigDecimal balanceChange;
    TransactionType type;
    String description;

    if (event.getTradeType() == TradeCompletedEvent.TradeType.BUY) {
      balanceChange = event.getTotalAmount().negate();
      type = TransactionType.TRADE_BUY;
      description = String.format("주식 매수: %s %s주 @ $%s (거래ID: %s)",
        event.getSymbol(), event.getQuantity(), event.getPrice(), event.getTradeId());
    } else if (event.getTradeType() == TradeCompletedEvent.TradeType.SELL) {
      balanceChange = event.getTotalAmount();
      type = TransactionType.TRADE_SELL;
      description = String.format("주식 매도: %s %s주 @ $%s (거래ID: %s)",
        event.getSymbol(), event.getQuantity(), event.getPrice(), event.getTradeId());
    } else {
      log.error("알 수 없는 거래 타입: {}", event.getTradeType());
      throw new AccountException(AccountResponse.INVALID_TRANSACTION_TYPE);
    }

    log.debug("잔액 변경 계산: tradeType={}, balanceChange={}", event.getTradeType(), balanceChange);

    requireUsdBalanceType(type);
    changeUsdBalance(validateAccountAccess(accountId, userId), balanceChange, type, description, false,
      String.valueOf(event.getTradeId()));
    log.info("거래 이벤트 처리 완료: tradeId={}, userId={}, accountId={}, balanceChange={}",
      event.getTradeId(), userId, accountId, balanceChange);
  }

  // 거래가 일어난 계좌 ID(계좌 ID 를 싣기 전에 나간 이벤트는 사용자의 첫 번째 계좌)

  @Override
  @Transactional
  public void applyDividendPayout(DividendPayoutEvent event) {
    // 계좌를 지운 뒤 도착한 몫은 넣을 곳이 없어 건너뜀
    if (!accountRepository.existsById(event.getAccountId())) {
      log.warn("지운 계좌로 온 배당 몫 건너뜀: accountId={}, symbol={}, exDate={}",
        event.getAccountId(), event.getSymbol(), event.getExDate());
      return;
    }
    Long userId = resolveUserId(event.getUserId());
    Account account = validateAccountAccess(event.getAccountId(), userId);
    LocalDate exDate = event.getExDate();
    Optional<DividendSettlement> settlement = dividendSettlementRepository
      .findByAccountIdAndSymbolAndExDate(account.getId(), event.getSymbol(), exDate);

    BigDecimal target = Amounts.roundUsd(event.getNetAmount());
    BigDecimal delta = target.subtract(settlement.map(DividendSettlement::getAmount).orElse(BigDecimal.ZERO));
    String basis = String.format("%s (기준일: %s, 주당: $%s × %s주)",
      event.getSymbol(), event.getExDate(), event.getDividendPerShare(), event.getQuantity());

    if (delta.signum() > 0) {
      changeUsdBalance(account, delta, TransactionType.DIVIDEND, "배당금 수령: " + basis, false, null);
    } else if (delta.signum() < 0) {
      changeUsdBalance(account, delta, TransactionType.DIVIDEND_REVERSAL, "배당 반환: " + basis, true, null);
    }

    if (settlement.isPresent()) {
      settlement.get().changeAmount(target, LocalDateTime.now(clock));
    } else if (target.signum() > 0) {
      dividendSettlementRepository.saveAndFlush(
        DividendSettlement.of(account.getId(), event.getSymbol(), exDate, target, LocalDateTime.now(clock)));
    }
    log.info("배당 몫 반영: accountId={}, symbol={}, exDate={}, 목표={}, 차이={}",
      account.getId(), event.getSymbol(), exDate, target, delta);
  }

  // 환전 환율의 허용 범위 검사
  private void validateExchangeRate(BigDecimal exchangeRate) {
    ExchangeRateRangeDto range = getExchangeRateRange();
    if (exchangeRate == null || exchangeRate.compareTo(range.min()) < 0 || exchangeRate.compareTo(range.max()) > 0) {
      throw new AccountException(AccountResponse.INVALID_EXCHANGE_RATE);
    }
  }

  // 중복되지 않는 계좌번호 생성 (최대 10번 시도)
  private String generateUniqueAccountNumber() {
    for (int i = 0; i < 10; i++) {
      String accountNumber = generateAccountNumber();
      if (!accountRepository.existsByAccountNumber(accountNumber)) {
        return accountNumber;
      }
    }
    throw new AccountException(AccountResponse.ACCOUNT_CREATION_FAILED);
  }

  // 랜덤 계좌번호 생성 (ACC + 13자리)
  private String generateAccountNumber() {
    return "ACC" + UUID.randomUUID().toString().replace("-", "").substring(0, 13).toUpperCase();
  }


  // 거래 참조 ID 생성
  private String generateReferenceId(TransactionType type) {
    return type.name() + "_" + System.currentTimeMillis() + "_" +
      UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }


  // 잠금으로 읽은 계좌(남의 계좌면 거절)
  private Account validateAccountAccess(Long accountId, Long userId) {
    Account account = accountRepository.findByIdWithLock(accountId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

    if (!account.getUser().getId().equals(userId)) {
      throw new AccountException(AccountResponse.ACCOUNT_ACCESS_DENIED);
    }

    return account;
  }

  // USD 금액 유효성 검증
  private BigDecimal validateUsdAmount(BigDecimal usdAmount) {
    if (usdAmount == null || usdAmount.compareTo(BigDecimal.ZERO) == 0) {
      throw new AccountException(AccountResponse.INVALID_DEPOSIT_AMOUNT);
    }
    return Amounts.roundUsd(usdAmount);
  }

  // USD 잔액을 바로 바꾸는 매매 · 배당의 잔액 변경 이벤트 종류
  // 매매 · 배당 종류만 USD 잔액을 바꿈
  private static void requireUsdBalanceType(TransactionType type) {
    if (type == TransactionType.DEPOSIT || type == TransactionType.EXCHANGE) {
      throw new AccountException(AccountResponse.INVALID_TRANSACTION_TYPE);
    }
  }

  // 매매 · 배당 내역 생성(달러 변화는 부호 그대로, 체결은 체결 ID 를 출처 번호로)
  private void createTradeHistory(Account account, BigDecimal usdAmount, BigDecimal newBalance,
                                  TransactionType transactionType, String description, String sourceId) {
    String referenceId = generateReferenceId(transactionType);

    AccountHistory history = AccountHistory.builder()
      .account(account)
      .transactionType(transactionType)
      .amount(usdAmount.abs())
      .currency(USD.name())
      .balanceAfter(newBalance)
      .referenceId(referenceId)
      .description(description)
      .deltaUsd(usdAmount)
      .sourceType(isTrade(transactionType) ? LedgerSource.TRADE : LedgerSource.DIVIDEND)
      .sourceId(sourceId)
      .build();

    accountHistoryRepository.save(history);
  }

  private static boolean isTrade(TransactionType type) {
    return type == TransactionType.TRADE_BUY || type == TransactionType.TRADE_SELL;
  }

  // 이벤트의 사용자 식별자(토큰 sub)로 DB 사용자 ID
  private Long resolveUserId(String keycloakId) {
    return userRepository.findByKeycloakId(keycloakId)
      .map(User::getId)
      .orElseThrow(() -> {
        log.error("사용자를 찾을 수 없음: keycloakId={}", keycloakId);
        return new AccountException(AccountResponse.ACCOUNT_NOT_FOUND);
      });
  }

  // 관리자 API

  @Override
  @Transactional(readOnly = true)
  public List<Account> findAccountsByUserId(Long userId) {
    return accountRepository.findByUserIdWithUser(userId);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<DividendSettlement> getDividendSettlements(int page, int size) {
    return dividendSettlementRepository.findAll(PageRequest.of(page, size, Sort.by("accountId", "symbol", "exDate")));
  }
}
