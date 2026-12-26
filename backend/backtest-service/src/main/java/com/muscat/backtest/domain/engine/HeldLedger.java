package com.muscat.backtest.domain.engine;

import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.calculation.RunningBooks;
import com.muscat.backtest.domain.calculation.StrategyCalculator;
import com.muscat.backtest.domain.model.StrategyTransaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// 뒤에 거래가 더해지는 목록에서 받은 날짜까지의 보유(날짜를 옮기면 새로 든 거래만 더함)
final class HeldLedger {

  private final List<StrategyTransaction> transactions;
  // 목록에서 가져온 거래 수와 아직 날짜가 안 된 거래
  private int taken;
  private final List<StrategyTransaction> waiting = new ArrayList<>();
  private LocalDate until = LocalDate.MIN;
  private BigDecimal shares = BigDecimal.ZERO;
  private BigDecimal costUsd = BigDecimal.ZERO;
  private RunningBooks books = new RunningBooks();

  HeldLedger(List<StrategyTransaction> transactions) {
    this.transactions = transactions;
  }

  // 받은 날짜까지로 옮김(이미 지나온 날짜의 거래가 뒤늦게 더해졌으면 처음부터 다시)
  void advance(LocalDate date) {
    waiting.addAll(transactions.subList(taken, transactions.size()));
    taken = transactions.size();
    List<StrategyTransaction> due = upTo(date, waiting);
    waiting.removeIf(tx -> !tx.tradedOn().isAfter(date));
    if (due.stream().anyMatch(tx -> tx.tradedOn().isBefore(until))) {
      shares = BigDecimal.ZERO;
      costUsd = BigDecimal.ZERO;
      books = new RunningBooks();
      due = upTo(date, transactions);
    }
    due.stream().sorted(Comparator.comparing(StrategyTransaction::tradedOn)).forEach(this::add);
    until = date;
  }

  BigDecimal shares() {
    return shares;
  }

  // 보유분 원가(USD)
  BigDecimal costUsd() {
    return costUsd;
  }

  // 실현 이익과 보유분 원화 원가
  CapitalGainsTaxCalculator.Books books() {
    return books.books();
  }

  private void add(StrategyTransaction tx) {
    costUsd = StrategyCalculator.costAfter(costUsd, shares, tx);
    shares = shares.add(tx.getShares());
    books.add(tx);
  }

  private static List<StrategyTransaction> upTo(LocalDate date, List<StrategyTransaction> transactions) {
    return transactions.stream().filter(tx -> !tx.tradedOn().isAfter(date)).toList();
  }
}
