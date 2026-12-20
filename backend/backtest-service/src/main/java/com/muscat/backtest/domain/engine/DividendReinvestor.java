package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.constants.BacktestConstants;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestDataLookups;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

// 배당 재투자: 배당락일마다 보유 주식 수 × 주당 배당 → 세후 → 지급일(없으면 배당락일) 종가로 더 사서 transactions 에 기록
@Slf4j
public final class DividendReinvestor {

  private DividendReinvestor() {}

  public static BigDecimal reinvest(
    MarketDataPort marketData,
    DividendHistoryDto dividendHistory,
    List<StrategyTransaction> transactions,
    String symbol,
    LocalDate firstPurchaseDate,
    boolean reinvestEnabled,
    BigDecimal dividendTaxRate,
    BigDecimal manualPurchaseFxRate,
    BigDecimal currentFxRateValue,
    LocalDate today) {
    return reinvest(marketData, dividendHistory, transactions, symbol, firstPurchaseDate, reinvestEnabled,
      dividendTaxRate, manualPurchaseFxRate, currentFxRateValue, today, exDate -> {});
  }

  // 배당락일 순서로 재투자, 배당마다 먼저 재투자일을 beforeDividend 에 넘김
  public static BigDecimal reinvest(
    MarketDataPort marketData,
    DividendHistoryDto dividendHistory,
    List<StrategyTransaction> transactions,
    String symbol,
    LocalDate firstPurchaseDate,
    boolean reinvestEnabled,
    BigDecimal dividendTaxRate,
    BigDecimal manualPurchaseFxRate,
    BigDecimal currentFxRateValue,
    LocalDate today,
    Consumer<LocalDate> beforeDividend) {

    BigDecimal dividendsReinvested = BigDecimal.ZERO;

    if (!(reinvestEnabled
      && dividendHistory != null
      && dividendHistory.getDividends() != null
      && !dividendHistory.getDividends().isEmpty())) {
      return dividendsReinvested;
    }

    log.info("배당금 재투자 실행 시작: {} 개의 배당 내역", dividendHistory.getDividends().size());

    List<DividendHistoryDto.DividendPayment> dividends = receivable(dividendHistory, firstPurchaseDate, today);
    if (dividends.isEmpty()) {
      log.info("배당금 재투자 완료: 총 ${} 재투자", dividendsReinvested);
      return dividendsReinvested;
    }

    // 재투자일 시세 · 환율을 한 번에 조회
    List<LocalDate> dividendDates = dividends.stream().map(dividend -> reinvestDate(dividend, today)).sorted().toList();
    List<OHLCPriceDto> dividendPrices = marketData.getOHLCPriceRange(
      symbol,
      dividendDates.getFirst().toString(),
      dividendDates.getLast().toString());

    Map<LocalDate, OHLCPriceDto> dividendPriceMap = dividendPrices.stream()
      .filter(OHLCPriceDto::available)
      .collect(Collectors.toMap(OHLCPriceDto::date, p -> p, (existing, replacement) -> replacement));

    final FxRates dividendFxRateMap =
      manualPurchaseFxRate == null
        ? BacktestDataLookups.getBulkFxRates(marketData, dividendDates)
        : FxRates.EMPTY;

    log.info("배당 재투자 데이터 조회 완료: 가격 {}개, 환율 {}개",
      dividendPriceMap.size(), dividendFxRateMap.size());

    for (DividendHistoryDto.DividendPayment dividend : dividends) {
      LocalDate date = reinvestDate(dividend, today);
      beforeDividend.accept(date);
      BigDecimal found = dividendFxRateMap.get(date);
      BigDecimal fxRate = manualPurchaseFxRate != null ? manualPurchaseFxRate
        : found != null ? found : currentFxRateValue;
      dividendsReinvested = dividendsReinvested.add(reinvestOne(dividend, date, transactions, dividendTaxRate,
        dividendPriceMap.get(date), fxRate, dividendFxRateMap.isDefault(date)));
    }

    log.info("배당금 재투자 완료: 총 ${} 재투자", dividendsReinvested);
    return dividendsReinvested;
  }

