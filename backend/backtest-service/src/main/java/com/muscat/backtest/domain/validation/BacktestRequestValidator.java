package com.muscat.backtest.domain.validation;

import com.muscat.backtest.common.constants.BacktestConstants.MovingAverage;
import com.muscat.backtest.common.constants.BacktestConstants.RequestLimit;
import com.muscat.backtest.common.constants.BacktestConstants.SellRule;
import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.dto.request.PartialTakeProfit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 백테스트 전략 요청의 공통 검증(null · 심볼 · 지수 · 기간 · 주식 수 · 익절 · 손절 · 이동평균 · 밴드 · 트레일링 스탑 · 부분 익절 · 첫 매수일)
 */
public final class BacktestRequestValidator {

  // 지수 심볼 첫 글자(^GSPC · ^NDX)
  private static final String INDEX_PREFIX = "^";

  private BacktestRequestValidator() {}

  /** 요청 객체 null 검사 */
  public static void requireNonNull(Object request) {
    if (request == null) {
      throw new BacktestException(BacktestResponse.STRATEGY_REQUEST_NULL);
    }
  }

  /** 심볼 null/공백 · 지수 검사 */
  public static void requireSymbol(String symbol) {
    if (symbol == null || symbol.trim().isEmpty()) {
      throw new BacktestException(BacktestResponse.STRATEGY_SYMBOL_REQUIRED);
    }
    requireTradable(symbol);
  }

  /** 지수 심볼 검사(비우면 통과) */
  public static void requireTradable(String symbol) {
    if (isIndex(symbol)) {
      throw new BacktestException(BacktestResponse.INDEX_NOT_TRADABLE);
    }
  }

  /** 지수 심볼인지(비우면 아님) */
  public static boolean isIndex(String symbol) {
    return symbol != null && symbol.trim().startsWith(INDEX_PREFIX);
  }

  /** 시작일/종료일 null · 가장 이른 시작일 · 역전 검사 */
  public static void requireDateRange(LocalDate startDate, LocalDate endDate) {
    if (startDate == null) {
      throw new BacktestException(BacktestResponse.STRATEGY_START_DATE_REQUIRED);
    }
    if (startDate.isBefore(RequestLimit.MIN_START_DATE)) {
      throw new BacktestException(BacktestResponse.STRATEGY_START_DATE_TOO_EARLY);
    }
    if (endDate == null) {
      throw new BacktestException(BacktestResponse.STRATEGY_END_DATE_REQUIRED);
    }
    if (startDate.isAfter(endDate)) {
      throw new BacktestException(BacktestResponse.STRATEGY_DATE_RANGE_INVALID);
    }
  }

  /** 매수일이 가장 이른 시작일보다 앞이거나 오늘 뒤인지 검사 */
  public static void requirePurchased(LocalDate purchaseDate, LocalDate today) {
    if (purchaseDate.isBefore(RequestLimit.MIN_START_DATE)) {
      throw new BacktestException(BacktestResponse.STRATEGY_START_DATE_TOO_EARLY);
    }
    if (purchaseDate.isAfter(today)) {
      throw new BacktestException(BacktestResponse.PURCHASE_DATE_IN_FUTURE);
    }
  }

  /** 회당 금액 · 주식 수 가운데 하나만, 회당 금액 0 초과 · 주식 수 1 ~ 상한 검사 */
  public static void requirePerPurchase(BigDecimal amountPerPurchase, Integer sharesPerPurchase) {
    if ((amountPerPurchase == null) == (sharesPerPurchase == null)) {
      throw new BacktestException(BacktestResponse.AMOUNT_OR_SHARES_REQUIRED);
    }
    if (amountPerPurchase != null && amountPerPurchase.signum() <= 0) {
      throw new BacktestException(BacktestResponse.STRATEGY_AMOUNT_PER_PURCHASE_REQUIRED);
    }
    requireShares(sharesPerPurchase);
  }

  /** 예산 0 초과 검사(비우면 통과) */
  public static void requireBudget(BigDecimal budget) {
    if (budget != null && budget.signum() <= 0) {
      throw new BacktestException(BacktestResponse.INVALID_TOTAL_INVESTMENT);
    }
  }

  /** 주식 수 1 ~ 상한 검사(비우면 통과) */
  public static void requireShares(Integer shares) {
    if (shares != null && (shares < 1 || shares > RequestLimit.MAX_SHARES)) {
      throw new BacktestException(BacktestResponse.INVALID_SHARES_PER_PURCHASE);
    }
  }

