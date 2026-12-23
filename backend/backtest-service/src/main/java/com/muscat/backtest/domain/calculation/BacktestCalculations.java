package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.constants.BacktestConstants;
import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

// BacktestCalculations: 판 몫 원가 · 평균 단가 · 배당 · 남은 현금 계산 정적 함수 모음
@Slf4j
public final class BacktestCalculations {

  private BacktestCalculations() {
  }

  // 스케일 상수
  private static final int USD_SCALE = Amounts.USD_SCALE;
  private static final RoundingMode HALF_UP = CommonConstants.DEFAULT_ROUNDING_MODE;
  public static final int PERCENT_PRECISION = 4;


  // 평균 매수가(USD, 사들인 달러 합 ÷ 주식수)
  public static BigDecimal calculateAveragePrice(@Nullable BigDecimal totalUsdBought, BigDecimal totalShares) {
    if (totalUsdBought == null || Decimals.isZero(totalShares)) {
      throw new BacktestException(BacktestResponse.AVERAGE_PRICE_CALCULATION_ERROR);
    }
    return totalUsdBought.divide(totalShares, 8, HALF_UP);
  }

  // 평균 환율(투자한 원화 합 ÷ 그 원화로 사들인 달러 합)
  public static BigDecimal calculateAverageFxRate(@Nullable BigDecimal totalInvested, BigDecimal totalUsdBought) {
    if (totalInvested == null || totalInvested.signum() <= 0
      || !Decimals.isPositive(totalUsdBought)) {
      throw new BacktestException(BacktestResponse.FX_CONVERSION_ERROR);
    }
    return totalInvested.divide(totalUsdBought, USD_SCALE, HALF_UP);
  }

