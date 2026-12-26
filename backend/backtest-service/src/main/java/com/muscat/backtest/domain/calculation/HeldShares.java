package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.domain.model.StrategyTransaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;

// 뒤에 거래가 더해지는 목록에서 배당락일 전에 산 주식 수(빠른 배당락일부터 셈)
public final class HeldShares {

  private final List<StrategyTransaction> transactions;
  private int taken;
  // 아직 배당락일 앞이 아닌 거래(거래일 순서)
  private final Queue<StrategyTransaction> waiting =
    new PriorityQueue<>(Comparator.comparing(StrategyTransaction::tradedOn));
  private BigDecimal shares = BigDecimal.ZERO;

  public HeldShares(List<StrategyTransaction> transactions) {
    this.transactions = transactions;
  }

  public BigDecimal before(LocalDate exDate) {
    waiting.addAll(transactions.subList(taken, transactions.size()));
    taken = transactions.size();
    while (!waiting.isEmpty() && BacktestCalculations.receivesDividend(waiting.peek().tradedOn(), exDate)) {
      shares = shares.add(waiting.remove().getShares());
    }
    return shares;
  }
}
