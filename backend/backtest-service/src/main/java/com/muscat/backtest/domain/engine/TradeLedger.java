package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.constants.BacktestConstants.Money;
import com.muscat.backtest.common.constants.BacktestConstants.TransactionTrigger;
import com.muscat.backtest.common.enums.type.TaxSale;
import com.muscat.backtest.common.enums.type.TradeReason;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.Settlement;
import com.muscat.backtest.domain.calculation.RoundPurchase;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.model.StrategyTransaction;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

// 모의 계좌: 현금(USD) · 거래 기록과 종목마다 보유 주식 · 원가(USD, 수수료 포함)를 두고 수수료 · 슬리피지 · 환율을 적용해 사고팔고 양도세를 냄
public final class TradeLedger {

  // 종목 하나의 보유 주식 · 원가(USD, 수수료 포함)와 거래에 싣는 종목
  public static final class Holding {
    private final @Nullable String symbol;
    private BigDecimal shares = BigDecimal.ZERO;
    private BigDecimal cost = BigDecimal.ZERO;

    // 거래에 종목을 싣지 않는 단일 종목
    public Holding() {
      this(null);
    }

    public Holding(@Nullable String symbol) {
      this.symbol = symbol;
    }

    public BigDecimal shares() {
      return shares;
    }

    public BigDecimal cost() {
      return cost;
    }

    public boolean held() {
      return shares.signum() > 0;
    }
  }

  private final List<StrategyTransaction> transactions = new ArrayList<>();
  private final TradeCosts costs;
  private final @Nullable BigDecimal manualFxRate;
  private final FxRates fxRates;
  private final boolean capitalGainsTax;
  private BigDecimal cash = BigDecimal.ZERO;
  // 마지막 양도세 납부 줄의 자리(없으면 -1)
  private int lastPayment = -1;

  // 사고파는 비용 · 수동 환율(없으면 날마다 환율) · 양도세를 켰는지
  public TradeLedger(TradeCosts costs, @Nullable BigDecimal manualFxRate, FxRates fxRates, boolean capitalGainsTax) {
    this.costs = costs;
    this.manualFxRate = manualFxRate;
    this.fxRates = fxRates;
    this.capitalGainsTax = capitalGainsTax;
  }

  // 읽기만 하는 거래 기록(마무리에서 더하고 정렬할 목록은 사본으로)
  public List<StrategyTransaction> transactions() {
    return Collections.unmodifiableList(transactions);
  }

  public BigDecimal cash() {
    return cash;
  }

  // 받은 날짜의 환율(수동 환율이 있으면 수동 환율, 날마다 환율이 없는 날이면 예외)
  public BigDecimal fxOn(LocalDate date) {
    return manualFxRate != null ? manualFxRate : Objects.requireNonNull(fxRates.get(date), () -> "환율이 없는 날: " + date);
  }

  // 기본 환율로 채운 날이면 받은 날짜(아니면 null)
  public @Nullable LocalDate defaultFxDate(LocalDate date) {
    return fxRates.isDefault(date) ? date : null;
  }

  // 그 날짜에 판 거래의 결제일 환율(수동 환율이 있으면 수동 환율, 결제일 환율이 없으면 null)
  public @Nullable BigDecimal settlementFxOn(LocalDate date) {
    return manualFxRate != null ? manualFxRate : fxRates.get(Settlement.date(date));
  }

  // 판 날의 기본 환율 날(양도세를 켰을 때만)
  public @Nullable LocalDate saleDefaultFxDate(LocalDate date) {
    return capitalGainsTax ? defaultFxDate(date) : null;
  }

  // 거래 달러 × 수수료율(USD 두 자리)
  public BigDecimal fee(BigDecimal usd) {
    return costs.fee(usd);
  }

  // 시장가에 살 때의 체결가(슬리피지만큼 비쌈)
  public BigDecimal buyPrice(BigDecimal marketPrice) {
    return costs.buyPrice(marketPrice);
  }

