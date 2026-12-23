package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.domain.calculation.RoundPurchase;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

// 판 돈 먼저 쓰는 매수: 회당 금액 · 주식 수만큼 사되 판 돈을 먼저 쓰고 모자란 만큼만 새로 넣음
// 횟수를 다 썼거나 새로 넣을 돈이 남은 예산을 넘으면 판 돈으로만(판 돈이 없거나 한 주도 못 사면 null)
final class CashFirstPurchase {

  // 한 번 사는 체결가 · 주식 수 · 수수료(USD) · 새로 넣는 돈(KRW) · 쓰는 판 돈(USD, 새 돈만이면 null)
  record Fill(BigDecimal price, BigDecimal shares, BigDecimal fee, BigDecimal deposit, @Nullable BigDecimal cashUsed) {

    private static Fill of(RoundPurchase purchase, BigDecimal deposit, @Nullable BigDecimal cashUsed) {
      return new Fill(purchase.price(), purchase.shares(), purchase.feeUsd(), deposit, cashUsed);
    }
  }

  private final BigDecimal amountPerPurchase;
  private final Integer sharesPerPurchase;
  private final TradeCosts costs;

  CashFirstPurchase(BigDecimal amountPerPurchase, Integer sharesPerPurchase, TradeCosts costs) {
    this.amountPerPurchase = amountPerPurchase;
    this.sharesPerPurchase = sharesPerPurchase;
    this.costs = costs;
  }

  static CashFirstPurchase of(ConditionalStrategyRequest request) {
    return new CashFirstPurchase(request.getAmountPerPurchase(), request.getSharesPerPurchase(),
      request.tradeCosts());
  }

  // 받은 시장가 · 환율 · 판 돈(USD)으로 한 번 사는 양(못 사면 null)
  @Nullable Fill fill(BigDecimal marketPrice, BigDecimal fxRate, BigDecimal cash, boolean roundsUsed, @Nullable BigDecimal budgetLeft) {
    return sharesPerPurchase != null
      ? byShares(marketPrice, fxRate, cash, roundsUsed, budgetLeft)
      : byAmount(marketPrice, fxRate, cash, roundsUsed, budgetLeft);
  }

  // 회당 금액만큼, 판 돈으로만 살 때는 판 돈만큼
  private @Nullable Fill byAmount(BigDecimal marketPrice, BigDecimal fxRate, BigDecimal cash, boolean roundsUsed,
                        @Nullable BigDecimal budgetLeft) {
    BigDecimal amount = amountPerPurchase;
    if (!Decimals.isPositive(cash)) {
      if (roundsUsed || PurchaseRounds.exceeds(amount, budgetLeft)) {
        return null;
      }
      // 수수료를 차감하고 남은 달러로 매수
      return Fill.of(RoundPurchase.byAmount(amount, marketPrice, fxRate, costs), amount, null);
    }
    BigDecimal needUsd = amount.divide(fxRate, 8, RoundingMode.HALF_UP);
    BigDecimal topUp = needUsd.compareTo(cash) > 0
      ? amount.subtract(cash.multiply(fxRate)).setScale(2, RoundingMode.HALF_UP)
      : BigDecimal.ZERO;
    boolean cashOnly = roundsUsed || PurchaseRounds.exceeds(topUp, budgetLeft);
    BigDecimal budgetUsd = cashOnly ? needUsd.min(cash) : needUsd;
    TradeCosts.Purchase purchase = costs.buyWithUsd(budgetUsd, marketPrice);
    return new Fill(purchase.price(), purchase.shares(), purchase.fee(), cashOnly ? BigDecimal.ZERO : topUp, cash.min(budgetUsd));
  }

  // 주식 수만큼(매수가 × 주식 수 + 수수료), 판 돈으로만 살 때는 판 돈으로 살 수 있는 주식 수까지
  private @Nullable Fill byShares(BigDecimal marketPrice, BigDecimal fxRate, BigDecimal cash, boolean roundsUsed,
                        @Nullable BigDecimal budgetLeft) {
    boolean hasCash = Decimals.isPositive(cash);
    if (!hasCash && roundsUsed) {
      return null;
    }
    int shares = sharesPerPurchase;
    RoundPurchase full = RoundPurchase.byShares(shares, marketPrice, fxRate, costs);
    if (!hasCash) {
      return PurchaseRounds.exceeds(full.amountKrw(), budgetLeft)
        ? null
        : Fill.of(full, full.amountKrw(), null);
    }
    if (full.costUsd().compareTo(cash) <= 0) {
      return Fill.of(full, BigDecimal.ZERO, full.costUsd());
    }
    BigDecimal topUp = Amounts.convertUsdToKrw(full.costUsd().subtract(cash), fxRate);
    if (!roundsUsed && !PurchaseRounds.exceeds(topUp, budgetLeft)) {
      return Fill.of(full, topUp, cash);
    }
    RoundPurchase partial = RoundPurchase.withinUsd(shares, cash, marketPrice, fxRate, costs);
    return partial == null ? null : Fill.of(partial, BigDecimal.ZERO, partial.costUsd());
  }
}
