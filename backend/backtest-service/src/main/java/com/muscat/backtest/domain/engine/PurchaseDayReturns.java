package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.dto.response.PurchaseDayReturn;
import com.muscat.backtest.domain.model.SimulationContext;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Amounts;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

// 기간의 거래일마다 당일에 샀다면 평가일까지의 총 수익률(단순 매수 시뮬레이션과 같은 수수료 · 슬리피지 · 배당 · 연말 정리 · 기간 끝 매도 · 환율 계산)
public final class PurchaseDayReturns {

  private PurchaseDayReturns() {}

  // 평가일 전의 쓸 수 있는 일봉마다 같은 투자 금액이나 같은 주식 수를 종가에 산 한 점(산 날 환율은 purchaseFx)
  public static List<PurchaseDayReturn> of(List<OHLCPriceDto> candles, Function<LocalDate, BigDecimal> purchaseFx,
                                           SimulationContext context, FxRates dailyFx) {
    HoldingEvents events = SimulationCalculator.events(context, dailyFx);
    List<PurchaseDayReturn> points = new ArrayList<>();
    for (OHLCPriceDto candle : candles) {
      LocalDate date = candle.date();
      if (!date.isBefore(context.valuationDate()) || !PriceLookup.isUsable(candle)) {
        continue;
      }
      BigDecimal fxRate = purchaseFx.apply(date);
      SimulationCalculator.Purchase purchase = SimulationCalculator.purchase(context.request().getInvestmentAmount(),
        context.request().getSharesPerPurchase(), PriceLookup.effectiveClose(candle), fxRate, context.options().costs());
      SimulationCalculator.Holding held = SimulationCalculator.hold(context, events, purchase, date, fxRate);
      points.add(new PurchaseDayReturn(date,
        Amounts.roundUsd(Amounts.calculateReturnRate(purchase.investmentKrw(), held.totalAssetKrw())),
        Amounts.roundUsd(Amounts.calculateReturnRate(purchase.usdAmount(), held.totalAssetUsd()))));
    }
    return points;
  }
}
