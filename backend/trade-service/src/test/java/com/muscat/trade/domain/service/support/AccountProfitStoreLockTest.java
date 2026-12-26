package com.muscat.trade.domain.service.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.trade.domain.entity.AccountProfitDaily;
import com.muscat.trade.domain.repository.AccountProfitDailyRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("계좌 수익 흐름 저장 순서")
class AccountProfitStoreLockTest {

  private static final long ACCOUNT_ID = 20L;
  private static final LocalDate FROM = LocalDate.of(2024, 1, 2);
  private static final List<AccountProfitDaily> ROWS = List.of(mock(AccountProfitDaily.class));

  @Mock
  private AccountProfitDailyRepository accountProfitDailyRepository;

  @Mock
  private TradeRepository tradeRepository;

  @InjectMocks
  private AccountProfitStore accountProfitStore;

  @Test
  @DisplayName("계좌 잠금을 잡은 뒤 체결이 남은 계좌만 저장분을 바꾼다")
  void replaceFrom_SavesWhenTradesRemain() {
    given(tradeRepository.existsByAccountId(ACCOUNT_ID)).willReturn(true);

    accountProfitStore.replaceFrom(ACCOUNT_ID, FROM, ROWS);

    InOrder order = inOrder(accountProfitDailyRepository, tradeRepository);
    order.verify(accountProfitDailyRepository).lockAccount(ACCOUNT_ID);
    order.verify(accountProfitDailyRepository).deleteByAccountIdAndTradeDateGreaterThanEqual(ACCOUNT_ID, FROM);
    order.verify(tradeRepository).existsByAccountId(ACCOUNT_ID);
    order.verify(accountProfitDailyRepository).saveAll(ROWS);
  }

  @Test
  @DisplayName("계산하는 동안 계좌가 지워져 체결이 없으면 새 줄을 넣지 않는다")
  void replaceFrom_SkipsDeletedAccount() {
    given(tradeRepository.existsByAccountId(ACCOUNT_ID)).willReturn(false);

    accountProfitStore.replaceFrom(ACCOUNT_ID, FROM, ROWS);

    verify(accountProfitDailyRepository, never()).saveAll(any());
  }
}
