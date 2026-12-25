package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.TransactionKind;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.RoundPurchase;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.model.HoldingStep;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.SimulationCalculationResult;
import com.muscat.backtest.domain.model.SimulationContext;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import lombok.extern.slf4j.Slf4j;

// 단일 매수 손익: 산 날 주식 수 · 수수료 → 배당(재투자 또는 현금) · 연말 정리 → 기간 끝 매도 → 평가일 총자산 · 수익률
@Slf4j
public final class SimulationCalculator {

  // 산 날 체결가(USD) · 원금(KRW) · 쓴 달러 · 주식 수 · 수수료(USD) · 남은 달러
  record Purchase(BigDecimal price, BigDecimal investmentKrw, BigDecimal usdAmount, BigDecimal shares,
                  BigDecimal fee, BigDecimal remainingCash) {}

  private SimulationCalculator() {}

  // 받은 날짜별 환율 dailyFx 로 낸 손익
  public static SimulationCalculationResult calculate(SimulationContext context, FxRates dailyFx) {
    SimulationRequest request = context.request();
    RunOptions options = context.options();
    TradeCosts costs = options.costs();
    BigDecimal purchaseFxRate = context.purchaseFxRate().rate();
    BigDecimal currentFxRate = context.currentFxRate().rate();
    BigDecimal currentPriceUsd = context.valuationPrice();
    Purchase purchase = purchase(request.getInvestmentAmount(), request.getSharesPerPurchase(),
      PriceLookup.effectiveClose(context.purchaseData()), purchaseFxRate, costs);
    BigDecimal purchasePriceUsd = purchase.price();
    log.debug("매수 계산: 원금 {}원 → {}달러, {}주 (환율 {})", purchase.investmentKrw(), purchase.usdAmount(),
      purchase.shares(), purchaseFxRate);
    BigDecimal remainingCash = purchase.remainingCash();
    BigDecimal tradingFee = purchase.fee();
    BigDecimal buyCostUsd = purchase.shares().multiply(purchasePriceUsd).add(tradingFee);

    // 산 거래에 재투자 · 연말 정리 · 기간 끝 매도를 더한 거래
    LocalDate tradeDate = context.purchaseData().date();
    List<StrategyTransaction> transactions = new ArrayList<>(List.of(StrategyTransaction.buy(
      new StrategyTransaction.Order(null, null, tradeDate, tradeDate, purchasePriceUsd, purchaseFxRate, null, null),
      purchase.shares(), tradingFee, null, buyCostUsd)));
    HoldingEvents.Result events = HoldingEvents.apply(transactions, options, context.priceMap(), context.dividendHistory(),
      currentPriceUsd, dailyFx, currentFxRate, true);
    StrategyTransaction endSale = events.endSale();
    for (StrategyTransaction harvest : events.harvests()) {
      tradingFee = tradingFee.add(harvest.getFee());
    }

    BigDecimal stockReturn = currentPriceUsd.subtract(purchasePriceUsd);
    BigDecimal stockReturnPercent = Amounts.calculateReturnRate(purchasePriceUsd, currentPriceUsd);
    BigDecimal fxReturn = currentFxRate.subtract(purchaseFxRate);
    BigDecimal fxReturnPercent = Amounts.calculateReturnRate(purchaseFxRate, currentFxRate);

    // 기간 끝 매도 앞까지 든 주식 수
    BigDecimal shares = transactions.stream()
      .filter(tx -> tx != endSale)
      .map(StrategyTransaction::getShares)
      .reduce(BigDecimal.ZERO, BigDecimal::add);
    // 받은 배당 총액(세전, 배당마다 배당락일 전에 산 주식 수로)
    BigDecimal totalDividends = BacktestCalculations.calculateTotalDividends(context.dividendHistory(), transactions,
      tradeDate, context.valuationDate());
    // 더 살 일봉이 하나도 없으면 재투자를 켰어도 현금으로 받음
    boolean reinvested = Decimals.isPositive(events.reinvested());

    BigDecimal dividendYield = BacktestCalculations.calculateDividendYield(totalDividends, shares,
      currentPriceUsd);

    // 재투자를 끄면 세후 배당을 현금으로(켜면 이미 주식 수에 포함)
    BigDecimal cashDividendKrw = !reinvested && Decimals.isPositive(totalDividends)
      ? Amounts.convertUsdToKrw(
      BacktestCalculations.afterDividendTax(totalDividends, options.dividendTaxRate(), false), currentFxRate)
      : BigDecimal.ZERO;

    List<HoldingStep> steps = HoldingSteps.of(transactions, events, remainingCash, reinvested ? new TreeMap<>()
      : HoldingSteps.cashDividends(context.dividendHistory(), transactions, options.dividendTaxRate(), context.valuationDate()));

    // 기간 끝에 팔면 주식 0 · 판 돈은 남은 현금으로
    BigDecimal heldShares = shares;
    if (endSale != null) {
      heldShares = BigDecimal.ZERO;
      remainingCash = remainingCash.add(endSale.getProceeds());
      tradingFee = tradingFee.add(endSale.getFee());
    }

    // 재투자 · 기간 끝 매도 후 현재 가치
    BigDecimal currentValueUsd = heldShares.multiply(currentPriceUsd);
    BigDecimal currentValueKrw = Decimals.isPositive(currentValueUsd)
      ? Amounts.convertUsdToKrw(currentValueUsd, currentFxRate)
      : BigDecimal.ZERO;

    // 남은 현금도 자산에 포함 (USD → KRW 환산)
    BigDecimal remainingCashKrw = Decimals.isPositive(remainingCash)
      ? Amounts.convertUsdToKrw(remainingCash, currentFxRate)
      : BigDecimal.ZERO;

    BigDecimal totalAssetKrw = currentValueKrw.add(remainingCashKrw).add(cashDividendKrw);

    // 총 수익 = 총 자산 - 투자금
    BigDecimal totalReturnKrw = totalAssetKrw.subtract(purchase.investmentKrw());

    // 총 수익률 = (총 자산 / 투자금) - 1
    BigDecimal totalReturnPercent = Amounts.calculateReturnRate(purchase.investmentKrw(), totalAssetKrw);

    return new SimulationCalculationResult(purchase.investmentKrw(),
      purchasePriceUsd, shares, currentPriceUsd, currentValueUsd, currentValueKrw,
      stockReturn, stockReturnPercent, purchaseFxRate, currentFxRate, fxReturn, fxReturnPercent,
      totalDividends, dividendYield, tradingFee, remainingCash, totalAssetKrw, totalReturnKrw,
      totalReturnPercent,
      events.reinvested(), reinvestDates(transactions), steps, transactions,
      options.yearEndHarvest() ? harvestTransactions(events) : null);
  }

