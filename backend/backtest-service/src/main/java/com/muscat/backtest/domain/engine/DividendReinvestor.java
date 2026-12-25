package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.constants.BacktestConstants.Money;
import com.muscat.backtest.common.constants.BacktestConstants.TransactionTrigger;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto.DividendPayment;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

// 배당 재투자: 배당락일 보유 주식 수로 받은 세후 배당 전부로 지급일이나 그 뒤 첫 거래일 종가에 더 삼
public final class DividendReinvestor {

  /** 배당 하나의 배당락일 · 주당 배당(USD)과 더 사려는 날 · 더 사는 날 · 종가(USD) */
  public record Plan(LocalDate exDate, BigDecimal amount, LocalDate planned, LocalDate tradedOn, BigDecimal price) {

    // 받은 주식 수의 세후 배당(세전 배당과 세금을 저마다 두 자리로 반올림)
    BigDecimal afterTax(BigDecimal shares, BigDecimal taxRate) {
      return BacktestCalculations.afterDividendTax(gross(shares), taxRate, true);
    }

    BigDecimal gross(BigDecimal shares) {
      return amount.multiply(shares).setScale(Money.SCALE, Money.ROUNDING_MODE);
    }

    // 세후 배당으로 더 사는 주식 수(수수료 없음)
    BigDecimal shares(BigDecimal afterTax) {
      return afterTax.divide(price, Money.SHARES_SCALE, Money.ROUNDING_MODE);
    }
  }

  private DividendReinvestor() {}

  // until 까지 배당락일이 온 배당마다 더 사는 날(배당락일 순서, 쓸 수 있는 일봉이 하나도 없으면 빈 목록)
  public static List<Plan> plan(@Nullable DividendHistoryDto history, Collection<OHLCPriceDto> candles, LocalDate until) {
    if (history == null || history.getDividends() == null) {
      return List.of();
    }
    NavigableMap<LocalDate, BigDecimal> closes = new TreeMap<>();
    candles.stream()
      .filter(candle -> PriceLookup.isUsable(candle) && !candle.date().isAfter(until))
      .forEach(candle -> closes.put(candle.date(), PriceLookup.effectiveClose(candle)));
    if (closes.isEmpty()) {
      return List.of();
    }
    return history.getDividends().stream()
      .filter(dividend -> dividend.getExDate() != null && !dividend.getExDate().isAfter(until))
      .filter(dividend -> Decimals.isPositive(dividend.getAmount()))
      .sorted(Comparator.comparing(DividendPayment::getExDate))
      .map(dividend -> plan(dividend, closes, until))
      .toList();
  }

  // 지급일(없거나 until 뒤면 배당락일)이나 그 뒤 첫 거래일, 그런 날이 없으면 앞 마지막 거래일 종가(배당락일 앞이면 배당락일에 삼)
  private static Plan plan(DividendPayment dividend, NavigableMap<LocalDate, BigDecimal> closes, LocalDate until) {
    LocalDate exDate = dividend.getExDate();
    LocalDate payDate = dividend.getPayDate();
    LocalDate planned = payDate != null && !payDate.isBefore(exDate) && !payDate.isAfter(until) ? payDate : exDate;
    Map.Entry<LocalDate, BigDecimal> close = closes.ceilingEntry(planned);
    if (close == null) {
      close = closes.lastEntry();
    }
    LocalDate tradedOn = close.getKey().isBefore(exDate) ? exDate : close.getKey();
    return new Plan(exDate, dividend.getAmount(), planned, tradedOn, close.getValue());
  }

  // 배당마다 배당락일 전에 산 주식 수로 더 산 거래를 남긴 재투자 금액 합(USD), asCost 면 배당을 달러 원가로 남기고 더 사기 전에 더 사는 날을 beforeBuy 에 넘김
  public static BigDecimal reinvest(List<StrategyTransaction> transactions, List<Plan> plans, BigDecimal taxRate,
                                    TradeFx fx, boolean asCost, Consumer<LocalDate> beforeBuy) {
    BigDecimal reinvested = BigDecimal.ZERO;
    for (Plan plan : plans) {
      beforeBuy.accept(plan.tradedOn());
      BigDecimal held = transactions.stream()
        .filter(tx -> BacktestCalculations.receivesDividend(tx.tradedOn(), plan.exDate()))
        .map(StrategyTransaction::getShares)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
      BigDecimal afterTax = plan.afterTax(held, taxRate);
      if (!Decimals.isPositive(afterTax)) {
        continue;
      }
      transactions.add(StrategyTransaction.reinvestment(new StrategyTransaction.Order(null, null, plan.planned(),
        plan.tradedOn(), plan.price(), fx.on(plan.tradedOn()), fx.defaultDate(plan.tradedOn()),
        TransactionTrigger.DIVIDEND_REINVESTMENT), plan.shares(afterTax), asCost ? afterTax : null));
      reinvested = reinvested.add(afterTax);
    }
    return reinvested;
  }
}