  // 배당을 받아 더 사는 날(지급일, 지급일이 없거나 오늘 뒤면 배당락일)
  static LocalDate reinvestDate(DividendHistoryDto.DividendPayment dividend, LocalDate today) {
    LocalDate pay = dividend.getPayDate();
    return pay != null && !pay.isAfter(today) ? pay : dividend.getExDate();
  }

  // 첫 매수 뒤 오늘까지 배당락일이 온 배당(배당락일 순서)
  private static List<DividendHistoryDto.DividendPayment> receivable(DividendHistoryDto dividendHistory,
                                                                     LocalDate firstPurchaseDate, LocalDate today) {
    return dividendHistory.getDividends().stream()
      .filter(dividend -> dividend.getExDate() != null)
      .filter(dividend -> BacktestCalculations.receivesDividend(firstPurchaseDate, dividend.getExDate())
        && !dividend.getExDate().isAfter(today))
      .sorted(Comparator.comparing(DividendHistoryDto.DividendPayment::getExDate))
      .toList();
  }

  // 배당락일 보유 주식 수 × 주당 배당의 세후 금액으로 재투자일 종가에 더 산 거래를 남긴 재투자 금액(보유가 없거나 재투자일 시세가 없으면 0)
  private static BigDecimal reinvestOne(DividendHistoryDto.DividendPayment dividend, LocalDate date,
                                        List<StrategyTransaction> transactions, BigDecimal dividendTaxRate, @Nullable OHLCPriceDto priceAtDividendDate,
                                        BigDecimal fxRateAtDividendDate, boolean defaultFx) {
    BigDecimal sharesAtDividendDate = transactions.stream()
      .filter(tx -> BacktestCalculations.receivesDividend(tx.tradedOn(), dividend.getExDate()))
      .map(StrategyTransaction::getShares)
      .reduce(BigDecimal.ZERO, BigDecimal::add);
    if (!Decimals.isPositive(sharesAtDividendDate)) {
      return BigDecimal.ZERO;
    }
    BigDecimal dividendAmount = dividend.getAmount().multiply(sharesAtDividendDate)
      .setScale(BacktestConstants.Money.SCALE, BacktestConstants.Money.ROUNDING_MODE);

    BigDecimal afterTaxDividend = BacktestCalculations.afterDividendTax(dividendAmount, dividendTaxRate, true);
    if (Decimals.isPositive(dividendTaxRate)) {
      log.debug("배당 원천징수: {} - 배당금 ${} → 세후 ${} (세율 {}%)",
        dividend.getExDate(), dividendAmount, afterTaxDividend,
        dividendTaxRate.multiply(BacktestConstants.Money.PERCENTAGE_MULTIPLIER));
    }
    if (priceAtDividendDate == null || !priceAtDividendDate.available()) {
      return BigDecimal.ZERO;
    }

    BigDecimal dividendDayPrice = PriceLookup.effectiveClose(priceAtDividendDate);
    BigDecimal additionalShares = afterTaxDividend.divide(
      dividendDayPrice, BacktestConstants.Money.SHARES_SCALE,
      BacktestConstants.Money.ROUNDING_MODE);

    transactions.add(StrategyTransaction.reinvestment(new StrategyTransaction.Order(null, null, date,
      priceAtDividendDate.date(), dividendDayPrice, fxRateAtDividendDate, defaultFx ? date : null,
      BacktestConstants.TransactionTrigger.DIVIDEND_REINVESTMENT), additionalShares, null));

    log.debug("배당 재투자: {} - ${} ({}주 보유) -> {}주 추가 매수 @${}",
      dividend.getExDate(), afterTaxDividend, sharesAtDividendDate,
      additionalShares, dividendDayPrice);
    return afterTaxDividend;
  }
}