  // 투자 금액이면 환전한 달러로 수수료를 빼고 사고, 주식 수면 정한 주식 수 × 매수 체결가 + 수수료를 원화로
  static Purchase purchase(BigDecimal investmentKrw, Integer shares, BigDecimal marketPrice, BigDecimal fxRate,
                           TradeCosts costs) {
    if (shares != null) {
      RoundPurchase bought = RoundPurchase.byShares(shares, marketPrice, fxRate, costs);
      return new Purchase(bought.price(), bought.amountKrw(), bought.costUsd(), bought.shares(), bought.feeUsd(),
        BigDecimal.ZERO);
    }
    BigDecimal usdAmount = Amounts.convertKrwToUsd(investmentKrw, fxRate);
    TradeCosts.Purchase bought = costs.buyWithUsd(usdAmount, marketPrice);
    // 수수료가 투자금 이상이거나 투자금이 너무 적음
    if (!Decimals.isPositive(bought.shares())) {
      throw new BacktestException(BacktestResponse.INSUFFICIENT_INVESTMENT);
    }
    BigDecimal totalCost = BacktestCalculations.calculateTotalCost(bought.shares(), bought.price(), bought.fee());
    return new Purchase(bought.price(), investmentKrw, usdAmount, bought.shares(), bought.fee(),
      BacktestCalculations.calculateRemainingCash(usdAmount, totalCost));
  }

  private static List<LocalDate> reinvestDates(List<StrategyTransaction> transactions) {
    return transactions.stream()
      .filter(tx -> tx.kind() == TransactionKind.DIVIDEND_REINVESTMENT)
      .map(StrategyTransaction::tradedOn)
      .toList();
  }

  // 연말 정리 거래와 기간 끝 매도
  private static List<StrategyTransaction> harvestTransactions(HoldingEvents.Result events) {
    List<StrategyTransaction> all = new ArrayList<>(events.harvests());
    if (events.endSale() != null) {
      all.add(events.endSale());
    }
    return all;
  }
}
