package com.muscat.trade.domain.service.support;

import com.muscat.trade.domain.entity.AccountProfitDaily;
import com.muscat.trade.domain.repository.AccountProfitDailyRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// 계좌 수익 흐름 저장분을 그 날짜부터 새 줄로 바꿈
@Component
@RequiredArgsConstructor
public class AccountProfitStore {

  private final AccountProfitDailyRepository accountProfitDailyRepository;
  private final TradeRepository tradeRepository;

  // 같은 계좌의 저장과 계좌 삭제는 잠금으로 하나씩(체결이 없으면 지워진 계좌라 새 줄을 안 넣음), 같은 날짜 새 줄이 유니크 제약에 걸리지 않게 삭제를 insert 전에 DB 에 반영
  @Transactional
  public void replaceFrom(Long accountId, LocalDate from, List<AccountProfitDaily> rows) {
    accountProfitDailyRepository.lockAccount(accountId);
    accountProfitDailyRepository.deleteByAccountIdAndTradeDateGreaterThanEqual(accountId, from);
    accountProfitDailyRepository.flush();
    if (tradeRepository.existsByAccountId(accountId)) {
      accountProfitDailyRepository.saveAll(rows);
    }
  }
}