  // 투자금으로 사들인 달러 합(Σ 투자금액 ÷ 그날 환율)
  public static BigDecimal totalUsdBought(List<StrategyTransaction> transactions) {
    return transactions.stream()
      .map(t -> t.getAmount().divide(t.getFxRate(), 8, HALF_UP))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  // 리스트의 중간값
  public static BigDecimal calculateMedian(List<BigDecimal> values) {
    if (values.isEmpty()) {
      throw new BacktestException(BacktestResponse.RETURN_CALCULATION_ERROR);
    }

    List<BigDecimal> sorted = values.stream()
      .sorted()
      .collect(Collectors.toList());

    int size = sorted.size();
    if (size % 2 == 0) {
      return sorted.get(size / 2 - 1)
        .add(sorted.get(size / 2))
        .divide(BigDecimal.valueOf(2), USD_SCALE, HALF_UP);
    } else {
      return sorted.get(size / 2);
    }
  }

  // 총 투자 대비 평균 수익률
  public static BigDecimal calculateAverageReturn(List<BigDecimal> returnValues) {
    if (returnValues.isEmpty()) {
      throw new BacktestException(BacktestResponse.RETURN_CALCULATION_ERROR);
    }

    return returnValues.stream()
      .reduce(BigDecimal.ZERO, BigDecimal::add)
      .divide(BigDecimal.valueOf(returnValues.size()), USD_SCALE, HALF_UP);
  }

  // 원천징수를 뺀 배당(세율이 없으면 그대로, roundTax 면 세금을 두 자리 반올림해 뺌)
  public static BigDecimal afterDividendTax(BigDecimal amount, @Nullable BigDecimal taxRate, boolean roundTax) {
    if (!Decimals.isPositive(taxRate)) {
      return amount;
    }
    BigDecimal tax = amount.multiply(taxRate);
    return amount.subtract(roundTax ? tax.setScale(USD_SCALE, HALF_UP) : tax);
  }

  // 배당락일 전에 산(실제 거래일 < 배당락일) 주식만 배당 대상(배당락일 당일 매수는 제외)
  public static boolean receivesDividend(@Nullable LocalDate tradeDate, @Nullable LocalDate exDate) {
    return tradeDate != null && exDate != null && tradeDate.isBefore(exDate);
  }

  // 기간 총 배당금(USD), 배당일마다 거래로 센 보유 주식 수 기준
  public static BigDecimal calculateTotalDividends(@Nullable DividendHistoryDto dividendHistory,
                                                   List<StrategyTransaction> transactions,
                                                   LocalDate startDate, LocalDate endDate) {

    log.debug("배당금 계산 메서드 호출됨 (거래 목록 기반)");

    if (dividendHistory == null || dividendHistory.getDividends() == null || dividendHistory.getDividends().isEmpty()) {
      log.debug("배당금 계산 - 배당 데이터 없음");
      return BigDecimal.ZERO;
    }

    log.debug("배당금 계산 시작 - 배당 개수: {}, 거래 개수: {}",
      dividendHistory.getDividends().size(), transactions.size());

    BigDecimal totalDividends = dividendHistory.getDividends().stream()
      .filter(dividend -> dividend.getExDate() != null)
      .filter(dividend -> !dividend.getExDate().isBefore(startDate) &&
        !dividend.getExDate().isAfter(endDate))
      .map(dividend -> {
        // 각 배당일에 실제로 보유한 주식수 계산
        BigDecimal sharesAtDividendDate = transactions.stream()
          .filter(tx -> receivesDividend(tx.tradedOn(), dividend.getExDate()))
          .map(StrategyTransaction::getShares)
          .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal dividendAmount = dividend.getAmount() != null ?
          dividend.getAmount().multiply(sharesAtDividendDate) : BigDecimal.ZERO;

        log.debug("배당 계산: exDate={}, 보유주식={}, 배당금=${}",
          dividend.getExDate(), sharesAtDividendDate, dividendAmount);

        return dividendAmount;
      })
      .reduce(BigDecimal.ZERO, BigDecimal::add)
      .setScale(USD_SCALE, HALF_UP);

    log.debug("배당금 계산 완료 - 총 배당금: ${}", totalDividends);
    return totalDividends;
  }

  // 기간 총 배당금(USD), 고정 주식 수 기준(매수일이 배당락일인 배당은 제외)
  public static BigDecimal calculateTotalDividends(@Nullable DividendHistoryDto dividendHistory,
                                                   @Nullable BigDecimal shares,
                                                   LocalDate startDate, LocalDate endDate) {

    log.debug("배당금 계산 메서드 호출됨 (고정 주식수 기반)");

    if (dividendHistory == null || shares == null || dividendHistory.getDividends() == null
      || dividendHistory.getDividends().isEmpty()) {
      log.debug("배당금 계산 - 배당 데이터 없음");
      return BigDecimal.ZERO;
    }

    log.debug("배당금 계산 시작 - 배당 개수: {}, 보유주식: {}",
      dividendHistory.getDividends().size(), shares);

    BigDecimal totalDividends = dividendHistory.getDividends().stream()
      .filter(dividend -> dividend.getExDate() != null)
      .filter(dividend -> receivesDividend(startDate, dividend.getExDate()) &&
        !dividend.getExDate().isAfter(endDate))
      .map(dividend -> dividend.getAmount() != null ?
        dividend.getAmount().multiply(shares) : BigDecimal.ZERO)
      .reduce(BigDecimal.ZERO, BigDecimal::add)
      .setScale(USD_SCALE, HALF_UP);

    log.debug("배당금 계산 완료 - 총 배당금: ${}", totalDividends);
    return totalDividends;
  }

  // 연간 배당 수익률을 계산합니다 (%)
  public static BigDecimal calculateDividendYield(BigDecimal totalDividends, BigDecimal shares,
                                                  @Nullable BigDecimal currentPrice) {
    if (currentPrice == null || Decimals.isZero(shares) || Decimals.isZero(currentPrice)) {
      return BigDecimal.ZERO;
    }

    BigDecimal currentValue = shares.multiply(currentPrice);
    return totalDividends.divide(currentValue, PERCENT_PRECISION, HALF_UP)
      .multiply(BacktestConstants.Money.PERCENTAGE_MULTIPLIER)
      .setScale(USD_SCALE, HALF_UP);
  }

  // 판 몫의 원가: 보유 원가 × 판 수 ÷ 보유 수, 보유 전부면 원가 전부
  public static BigDecimal soldCost(BigDecimal cost, BigDecimal sold, BigDecimal held) {
    return sold.compareTo(held) >= 0
      ? cost
      : cost.multiply(sold).divide(held, BacktestConstants.Money.SHARES_SCALE, HALF_UP);
  }

  // 실제 사용된 총 비용 계산 (주식구매비 + 수수료)
  public static BigDecimal calculateTotalCost(@Nullable BigDecimal shares, BigDecimal stockPrice,
                                              @Nullable BigDecimal tradingFee) {
    if (shares == null) {
      throw new BacktestException(BacktestResponse.TRADING_FEE_CALCULATION_ERROR);
    }

    BigDecimal stockCost = shares.multiply(stockPrice);
    BigDecimal fee = tradingFee != null ? tradingFee : BigDecimal.ZERO;
    return stockCost.add(fee).setScale(USD_SCALE, HALF_UP);
  }

  // 매수 후 잔액 계산 (USD)
  public static BigDecimal calculateRemainingCash(@Nullable BigDecimal initialAmount, BigDecimal totalCost) {
    if (initialAmount == null) {
      throw new BacktestException(BacktestResponse.REMAINING_CASH_CALCULATION_ERROR);
    }

    return initialAmount.subtract(totalCost).setScale(USD_SCALE, HALF_UP);
  }
}
