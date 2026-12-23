package com.muscat.user.domain.account.repository;

import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountHistoryRepository extends JpaRepository<AccountHistory, Long> {

  // 계좌 삭제 시 관련된 모든 거래 내역 삭제
  void deleteByAccount(Account account);

  List<AccountHistory> findByAccount_User_IdAndTransactionTypeOrderByCreatedAtAscIdAsc(
    Long userId, TransactionType transactionType);

}