  /** 익절 비율 0 초과 · 손절 비율 0 초과 1 미만 검사(비우면 통과) */
  public static void requireSellRates(BigDecimal takeProfitRate, BigDecimal stopLossRate) {
    boolean takeProfitOutside = takeProfitRate != null && takeProfitRate.signum() <= 0;
    boolean stopLossOutside = stopLossRate != null
      && (stopLossRate.signum() <= 0 || stopLossRate.compareTo(BigDecimal.ONE) >= 0);
    if (takeProfitOutside || stopLossOutside) {
      throw new BacktestException(BacktestResponse.INVALID_SELL_RATE);
    }
  }

  /** 이동평균 짧은 · 긴 기간 2 ~ 250 거래일 · 짧은 기간 < 긴 기간 검사 */
  public static void requireMaWindows(int shortWindow, int longWindow) {
    if (shortWindow < MovingAverage.MIN_WINDOW || longWindow > MovingAverage.MAX_WINDOW || shortWindow >= longWindow) {
      throw new BacktestException(BacktestResponse.INVALID_MA_WINDOWS);
    }
  }

  /** 밴드 평균 기간 2 ~ 250 거래일 · 위 · 아래 비율 0 이상 1 미만 검사 */
  public static void requireBand(int window, BigDecimal upperRate, BigDecimal lowerRate) {
    if (window < MovingAverage.MIN_WINDOW || window > MovingAverage.MAX_WINDOW
      || !isBandRate(upperRate) || !isBandRate(lowerRate)) {
      throw new BacktestException(BacktestResponse.INVALID_BAND);
    }
  }

  private static boolean isBandRate(BigDecimal rate) {
    return rate.signum() >= 0 && rate.compareTo(BigDecimal.ONE) < 0;
  }

  /** 트레일링 스탑 하락 비율 0 초과 1 미만 · 팔 비율 0 초과 1 이하(하락 비율과 함께) 검사(둘 다 비우면 통과) */
  public static void requireTrailingStop(BigDecimal stopRate, BigDecimal sellRate) {
    boolean stopOutside = stopRate != null && (stopRate.signum() <= 0 || stopRate.compareTo(BigDecimal.ONE) >= 0);
    boolean sellOutside = sellRate != null
      && (stopRate == null || sellRate.signum() <= 0 || sellRate.compareTo(BigDecimal.ONE) > 0);
    if (stopOutside || sellOutside) {
      throw new BacktestException(BacktestResponse.INVALID_TRAILING_STOP);
    }
  }

  /** 부분 익절 단계 수 · 수익률 0 초과 오름차순 · 팔 비율 0 초과 1 이하 검사(비우면 통과) */
  public static void requirePartialTakeProfits(List<PartialTakeProfit> steps) {
    if (steps == null) {
      return;
    }
    boolean outside = steps.size() > SellRule.MAX_PARTIAL_TAKE_PROFITS
      || steps.stream().anyMatch(step -> step == null || step.gainRate() == null || step.sellRate() == null
      || step.gainRate().signum() <= 0 || step.sellRate().signum() <= 0 || step.sellRate().compareTo(BigDecimal.ONE) > 0)
      || !PartialTakeProfit.ascending(steps);
    if (outside) {
      throw new BacktestException(BacktestResponse.INVALID_PARTIAL_TAKE_PROFIT);
    }
  }

  /** 첫 매수일 시작일 ~ 종료일 검사(비우면 통과) */
  public static void requireFirstPurchaseInPeriod(LocalDate firstPurchaseDate, LocalDate startDate,
                                                  LocalDate endDate) {
    if (firstPurchaseDate != null
      && (firstPurchaseDate.isBefore(startDate) || firstPurchaseDate.isAfter(endDate))) {
      throw new BacktestException(BacktestResponse.INVALID_FIRST_PURCHASE_DATE);
    }
  }

  /** 매수일 시작일 ~ 종료일 검사(비우면 통과) */
  public static void requirePurchaseInPeriod(LocalDate purchaseDate, LocalDate startDate, LocalDate endDate) {
    if (purchaseDate != null && (purchaseDate.isBefore(startDate) || purchaseDate.isAfter(endDate))) {
      throw new BacktestException(BacktestResponse.INVALID_PURCHASE_DATE);
    }
  }
}
