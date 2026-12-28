package com.muscat.backtest.domain.model;

import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.RunOptionFields;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

// 요청의 비운 옵션을 기본값으로 채운 실행 옵션: 시작일 · 평가일 · 오늘 · 사고파는 비용 · 수동 환율 · 배당 · 양도세 · 연말 정리(양도세도 켰을 때만) · 기간 끝 매도
public record RunOptions(
  LocalDate start,
  LocalDate valuationDate,
  LocalDate today,
  TradeCosts costs,
  @Nullable BigDecimal purchaseFxRate,
  @Nullable BigDecimal currentFxRate,
  boolean reinvestDividends,
  BigDecimal dividendTaxRate,
  boolean capitalGainsTax,
  boolean yearEndHarvest,
  boolean sellAtEnd) {

  public static RunOptions of(StrategyRequest request, LocalDate today) {
    return of(request, request.getStartDate(), request.getEndDate(), today);
  }

  public static RunOptions of(PortfolioRequest request, LocalDate today) {
    return of(request, request.getStartDate(), request.getEndDate(), today);
  }

  public static RunOptions of(SimulationRequest request, LocalDate today) {
    return of(request, request.getPurchaseDate(), request.getSaleDate(), today);
  }

  // 평가일은 종료일(없거나 오늘 뒤면 오늘)
  private static RunOptions of(RunOptionFields fields, LocalDate start, @Nullable LocalDate end, LocalDate today) {
    boolean capitalGainsTax = Boolean.TRUE.equals(fields.getCapitalGainsTax());
    return new RunOptions(start, end == null || end.isAfter(today) ? today : end, today, fields.tradeCosts(),
      fields.getPurchaseFxRate(), fields.getCurrentFxRate(), Boolean.TRUE.equals(fields.getReinvestDividends()),
      fields.getDividendTaxRate(), capitalGainsTax, capitalGainsTax && Boolean.TRUE.equals(fields.getYearEndHarvest()),
      PeriodEnd.sells(fields.getPeriodEnd()));
  }

  // 매매하면서 연말 정리를 끝낸 전략의 마무리 옵션
  public RunOptions withoutHarvest() {
    return new RunOptions(start, valuationDate, today, costs, purchaseFxRate, currentFxRate, reinvestDividends,
      dividendTaxRate, capitalGainsTax, false, sellAtEnd);
  }

  // 기간 끝에 모두 파는 옵션
  public RunOptions soldAtEnd() {
    return new RunOptions(start, valuationDate, today, costs, purchaseFxRate, currentFxRate, reinvestDividends,
      dividendTaxRate, capitalGainsTax, yearEndHarvest, true);
  }

  // 오늘 평가하는지
  public boolean valuedToday() {
    return valuationDate.equals(today);
  }

  // 양도세를 켜고 시작일 + 2년이 평가일 이하인지(연말마다 공제를 채울 때와 아닐 때를 견주는지)
  public boolean comparesYearEnd() {
    return capitalGainsTax && !start.plusYears(2).isAfter(valuationDate);
  }
}
