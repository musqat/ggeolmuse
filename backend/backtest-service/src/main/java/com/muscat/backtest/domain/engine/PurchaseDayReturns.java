package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.response.PurchaseDayReturn;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Function;

// 기간의 거래일마다 당일에 샀다면 평가일까지의 총 수익률(단순 매수 시뮬레이션과 같은 수수료 · 슬리피지 · 배당 · 환율 계산)
public final class PurchaseDayReturns {

  /** 매수 조건과 평가일 값(주식 수가 있으면 투자 금액 대신, 재투자 날 · 가격은 배당마다 미리 정해 둔 값) */
  public record Inputs(BigDecimal investmentKrw, Integer shares, TradeCosts costs, boolean reinvest,
                       BigDecimal taxRate,
                       DividendHistoryDto dividendHistory, List<DividendReinvestor.Plan> reinvestments,
                       BigDecimal valuationPriceUsd, BigDecimal currentFxRate, LocalDate valuationDate) {}

  private PurchaseDayReturns() {}

  // 평가일 전의 쓸 수 있는 일봉마다 한 점(산 날 환율은 purchaseFx)
  public static List<PurchaseDayReturn> of(List<OHLCPriceDto> candles, Function<LocalDate, BigDecimal> purchaseFx,
                                           Inputs in) {
    List<PurchaseDayReturn> points = new ArrayList<>();
    for (OHLCPriceDto candle : candles) {
      LocalDate date = candle.date();
      if (!date.isBefore(in.valuationDate()) || !PriceLookup.isUsable(candle)) {
        continue;
      }
      points.add(returnOn(date, PriceLookup.effectiveClose(candle), purchaseFx.apply(date), in));
    }
    return points;
  }

  // 받은 날짜 종가 · 환율로 같은 투자 금액이나 같은 주식 수를 사서 평가일까지 보유했을 때(수수료 · 남은 현금 · 배당 재투자 또는 세후 현금 배당)
  private static PurchaseDayReturn returnOn(LocalDate date, BigDecimal priceUsd, BigDecimal fxRate, Inputs in) {
    SimulationCalculator.Purchase purchase = SimulationCalculator.purchase(in.investmentKrw(), in.shares(),
      priceUsd, fxRate, in.costs());
    BigDecimal investmentKrw = purchase.investmentKrw();
    BigDecimal usdAmount = purchase.usdAmount();
    BigDecimal shares = purchase.shares();
    BigDecimal remainingCash = purchase.remainingCash();

    BigDecimal cashDividendUsd = BigDecimal.ZERO;
    if (in.reinvest()) {
      shares = shares.add(reinvestedShares(date, shares, in));
    } else {
      BigDecimal total = BacktestCalculations.calculateTotalDividends(
        in.dividendHistory(), shares, date, in.valuationDate());
      if (Decimals.isPositive(total)) {
        cashDividendUsd = BacktestCalculations.afterDividendTax(total, in.taxRate(), false);
      }
    }

    BigDecimal currentValueUsd = shares.multiply(in.valuationPriceUsd());
    BigDecimal totalAssetKrw = Amounts.convertUsdToKrw(currentValueUsd, in.currentFxRate())
      .add(Decimals.isPositive(remainingCash) ? Amounts.convertUsdToKrw(remainingCash, in.currentFxRate()) : BigDecimal.ZERO)
      .add(Decimals.isPositive(cashDividendUsd) ? Amounts.convertUsdToKrw(cashDividendUsd, in.currentFxRate()) : BigDecimal.ZERO);
    BigDecimal totalAssetUsd = currentValueUsd.add(remainingCash).add(cashDividendUsd);

    return new PurchaseDayReturn(date,
      Amounts.roundUsd(Amounts.calculateReturnRate(investmentKrw, totalAssetKrw)),
      Amounts.roundUsd(Amounts.calculateReturnRate(usdAmount, totalAssetUsd)));
  }

  // 받은 날짜에 산 주식이 받은 배당마다 배당락일 전까지 산 주식 수로 더 산 주식 수 합
  private static BigDecimal reinvestedShares(LocalDate date, BigDecimal bought, Inputs in) {
    NavigableMap<LocalDate, BigDecimal> added = new TreeMap<>();
    for (DividendReinvestor.Plan plan : in.reinvestments()) {
      if (!BacktestCalculations.receivesDividend(date, plan.exDate())) {
        continue;
      }
      BigDecimal held = added.headMap(plan.exDate()).values().stream().reduce(bought, BigDecimal::add);
      added.merge(plan.tradedOn(), plan.shares(plan.afterTax(held, in.taxRate())), BigDecimal::add);
    }
    return added.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
