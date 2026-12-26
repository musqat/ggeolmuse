package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.constants.BacktestConstants.TransactionTrigger;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.common.util.Settlement;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.jspecify.annotations.Nullable;

// 기간 끝 매도: 남은 주식 전량을 기간 마지막 거래일 종가에 팔고 수수료를 뺀 판 돈을 남김
public final class PeriodEndSale {

  /** 판 날 환율과 판 거래의 결제일 환율(모르면 null) */
  public record Fx(BigDecimal rate, @Nullable BigDecimal settlementRate) {

    // 수동 환율이 있거나 판 날 환율을 모르면 평가일 환율
    public static Fx on(LocalDate soldOn, RunOptions options, FxRates dailyFx, BigDecimal valuationFx) {
      boolean manual = options.purchaseFxRate() != null || options.currentFxRate() != null;
      BigDecimal rate = manual ? null : known(soldOn, dailyFx);
      return rate == null ? new Fx(valuationFx, null) : new Fx(rate, known(Settlement.date(soldOn), dailyFx));
    }

    // 기본 환율로 채운 날이면 null
    private static @Nullable BigDecimal known(LocalDate date, FxRates dailyFx) {
      return dailyFx.isDefault(date) ? null : dailyFx.get(date);
    }
  }

  /** 판 날 · 시장가 · 환율 */
  record Quote(LocalDate date, BigDecimal price, Fx fx) {

    // 평가일까지 마지막 일봉 종가(일봉이 없으면 평가일 시세)
    static Quote of(Map<LocalDate, OHLCPriceDto> priceMap, BigDecimal valuationPrice, RunOptions options, FxRates dailyFx,
                    BigDecimal valuationFx) {
      OHLCPriceDto last = PriceLookup.lastUsable(priceMap, options.valuationDate());
      LocalDate date = last != null ? last.date() : options.valuationDate();
      return new Quote(date, last != null ? PriceLookup.effectiveClose(last) : valuationPrice,
        Fx.on(date, options, dailyFx, valuationFx));
    }

    // 매도 체결가에 판 거래와 보유 원가(USD) 대비 실현 손익, 남은 주식이 없으면 null
    @Nullable StrategyTransaction sell(BigDecimal shares, BigDecimal costUsd, TradeCosts costs) {
      if (!Decimals.isPositive(shares)) {
        return null;
      }
      TradeCosts.Sale sold = costs.sell(shares, price);
      return StrategyTransaction.sell(new StrategyTransaction.Order(null, null, date, date, sold.price(), fx.rate(), null,
        TransactionTrigger.PERIOD_END_SALE), shares, sold.fee(), sold.proceeds(), sold.proceeds().subtract(costUsd))
        .withSettlementFxRate(fx.settlementRate());
    }
  }

  private PeriodEndSale() {}

  // 판 날(평가일까지 마지막 일봉 날짜, 일봉이 없으면 평가일)
  public static LocalDate saleDate(Map<LocalDate, OHLCPriceDto> priceMap, LocalDate valuationDate) {
    OHLCPriceDto last = PriceLookup.lastUsable(priceMap, valuationDate);
    return last != null ? last.date() : valuationDate;
  }
}
