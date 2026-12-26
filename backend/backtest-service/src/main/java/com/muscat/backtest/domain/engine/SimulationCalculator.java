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

  // 산 뒤 거래 · 더한 이벤트, 기간 끝 매도 앞까지 든 주식 수, 판 돈을 더한 현금(USD), 현금으로 둔 세후 배당(USD), 평가일 주식 평가액 · 총자산(KRW)
  record Holding(List<StrategyTransaction> transactions, HoldingEvents.Result events, BigDecimal shares, BigDecimal cash,
                 BigDecimal cashDividend, BigDecimal valueUsd, BigDecimal valueKrw, BigDecimal totalAssetKrw) {

    BigDecimal totalAssetUsd() {
      return valueUsd.add(cash).add(cashDividend);
    }
  }

  private SimulationCalculator() {}

  // 받은 날짜별 환율 dailyFx 로 낸 손익
  public static SimulationCalculationResult calculate(SimulationContext context, FxRates dailyFx) {
    SimulationRequest request = context.request();
    RunOptions options = context.options();
    BigDecimal purchaseFxRate = context.purchaseFxRate().rate();
    BigDecimal currentFxRate = context.currentFxRate().rate();
    BigDecimal currentPriceUsd = context.valuationPrice();
    Purchase purchase = purchase(request.getInvestmentAmount(), request.getSharesPerPurchase(),
      PriceLookup.effectiveClose(context.purchaseData()), purchaseFxRate, options.costs());
    BigDecimal purchasePriceUsd = purchase.price();
    log.debug("매수 계산: 원금 {}원 → {}달러, {}주 (환율 {})", purchase.investmentKrw(), purchase.usdAmount(),
      purchase.shares(), purchaseFxRate);
    LocalDate tradeDate = context.purchaseData().date();
    Holding holding = hold(context, events(context, dailyFx), purchase, tradeDate, purchaseFxRate);
    HoldingEvents.Result events = holding.events();
    BigDecimal tradingFee = purchase.fee();
    for (StrategyTransaction harvest : events.harvests()) {
      tradingFee = tradingFee.add(harvest.getFee());
    }
    if (events.endSale() != null) {
      tradingFee = tradingFee.add(events.endSale().getFee());
    }

    BigDecimal stockReturn = currentPriceUsd.subtract(purchasePriceUsd);
    BigDecimal stockReturnPercent = Amounts.calculateReturnRate(purchasePriceUsd, currentPriceUsd);
    BigDecimal fxReturn = currentFxRate.subtract(purchaseFxRate);
    BigDecimal fxReturnPercent = Amounts.calculateReturnRate(purchaseFxRate, currentFxRate);
    BigDecimal totalDividends = totalDividends(context, holding.transactions(), tradeDate);
    BigDecimal dividendYield = BacktestCalculations.calculateDividendYield(totalDividends, holding.shares(),
      currentPriceUsd);

    List<HoldingStep> steps = HoldingSteps.of(holding.transactions(), events, purchase.remainingCash(),
      Decimals.isPositive(events.reinvested()) ? new TreeMap<>()
        : HoldingSteps.cashDividends(context.dividendHistory(), holding.transactions(), options.dividendTaxRate(),
        context.valuationDate()));

    // 총 수익 = 총 자산 - 투자금
    BigDecimal totalReturnKrw = holding.totalAssetKrw().subtract(purchase.investmentKrw());

    // 총 수익률 = (총 자산 / 투자금) - 1
    BigDecimal totalReturnPercent = Amounts.calculateReturnRate(purchase.investmentKrw(), holding.totalAssetKrw());

    return new SimulationCalculationResult(purchase.investmentKrw(),
      purchasePriceUsd, holding.shares(), currentPriceUsd, holding.valueUsd(), holding.valueKrw(),
      stockReturn, stockReturnPercent, purchaseFxRate, currentFxRate, fxReturn, fxReturnPercent,
      totalDividends, dividendYield, tradingFee, holding.cash(), holding.totalAssetKrw(), totalReturnKrw,
      totalReturnPercent,
      events.reinvested(), reinvestDates(holding.transactions()), steps, holding.transactions(),
      options.yearEndHarvest() ? harvestTransactions(events) : null);
  }

  // 기간 일봉 · 배당으로 정한 재투자 · 연말 정리 · 기간 끝 매도
  static HoldingEvents events(SimulationContext context, FxRates dailyFx) {
    return new HoldingEvents(context.options(), context.priceMap(), context.dividendHistory(), context.valuationPrice(),
      dailyFx, context.currentFxRate().rate());
  }

  // 받은 날짜 · 환율에 산 주식을 재투자 · 연말 정리 · 기간 끝 매도까지 거쳐 평가일에 평가한 보유
  static Holding hold(SimulationContext context, HoldingEvents holdingEvents, Purchase purchase, LocalDate boughtOn,
                      BigDecimal purchaseFxRate) {
    RunOptions options = context.options();
    BigDecimal currentFxRate = context.currentFxRate().rate();
    BigDecimal buyCostUsd = purchase.shares().multiply(purchase.price()).add(purchase.fee());
    List<StrategyTransaction> transactions = new ArrayList<>(List.of(StrategyTransaction.buy(
      new StrategyTransaction.Order(null, null, boughtOn, boughtOn, purchase.price(), purchaseFxRate, null, null),
      purchase.shares(), purchase.fee(), null, buyCostUsd)));
    HoldingEvents.Result events = holdingEvents.apply(transactions, true);
    StrategyTransaction endSale = events.endSale();
    BigDecimal shares = transactions.stream()
      .filter(tx -> tx != endSale)
      .map(StrategyTransaction::getShares)
      .reduce(BigDecimal.ZERO, BigDecimal::add);

    // 재투자를 끄거나 더 살 일봉이 하나도 없으면 세후 배당을 현금으로(켜면 이미 주식 수에 포함)
    BigDecimal cashDividend = Decimals.isPositive(events.reinvested())
      ? BigDecimal.ZERO
      : BacktestCalculations.afterDividendTax(totalDividends(context, transactions, boughtOn), options.dividendTaxRate(), false);

    // 기간 끝에 팔면 주식 0 · 판 돈은 남은 현금으로
    BigDecimal cash = endSale == null ? purchase.remainingCash() : purchase.remainingCash().add(endSale.getProceeds());
    BigDecimal valueUsd = (endSale == null ? shares : BigDecimal.ZERO).multiply(context.valuationPrice());
    BigDecimal valueKrw = toKrw(valueUsd, currentFxRate);
    BigDecimal totalAssetKrw = valueKrw.add(toKrw(cash, currentFxRate)).add(toKrw(cashDividend, currentFxRate));
    return new Holding(transactions, events, shares, cash, cashDividend, valueUsd, valueKrw, totalAssetKrw);
  }

  // 받은 배당 총액(세전, 배당마다 배당락일 전에 산 주식 수로)
  private static BigDecimal totalDividends(SimulationContext context, List<StrategyTransaction> transactions,
                                           LocalDate boughtOn) {
    return BacktestCalculations.calculateTotalDividends(context.dividendHistory(), transactions, boughtOn,
      context.valuationDate());
  }

  // 0 이하면 0원
  private static BigDecimal toKrw(BigDecimal usd, BigDecimal fxRate) {
    return Decimals.isPositive(usd) ? Amounts.convertUsdToKrw(usd, fxRate) : BigDecimal.ZERO;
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