  // 시장가에 팔 때의 체결가(슬리피지만큼 쌈)
  public BigDecimal sellPrice(BigDecimal marketPrice) {
    return costs.sellPrice(marketPrice);
  }

  // 원화를 새로 넣어 받은 날짜 환율 · 시장가의 매수 체결가로 산 거래(수수료를 뺀 달러로 소수 주)
  public StrategyTransaction buyWithDeposit(Holding holding, LocalDate planned, LocalDate date,
                                            BigDecimal marketPrice, BigDecimal krw, String trigger,
                                            @Nullable TradeReason reason) {
    BigDecimal price = buyPrice(marketPrice);
    RoundPurchase purchase = RoundPurchase.byAmount(krw, price, fxOn(date), costs.feeRate());
    return buy(holding, StrategyTransaction.buy(order(holding, planned, date, price, defaultFxDate(date), trigger,
      reason), purchase.shares(), purchase.feeUsd(), purchase.amountKrw(), null));
  }

  // 현금 달러로 시장가의 매수 체결가에 산 거래(수수료는 쓴 달러에서 뺌, 새 돈 없음)
  public StrategyTransaction buyWithCash(Holding holding, LocalDate planned, LocalDate date,
                                         BigDecimal marketPrice, BigDecimal usd, String trigger,
                                         @Nullable TradeReason reason) {
    BigDecimal price = buyPrice(marketPrice);
    BigDecimal fee = fee(usd);
    return buy(holding, StrategyTransaction.buy(order(holding, planned, date, price, defaultFxDate(date), trigger,
      reason), usd.subtract(fee).divide(price, 8, RoundingMode.HALF_UP), fee, BigDecimal.ZERO, usd));
  }

  // 산 거래를 남기고 쓴 현금을 빼고 보유 · 원가에 더함
  public StrategyTransaction buy(Holding holding, StrategyTransaction buy) {
    transactions.add(buy);
    if (buy.getCashUsed() != null) {
      cash = cash.subtract(buy.getCashUsed());
    }
    holding.shares = holding.shares.add(buy.getShares());
    holding.cost = holding.cost.add(buy.costUsd());
    return buy;
  }

  // 받은 날짜 · 시장가의 매도 체결가로 정한 주식을 팔아 매도 수수료를 뺀 판 돈을 현금에 넣고 판 몫 원가 대비 실현 손익을 남긴 거래
  public StrategyTransaction sell(Holding holding, LocalDate planned, LocalDate date, BigDecimal marketPrice,
                                  BigDecimal shares, BigDecimal soldCost, String trigger, @Nullable TradeReason reason) {
    BigDecimal price = sellPrice(marketPrice);
    BigDecimal gross = shares.multiply(price).setScale(8, RoundingMode.HALF_UP);
    BigDecimal fee = fee(gross);
    BigDecimal proceeds = gross.subtract(fee);
    StrategyTransaction sale = StrategyTransaction.sell(order(holding, planned, date, price, saleDefaultFxDate(date),
      trigger, reason), shares, fee, proceeds, proceeds.subtract(soldCost)).withSettlementFxRate(settlementFxOn(date));
    transactions.add(sale);
    cash = cash.add(proceeds);
    holding.shares = holding.shares.subtract(shares);
    holding.cost = holding.cost.subtract(soldCost);
    return sale;
  }

  // 받은 배당(USD)을 현금에 넣음
  public void receiveDividend(BigDecimal usd) {
    cash = cash.add(usd);
  }

