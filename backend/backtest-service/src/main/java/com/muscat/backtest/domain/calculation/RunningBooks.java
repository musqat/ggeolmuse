package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.util.Settlement;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator.Books;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator.Gain;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator.HoldingKrw;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// 거래일 순서로 하나씩 받은 거래의 실현 이익과 종목마다 남은 주식 수 · 원화 원가
public final class RunningBooks {

  private static final HoldingKrw NONE = new HoldingKrw(BigDecimal.ZERO, BigDecimal.ZERO);

  private final List<Gain> gains = new ArrayList<>();
  private final Map<String, HoldingKrw> holdings = new HashMap<>();

  // 산 거래는 주식 수 · 원가를 더하고 판 거래는 판 몫의 평균 원가를 덜어 이익을 남김(양도세 납부는 뺌)
  public void add(StrategyTransaction tx) {
    if (tx.isTaxPayment()) {
      return;
    }
    String symbol = Objects.requireNonNullElse(tx.getSymbol(), "");
    HoldingKrw held = holdings.getOrDefault(symbol, NONE);
    if (!tx.isSell()) {
      holdings.put(symbol, new HoldingKrw(held.shares().add(tx.getShares()),
        held.costKrw().add(CapitalGainsTaxCalculator.costKrw(tx))));
      return;
    }
    BigDecimal sold = tx.getShares().negate();
    BigDecimal soldCost = Decimals.isPositive(held.shares())
      ? BacktestCalculations.soldCost(held.costKrw(), sold, held.shares())
      : BigDecimal.ZERO;
    BigDecimal saleFx = tx.getSettlementFxRate() != null ? tx.getSettlementFxRate() : tx.getFxRate();
    gains.add(new Gain(Settlement.date(tx.tradedOn()), tx.getProceeds().multiply(saleFx).subtract(soldCost)));
    holdings.put(symbol, new HoldingKrw(held.shares().subtract(sold), held.costKrw().subtract(soldCost)));
  }

  // 지금까지 받은 거래의 실현 이익 · 남은 보유(뒤에 더 받은 거래도 보임)
  public Books books() {
    return new Books(Collections.unmodifiableList(gains), Collections.unmodifiableMap(holdings));
  }
}
