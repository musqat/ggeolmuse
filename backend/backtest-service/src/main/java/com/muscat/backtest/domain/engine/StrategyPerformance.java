package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.PerformanceCalculator;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

// 전략 거래 내역으로 일별 평가 가치와 입금을 뺀 시간가중 수익 · 위험 지표를 내는 계산기
public final class StrategyPerformance {

  /** 일별 평가 가치(마지막은 평가일 총자산)와 통화별 지표 */
  public record Result(List<DailyValue> dailyValues, PerformanceMetrics metricsKrw,
                       PerformanceMetrics metricsUsd) {}

  /** 하루 평가 가치(화면 값 · 반올림 전 달러)와 앞 점 다음 날부터 평가한 날까지의 입금(달러) · 평가한 날 환율 */
  public record Point(DailyValue value, BigDecimal rawUsd, BigDecimal depositUsd, BigDecimal fxRate) {}

  private StrategyPerformance() {}

  public static Result of(
    List<StrategyTransaction> transactions,
    Map<LocalDate, OHLCPriceDto> priceMap,
    Function<LocalDate, BigDecimal> fxOn,
    DividendHistoryDto dividendHistory,
    boolean reinvested,
    BigDecimal dividendTaxRate,
    LocalDate requestStart,
    LocalDate valuationDate,
    BigDecimal totalAssetKrw,
    BigDecimal currentFxRate) {

    LocalDate start = transactions.stream().map(StrategyTransaction::tradedOn)
      .min(Comparator.naturalOrder()).orElse(valuationDate);
    List<CashDividend> cashDividends = reinvested
      ? List.of()
      : cashDividends(transactions, dividendHistory, dividendTaxRate, valuationDate);

    List<Point> points = new ArrayList<>();
    Sweep sweep = new Sweep(transactions, cashDividends);
    for (OHLCPriceDto candle : priceMap.values().stream()
      .filter(c -> !c.date().isBefore(start) && c.date().isBefore(valuationDate))
      .filter(PriceLookup::isUsable)
      .sorted(Comparator.comparing(OHLCPriceDto::date))
      .toList()) {
      LocalDate date = candle.date();
      BigDecimal deposit = sweep.advanceTo(date);
      BigDecimal rawUsd = PriceLookup.effectiveClose(candle).multiply(sweep.shares()).add(sweep.cash());
      BigDecimal valueUsd = Amounts.roundUsd(rawUsd);
      BigDecimal fxRate = fxOn.apply(date);
      points.add(new Point(new DailyValue(date, valueUsd, DailyValue.toKrw(valueUsd, fxRate)), rawUsd, deposit, fxRate));
    }
    BigDecimal lastRawUsd = totalAssetKrw.divide(currentFxRate, MathContext.DECIMAL64);
    DailyValue last = new DailyValue(valuationDate, lastRawUsd.setScale(2, RoundingMode.HALF_UP), totalAssetKrw);
    points.add(new Point(last, lastRawUsd, sweep.advanceTo(valuationDate), currentFxRate));

    // 원화 지수의 기준은 첫 매수 환율
    BigDecimal firstFx = transactions.stream()
      .filter(tx -> Decimals.isPositive(tx.getAmount()))
      .min(Comparator.comparing(StrategyTransaction::tradedOn))
      .map(StrategyTransaction::getFxRate)
      .orElse(points.getFirst().fxRate());
    return measure(points, firstFx, requestStart);
  }

  // 날마다 평가 가치 · 입금의 낙폭을 채운 일별 가치와 입금을 뺀 시간가중 통화별 지표(원화 지수 기준은 firstFx)
  public static Result measure(List<Point> points, BigDecimal firstFx, LocalDate requestStart) {
    List<LocalDate> dates = points.stream().map(point -> point.value().date()).toList();
    List<Double> usdIndex = timeWeighted(points);
    List<Double> krwIndex = new ArrayList<>();
    for (int i = 0; i < points.size(); i++) {
      krwIndex.add(usdIndex.get(i) * points.get(i).fxRate().doubleValue() / firstFx.doubleValue());
    }

    return new Result(
      DailyValue.withDrawdowns(points.stream().map(Point::value).toList(),
        PerformanceCalculator.drawdownPercents(usdIndex), PerformanceCalculator.drawdownPercents(krwIndex)),
      PerformanceCalculator.compute(dates, krwIndex, requestStart),
      PerformanceCalculator.compute(dates, usdIndex, requestStart));
  }