  // 받은 날짜까지 납부일이 온 양도세를 현금에서 내고 이번에 낸 달러(없으면 0), 같은 날 또 내면 같은 날 납부 줄에 더함
  public BigDecimal payTax(CapitalGainsTaxPayer taxPayer, LocalDate date, @Nullable TradeReason reason) {
    StrategyTransaction payment = taxPayer.pay(date, transactions, cash, fxOn(date), fxRates.isDefault(date));
    if (payment == null) {
      return BigDecimal.ZERO;
    }
    StrategyTransaction last = lastPayment < 0 ? null : transactions.get(lastPayment);
    if (last != null && date.equals(last.getDate())) {
      transactions.set(lastPayment, last.withTaxPaid(last.getTaxPaid().add(payment.getTaxPaid())));
    } else {
      transactions.add(payment.withReason(reason));
      lastPayment = transactions.size() - 1;
    }
    cash = cash.subtract(payment.getTaxPaid());
    return payment.getTaxPaid();
  }

  // 받은 날짜까지 납부일이 온 양도세를 냄(taxSale 이 팔기면 모자란 현금만큼 먼저 받은 가격에 판 거래를 돌려줌, 안 팔면 null)
  public @Nullable StrategyTransaction sellAndPayTax(CapitalGainsTaxPayer taxPayer, TaxSale taxSale, Holding holding,
                                           LocalDate date, BigDecimal price) {
    StrategyTransaction sale = TaxSale.sells(taxSale) ? sellForTax(taxPayer, holding, date, price) : null;
    payTax(taxPayer, date, null);
    return sale;
  }

  // 양도세에 모자란 달러만큼 받은 가격에 판 거래(보유 상한, 판 몫 원가는 보유 원가 × 판 수 ÷ 보유 수, 모자라지 않거나 보유가 없으면 null)
  private @Nullable StrategyTransaction sellForTax(CapitalGainsTaxPayer taxPayer, Holding holding, LocalDate date,
                                         BigDecimal price) {
    BigDecimal shortfall = taxShortfall(taxPayer, date);
    if (shortfall.signum() <= 0 || !holding.held()) {
      return null;
    }
    BigDecimal shares = TaxSale.shares(shortfall, sellPrice(price), costs.feeRate(), holding.shares);
    boolean all = shares.compareTo(holding.shares) >= 0;
    BigDecimal sold = all ? holding.shares : shares;
    BigDecimal soldCost = all
      ? holding.cost
      : holding.cost.multiply(shares).divide(holding.shares, Money.SHARES_SCALE, RoundingMode.HALF_UP);
    return sell(holding, date, date, price, sold, soldCost, TransactionTrigger.TAX_SALE, null);
  }

  // 받은 날짜까지 납부일이 온 양도세에 모자란 현금(USD)
  public BigDecimal taxShortfall(CapitalGainsTaxPayer taxPayer, LocalDate date) {
    return taxPayer.shortfallUsd(date, transactions, cash, fxOn(date));
  }

  // 연말 정리로 판 거래 · 판 돈 전부로 다시 산 거래를 남기고 보유 · 원가를 바꿈(현금은 그대로)
  public void harvest(Holding holding, YearEndHarvest.Trade trade) {
    transactions.add(trade.sale());
    transactions.add(trade.rebuy());
    holding.shares = holding.shares.add(trade.sharesChange());
    holding.cost = holding.cost.add(trade.costChange());
  }

  // 단일 종목 연말 정리(모의 계좌 비용 · 받은 날짜 환율로 정한 정리 매도 · 다시 산 거래, 보유가 없거나 정리할 것이 없으면 그대로)
  public void harvestSingle(Holding holding, LocalDate date, BigDecimal price) {
    YearEndHarvest.Trade trade = holding.held()
      ? YearEndHarvest.single(date, transactions, price, holding.shares, holding.cost, costs, fxOn(date),
      fxRates.isDefault(date))
      : null;
    if (trade != null) {
      harvest(holding, trade);
    }
  }

  // 받은 날짜 환율의 보유 종목 거래
  private StrategyTransaction.Order order(Holding holding, LocalDate planned, LocalDate date, BigDecimal price,
                                          @Nullable LocalDate defaultFx, String trigger, @Nullable TradeReason reason) {
    return new StrategyTransaction.Order(holding.symbol, reason, planned, date, price, fxOn(date), defaultFx, trigger);
  }
}
