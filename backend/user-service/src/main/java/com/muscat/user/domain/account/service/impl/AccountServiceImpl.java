package com.muscat.user.domain.account.service.impl;

import static com.muscat.user.common.enums.type.CurrencyType.KRW;

import com.muscat.commonlib.util.Amounts;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.common.exception.UniqueViolations;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.domain.account.dto.request.CreateAccountRequestDto;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.AccountService;
import com.muscat.user.domain.account.service.support.AccountDeletionPublisher;
import com.muscat.user.domain.account.service.support.AccountLogger;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 계좌 만들기 · 지우기 · 목록
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountServiceImpl implements AccountService {

  private final AccountRepository accountRepository;
  private final AccountHistoryRepository accountHistoryRepository;
  private final UserRepository userRepository;
  private final AccountLogger accountLogger;
  private final AccountDeletionPublisher accountDeletionPublisher;
  private final TransactionTemplate transactionTemplate;
  private final AppProperties appProperties;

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

  @Override
  @Transactional(readOnly = true)
  public List<Account> findAccountsByUserId(Long userId) {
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
}
