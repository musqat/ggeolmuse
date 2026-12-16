package com.muscat.user.domain.account.service.impl;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;
import static com.muscat.user.common.enums.type.CurrencyType.USD;

import com.muscat.commonlib.util.Amounts;
import com.muscat.user.common.enums.response.AccountHistoryResponse;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.type.CurrencyType;
import com.muscat.user.common.enums.type.LedgerSource;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.common.exception.AccountHistoryException;
import com.muscat.user.domain.account.dto.response.ExchangeRecordDto;
import com.muscat.user.domain.account.dto.response.HistoryResponseDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.AccountHistoryService;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class AccountHistoryServiceImpl implements AccountHistoryService {

  private final AccountHistoryRepository accountHistoryRepository;
  private final AccountRepository accountRepository;

  // 입금 거래 내역 생성
  @Override
  @Transactional
  public HistoryResponseDto createDepositHistory(Long accountId, BigDecimal amount,
                                                 String currency, String description, String referenceId) {

    validateAmount(amount);
    validateCurrency(currency);

    Account account = getAccountByIdInternal(accountId);

    if (referenceId != null && accountHistoryRepository.existsByReferenceId(referenceId)) {
      throw new AccountHistoryException(AccountHistoryResponse.DUPLICATE_TRANSACTION);
    }

    BigDecimal balanceAfter = balanceAfter(account, currency);

    AccountHistory history = AccountHistory.builder()
      .account(account)
      .transactionType(TransactionType.DEPOSIT)
      .amount(amount)
      .currency(currency)
      .balanceAfter(balanceAfter)
      .description(description)
      .referenceId(referenceId)
      .deltaKrw(KRW.is(currency) ? amount : BigDecimal.ZERO)
      .deltaUsd(USD.is(currency) ? amount : BigDecimal.ZERO)
      .sourceType(LedgerSource.DEPOSIT)
      .build();

    AccountHistory savedHistory = accountHistoryRepository.save(history);
    log.info("입금 거래 내역 생성: accountId={}, amount={} {}", accountId, amount, currency);
    return HistoryResponseDto.from(savedHistory);
  }

  // 환전 거래 내역 생성
  @Override
  @Transactional
  public HistoryResponseDto createExchangeHistory(Long accountId, String fromCurrency,
                                                  String toCurrency, BigDecimal originalAmount, BigDecimal exchangedAmount,
                                                  BigDecimal exchangeRate, String description, String referenceId) {

    validateExchangeInputs(fromCurrency, toCurrency, originalAmount, exchangedAmount, exchangeRate);

    Account account = getAccountByIdInternal(accountId);

    if (referenceId != null && accountHistoryRepository.existsByReferenceId(referenceId)) {
      throw new AccountHistoryException(AccountHistoryResponse.DUPLICATE_TRANSACTION);
    }

    BigDecimal balanceAfter = balanceAfter(account, toCurrency);

    AccountHistory history = AccountHistory.builder()
      .account(account)
      .transactionType(TransactionType.EXCHANGE)
      .amount(exchangedAmount)
      .currency(toCurrency)
      .balanceAfter(balanceAfter)
      .description(description)
      .referenceId(referenceId)
      .fromCurrency(fromCurrency)
      .toCurrency(toCurrency)
      .exchangeRate(exchangeRate)
      .originalAmount(originalAmount)
      .deltaKrw(KRW.is(fromCurrency) ? originalAmount.negate() : exchangedAmount)
      .deltaUsd(USD.is(fromCurrency) ? originalAmount.negate() : exchangedAmount)
      .sourceType(LedgerSource.EXCHANGE)
      .build();

    AccountHistory savedHistory = accountHistoryRepository.save(history);
    log.info("환전 거래 내역 생성: accountId={}, {} {} -> {} {} (환율: {})",
      accountId, originalAmount, fromCurrency, exchangedAmount, toCurrency, exchangeRate);
    return HistoryResponseDto.from(savedHistory);
  }

  @Override
  public List<ExchangeRecordDto> getExchangeRecords(Long userId) {
    return accountHistoryRepository
      .findByAccount_User_IdAndTransactionTypeOrderByCreatedAtAscIdAsc(userId, TransactionType.EXCHANGE)
      .stream()
      .map(ExchangeRecordDto::from)
      .toList();
  }

  // 계좌 조회
  private Account getAccountByIdInternal(Long accountId) {
    return accountRepository.findById(accountId)
      .orElseThrow(() -> new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));
  }

  // 금액 유효성 검증
  private void validateAmount(BigDecimal amount) {
    Amounts.validatePositiveAmount(amount);
  }

  // 통화 유효성 검증
  private void validateCurrency(String currency) {
    if (CurrencyType.of(currency).isEmpty()) {
      throw new AccountHistoryException(AccountHistoryResponse.INVALID_CURRENCY);
    }
  }

  // 환전 입력값 검증
  private void validateExchangeInputs(String fromCurrency, String toCurrency,
                                      BigDecimal originalAmount, BigDecimal exchangedAmount,
                                      BigDecimal exchangeRate) {
    validateCurrency(fromCurrency);
    validateCurrency(toCurrency);

    if (fromCurrency.equals(toCurrency)) {
      throw new AccountHistoryException(AccountHistoryResponse.SAME_CURRENCY_EXCHANGE);
    }

    validateAmount(originalAmount);
    validateAmount(exchangedAmount);

    if (exchangeRate == null || exchangeRate.compareTo(BigDecimal.ZERO) <= 0) {
      throw new AccountHistoryException(AccountHistoryResponse.INVALID_EXCHANGE_RATE);
    }
  }

  // 거래 후 잔액: 잔액 변경이 이미 반영된 계좌의 해당 통화 잔액
  private BigDecimal balanceAfter(Account account, String currency) {
    CurrencyType type = CurrencyType.of(currency)
      .orElseThrow(() -> new AccountHistoryException(AccountHistoryResponse.INVALID_CURRENCY));
    return switch (type) {
      case KRW -> account.getBalanceKrw();
      case USD -> account.getBalanceUsd();
    };
  }
}
