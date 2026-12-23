package com.muscat.user.domain.account.service.impl;

import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.domain.account.dto.response.ExchangeRecordDto;
import com.muscat.user.domain.account.repository.AccountHistoryRepository;
import com.muscat.user.domain.account.service.AccountHistoryService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccountHistoryServiceImpl implements AccountHistoryService {

  private final AccountHistoryRepository accountHistoryRepository;

  @Override
  public List<ExchangeRecordDto> getExchangeRecords(Long userId) {
    return accountHistoryRepository
      .findByAccount_User_IdAndTransactionTypeOrderByCreatedAtAscIdAsc(userId, TransactionType.EXCHANGE)
      .stream()
      .map(ExchangeRecordDto::from)
      .toList();
  }
}
