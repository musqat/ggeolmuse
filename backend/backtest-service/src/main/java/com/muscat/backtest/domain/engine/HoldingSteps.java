package com.muscat.backtest.domain.engine;

import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto.DividendPayment;
import com.muscat.backtest.domain.model.HoldingStep;
import com.muscat.backtest.domain.model.StrategyTransaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

// 단순 매수의 날짜별 보유 주식 수 · 현금
final class HoldingSteps {

  // 하루에 늘거나 준 주식 수 · 현금(USD)
  private record Change(BigDecimal shares, BigDecimal cash) {
    private Change plus(Change other) {
      return new Change(shares.add(other.shares), cash.add(other.cash));
    }
  }

  private HoldingSteps() {}

  // 거래 · 현금 배당이 있는 날마다 보유(현금은 사고 남은 달러에서 시작, 기간 끝 매도는 판 돈을 더함)
  static List<HoldingStep> of(List<StrategyTransaction> transactions, HoldingEvents.Result events, BigDecimal remainingCash,
                              NavigableMap<LocalDate, BigDecimal> cashDividends) {
    NavigableMap<LocalDate, Change> changes = new TreeMap<>();
    transactions.forEach(tx -> changes.merge(tx.tradedOn(),
      new Change(tx.getShares(), tx == events.endSale() ? tx.getProceeds() : BigDecimal.ZERO), Change::plus));
    cashDividends.forEach((date, usd) -> changes.merge(date, new Change(BigDecimal.ZERO, usd), Change::plus));
    List<HoldingStep> steps = new ArrayList<>();
    Change held = new Change(BigDecimal.ZERO, remainingCash);
    for (var change : changes.entrySet()) {
      held = held.plus(change.getValue());
      steps.add(new HoldingStep(change.getKey(), held.shares(), held.cash()));
    }
    return steps;
  }

  // 배당락일마다 배당락일 전에 산 주식 수로 받은 세후 배당(반올림 없음, 0 은 뺌)
  static NavigableMap<LocalDate, BigDecimal> cashDividends(DividendHistoryDto history, List<StrategyTransaction> transactions,
                                                           BigDecimal taxRate, LocalDate until) {
    NavigableMap<LocalDate, BigDecimal> received = new TreeMap<>();
    if (history == null || history.getDividends() == null) {
      return received;
    }
    for (DividendPayment dividend : history.getDividends()) {
      LocalDate exDate = dividend.getExDate();
      if (exDate == null || dividend.getAmount() == null || exDate.isAfter(until)) {
        continue;
      }
      BigDecimal held = transactions.stream()
        .filter(tx -> BacktestCalculations.receivesDividend(tx.tradedOn(), exDate))
        .map(StrategyTransaction::getShares)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
      if (held.signum() > 0 && dividend.getAmount().signum() > 0) {
        received.merge(exDate, BacktestCalculations.afterDividendTax(dividend.getAmount().multiply(held), taxRate, false),
          BigDecimal::add);
      }
    }
    return received;
  }
}