  // 날마다 (반올림 전 가치 - 앞 점 뒤 입금) / 앞 점 가치 를 곱한 달러 지수(입금 원금 1 기준, 보유 전 날은 1)
  private static List<Double> timeWeighted(List<Point> points) {
    List<Double> index = new ArrayList<>();
    double level = 1;
    double before = 0;
    for (Point point : points) {
      double today = point.rawUsd().doubleValue();
      double in = point.depositUsd().doubleValue();
      if (before > 0) {
        level *= (today - in) / before;
      } else if (in > 0) {
        level *= today / in;
      }
      index.add(level);
      before = today;
    }
    return index;
  }

  // 날짜를 앞으로만 옮기며 그날까지 보유 주식 수 · 현금(매매 · 배당)과 앞 날짜 뒤 입금을 한 번씩만 더하는 누적기
  private static final class Sweep {
    private final List<StrategyTransaction> trades;
    private final List<CashDividend> dividends;
    private int nextTrade;
    private int nextDividend;
    private BigDecimal shares = BigDecimal.ZERO;
    private BigDecimal cash = BigDecimal.ZERO;

    Sweep(List<StrategyTransaction> transactions, List<CashDividend> cashDividends) {
      this.trades = transactions.stream().sorted(Comparator.comparing(StrategyTransaction::tradedOn)).toList();
      this.dividends = cashDividends.stream().sorted(Comparator.comparing(CashDividend::exDate)).toList();
    }

    // date 까지(당일 포함) 새로 지난 거래 · 배당을 더하고, 그 사이 입금을 산 날 환율로 바꾼 반올림 전 달러
    BigDecimal advanceTo(LocalDate date) {
      BigDecimal deposit = BigDecimal.ZERO;
      while (nextTrade < trades.size() && !trades.get(nextTrade).tradedOn().isAfter(date)) {
        StrategyTransaction tx = trades.get(nextTrade);
        shares = shares.add(tx.getShares());
        cash = cash.add(tx.cashChange());
        if (Decimals.isPositive(tx.getAmount())) {
          deposit = deposit.add(tx.getAmount().divide(tx.getFxRate(), MathContext.DECIMAL64));
        }
        nextTrade++;
      }
      while (nextDividend < dividends.size() && !dividends.get(nextDividend).exDate().isAfter(date)) {
        cash = cash.add(dividends.get(nextDividend).amountUsd());
        nextDividend++;
      }
      return deposit;
    }

    BigDecimal shares() {
      return shares;
    }

    BigDecimal cash() {
      return cash;
    }
  }

  // 배당락일과 세후 현금 배당(USD)
  private record CashDividend(LocalDate exDate, BigDecimal amountUsd) {}

  // 배당락일마다 배당락일 보유 주식 수로 받은 세후 배당
  private static List<CashDividend> cashDividends(List<StrategyTransaction> transactions,
                                                  DividendHistoryDto dividendHistory, BigDecimal taxRate, LocalDate valuationDate) {
    if (dividendHistory == null || dividendHistory.getDividends() == null || transactions.isEmpty()) {
      return List.of();
    }
    LocalDate firstPlanned = transactions.getFirst().getDate();
    List<CashDividend> result = new ArrayList<>();
    for (DividendHistoryDto.DividendPayment dividend : dividendHistory.getDividends()) {
      LocalDate exDate = dividend.getExDate();
      if (exDate == null || dividend.getAmount() == null
        || exDate.isBefore(firstPlanned) || exDate.isAfter(valuationDate)) {
        continue;
      }
      BigDecimal shares = transactions.stream()
        .filter(tx -> BacktestCalculations.receivesDividend(tx.tradedOn(), exDate))
        .map(StrategyTransaction::getShares)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
      BigDecimal gross = dividend.getAmount().multiply(shares);
      BigDecimal afterTax = BacktestCalculations.afterDividendTax(gross, taxRate, false);
      result.add(new CashDividend(exDate, afterTax));
    }
    return result;
  }
}
