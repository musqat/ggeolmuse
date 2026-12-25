package com.muscat.backtest.domain.engine;

import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.model.SimulationContext;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// 단일 매수 배당: 배당락일 순서로 배당락일 주식 수만큼 받아 재투자하거나 현금으로 쌓음(배당마다 먼저 앞 연말 정리)
final class SimulationDividends {

  // 배당을 받은 뒤 주식 수 · 현금(USD) · 받은 세전 배당 합 · 재투자한 세후 배당 합 · 재투자 날짜
  record Result(BigDecimal shares, BigDecimal cash, BigDecimal gross, BigDecimal reinvested,
                List<LocalDate> reinvestDates) {}

  private SimulationDividends() {}

  // 세후 배당으로 지급일이나 그 뒤 첫 거래일 종가에 더 삼(원가는 세후 배당 × 산 날 환율)
  static Result reinvest(SimulationContext context, HoldingTrail trail, TradeFx fx, LocalDate until, BigDecimal shares,
                         BigDecimal cash) {
    BigDecimal taxRate = context.options().dividendTaxRate();
    BigDecimal held = shares;
    BigDecimal reinvested = BigDecimal.ZERO;
    BigDecimal gross = BigDecimal.ZERO;
    List<LocalDate> reinvestDates = new ArrayList<>();
    for (DividendReinvestor.Plan plan : DividendReinvestor.plan(context.dividendHistory(), context.priceMap().values(), until)) {
      held = trail.harvestBefore(plan.tradedOn(), held, cash);
      BigDecimal entitled = trail.sharesBefore(plan.exDate());
      BigDecimal afterTax = plan.afterTax(entitled, taxRate);
      if (!Decimals.isPositive(afterTax)) {
        continue;
      }
      BigDecimal bought = plan.shares(afterTax);
      held = held.add(bought);
      gross = gross.add(plan.gross(entitled));
      reinvested = reinvested.add(afterTax);
      reinvestDates.add(plan.tradedOn());
      trail.step(plan.tradedOn(), held, cash);
      trail.taxTrade(StrategyTransaction.reinvestment(new StrategyTransaction.Order(null, null, plan.planned(),
        plan.tradedOn(), plan.price(), fx.on(plan.tradedOn()), null, null), bought, afterTax));
    }
    return new Result(held, cash, gross, reinvested, reinvestDates);
  }

  // 세후 배당(반올림 없음)을 현금으로 쌓고 배당락일마다 보유 단계를 남김
  static Result keepAsCash(SimulationContext context, HoldingTrail trail, BigDecimal shares, BigDecimal cash) {
    BigDecimal taxRate = context.options().dividendTaxRate();
    BigDecimal held = shares;
    BigDecimal kept = cash;
    BigDecimal grossDividends = BigDecimal.ZERO;
    for (DividendHistoryDto.DividendPayment dividend : cashDividends(context)) {
      held = trail.harvestBefore(dividend.getExDate(), held, kept);
      BigDecimal gross = dividend.getAmount().multiply(held);
      grossDividends = grossDividends.add(gross);
      kept = kept.add(BacktestCalculations.afterDividendTax(gross, taxRate, false));
      trail.step(dividend.getExDate(), held, kept);
    }
    return new Result(held, kept, grossDividends, BigDecimal.ZERO, new ArrayList<>());
  }

  // 매수일 뒤 평가일까지 배당락일이 온 금액 있는 배당(배당락일 순서)
  private static List<DividendHistoryDto.DividendPayment> cashDividends(SimulationContext context) {
    if (context.dividendHistory() == null || context.dividendHistory().getDividends() == null) {
      return List.of();
    }
    LocalDate purchaseDate = context.purchaseData().date();
    return context.dividendHistory().getDividends().stream()
      .filter(d -> d.getExDate() != null && d.getAmount() != null)
      .filter(d -> BacktestCalculations.receivesDividend(purchaseDate, d.getExDate())
        && !d.getExDate().isAfter(context.valuationDate()))
      .sorted(Comparator.comparing(DividendHistoryDto.DividendPayment::getExDate))
      .toList();
  }
}
