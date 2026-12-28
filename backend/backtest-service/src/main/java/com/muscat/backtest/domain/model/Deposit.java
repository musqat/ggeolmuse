package com.muscat.backtest.domain.model;

import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

// 새로 넣은 돈 하나: 날짜 · 원화 · 그 날짜 환율
public record Deposit(LocalDate date, BigDecimal krw, BigDecimal fxRate) {

  // 거래에서 새로 넣은 원화를 날짜마다 합친 입금(날짜 순서, 첫 매수를 기다린 날이 있으면 첫 입금은 기다리기 시작한 날)
  public static List<Deposit> of(List<StrategyTransaction> transactions, List<DailyValue> dailyValues) {
    Map<LocalDate, Deposit> byDate = new TreeMap<>();
    transactions.stream()
      .filter(tx -> Decimals.isPositive(tx.getAmount()))
      .forEach(tx -> byDate.merge(tx.tradedOn(), new Deposit(tx.tradedOn(), tx.getAmount(), tx.getFxRate()),
        (kept, added) -> new Deposit(kept.date(), kept.krw().add(added.krw()), kept.fxRate())));
    List<Deposit> deposits = new ArrayList<>(byDate.values());
    if (!deposits.isEmpty() && !dailyValues.isEmpty()
      && dailyValues.getFirst().date().isBefore(deposits.getFirst().date())) {
      Deposit first = deposits.getFirst();
      deposits.set(0, new Deposit(dailyValues.getFirst().date(), first.krw(), first.fxRate()));
    }
    return deposits;
  }
}
