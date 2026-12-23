package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.DcaFrequency;
import com.muscat.backtest.common.enums.type.SkipReason;
import com.muscat.backtest.common.enums.type.StrategyType;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.RoundPurchase;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.engine.CapitalGainsTaxPayer;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.SkippedRound;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestDataLookups;
import com.muscat.backtest.domain.validation.BacktestRequestValidator;
import com.muscat.backtest.domain.validation.RoundLimit;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.exception.BusinessException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// DCA 적립식 투자 전략(매일 · 매주 · 매달 회당 고정 금액이나 고정 주식 수 매수, 배당 재투자 · 원천징수 · 환율 변동은 옵션)
// 예산을 넘는 회차부터는 사지 않고 예산 부족 구간으로 셈
@Component
@RequiredArgsConstructor
@Slf4j
public class DCAStrategy implements InvestmentStrategy, StrategyRule<DcaStrategyRequest> {

  private final MarketDataPort marketData;
  private final ResponseMapper responseMapper;
  private final Clock clock;

  @Override
  public InvestmentStrategy withMarket(MarketDataPort market) {
    return new DCAStrategy(market, responseMapper, clock);
  }

  @Override
  public StrategyType getStrategyType() {
    return StrategyType.DCA;
  }

  @Override
  public StrategyResponse execute(StrategyRequest request) {
    return StrategyRunner.run(this, request, marketData, responseMapper, clock);
  }

  @Override
  public Class<DcaStrategyRequest> requestType() {
    return DcaStrategyRequest.class;
  }

  @Override
  public String label() {
    return "DCA";
  }

  @Override
  public String logContext() {
    return "DCA";
  }

  @Override
  public boolean showsTradeStats() {
    return false;
  }

  @Override
  public void prepare(DcaStrategyRequest request) {
    BacktestRequestValidator.requireNonNull(request);
    BacktestRequestValidator.requireSymbol(request.getSymbol());
    BacktestRequestValidator.requireDateRange(request.getStartDate(), request.getEndDate());
    BacktestRequestValidator.requirePerPurchase(request.getAmountPerPurchase(), request.getSharesPerPurchase());
    Integer day = request.getPurchaseDay();
    if (day != null && (day < 1 || day > 31)) {
      throw new BacktestException(BacktestResponse.INVALID_PURCHASE_DAY);
    }
    Integer interval = request.getInvestmentInterval();
    if (interval != null && (interval < 1 || interval > 12)) {
      throw new BacktestException(BacktestResponse.INVALID_INVESTMENT_INTERVAL);
    }
    BacktestRequestValidator.requireFirstPurchaseInPeriod(request.getFirstPurchaseDate(), request.getStartDate(),
      request.getEndDate());
    BacktestRequestValidator.requireBudget(request.getTotalInvestmentLimit());
    RoundLimit.requireDca(request, LocalDate.now(clock));
  }

  // 정기 적립식 투자 실행(쓸 시세가 없거나 계산이 실패한 회차는 사지 않고 이유를 남김)
  @Override
  public StrategyPurchases trade(DcaStrategyRequest request, RunOptions options, CapitalGainsTaxPayer taxPayer) {
    DcaFrequency frequency = DcaFrequency.orMonthly(request.getFrequency());
    LocalDate actualEndDate = options.valuationDate();
    log.info("DCA 전략 실행 시작: {} - {} 회당 {}", request.getSymbol(), frequency, request.perPurchase());

    List<StrategyTransaction> transactions = new ArrayList<>();
    Integer sharesPerPurchase = request.getSharesPerPurchase();

    // 넣은 돈 · 예산 부족으로 사지 못한 회차 수 · 처음 못 산 계획일(최대 횟수 없음)
    PurchaseRounds budget = new PurchaseRounds(null, request.getTotalInvestmentLimit());

    //  BULK API 사용: 전체 기간의 가격 데이터를 한 번에 조회
    log.info("DCA 전략 - Bulk 데이터 조회 시작: {} ~ {}", request.getStartDate(), actualEndDate);
    Map<LocalDate, OHLCPriceDto> priceMap = BacktestDataLookups.buildPriceMap(
      marketData, request.getSymbol(), request.getStartDate(), actualEndDate);
    if (priceMap.values().stream().noneMatch(PriceLookup::isUsable)) {
      throw new BacktestException(BacktestResponse.DATA_NOT_FOUND);
    }

    LocalDate first = request.getFirstPurchaseDate() != null ? request.getFirstPurchaseDate() : request.getStartDate();
    int purchaseDay = request.getPurchaseDay() != null ? request.getPurchaseDay() : first.getDayOfMonth();
    int interval = request.getInvestmentInterval() != null ? request.getInvestmentInterval() : 1;
    List<DcaSchedule.Round> rounds = DcaSchedule.rounds(priceMap, frequency, first, actualEndDate, purchaseDay, interval);
    log.info("적립식 회차 {}개: {} · 첫 매수일 {} · 투자일 {} · {}개월마다", rounds.size(), frequency, first, purchaseDay,
      interval);

    //  BULK API 사용: 기간의 날마다 환율을 한 번에 조회
    FxRates fxRateMap = FxRates.EMPTY;
    if (options.purchaseFxRate() == null) {
      // 첫 매수일부터 평가일까지
      LocalDate firstTrade = rounds.stream().map(DcaSchedule.Round::trade).filter(Objects::nonNull)
        .map(OHLCPriceDto::date).min(LocalDate::compareTo).orElse(actualEndDate);
      fxRateMap = BacktestDataLookups.buildDailyFxRateMap(marketData, firstTrade, actualEndDate);
      log.info("환율 데이터 조회 완료: {}개", fxRateMap.size());
    }

    List<SkippedRound> skippedRounds = new ArrayList<>();

    //  메모리에서 데이터 조회 (API 호출 없음)
    for (DcaSchedule.Round round : rounds) {
      LocalDate currentDate = round.planned();
      OHLCPriceDto priceData = round.trade();
      if (priceData == null || !PriceLookup.isUsable(priceData)) {
        skippedRounds.add(new SkippedRound(currentDate, SkipReason.NO_PRICE));
        continue;
      }

      // 처음 예산을 넘은 회차부터 끝까지 예산 부족
      if (budget.isShort()) {
        budget.shortOn(currentDate);
        continue;
      }

      // 환율 조회 (메모리에서, 실제로 사는 날)
      BigDecimal purchaseFxRate = options.purchaseFxRate() != null
        ? options.purchaseFxRate() : Objects.requireNonNull(fxRateMap.get(priceData.date()));

      try {
        // 회당 금액이면 수수료를 차감하고 남은 달러로, 주식 수면 매수 체결가 × 주식 수 + 수수료를 원화로
        BigDecimal close = PriceLookup.effectiveClose(priceData);
        RoundPurchase purchase = sharesPerPurchase != null
          ? RoundPurchase.byShares(sharesPerPurchase, close, purchaseFxRate, options.costs())
          : RoundPurchase.byAmount(request.getAmountPerPurchase(), close, purchaseFxRate, options.costs());
        if (budget.exceeds(purchase.amountKrw())) {
          budget.shortOn(currentDate);
          continue;
        }

        // 거래 기록 생성
        StrategyTransaction transaction = StrategyTransaction.buy(new StrategyTransaction.Order(null, null,
            currentDate, priceData.date(), purchase.price(), purchaseFxRate,
            fxRateMap.isDefault(priceData.date()) ? priceData.date() : null,
            sharesPerPurchase != null ? frequency.trigger(sharesPerPurchase, interval) : frequency.trigger()),
          purchase.shares(), purchase.feeUsd(), purchase.amountKrw(), null);

        transactions.add(transaction);
        budget.bought(purchase.amountKrw());

        log.debug("DCA 투자 실행: {} - {}원 투자, {}주 매수 (총 {}원)",
          currentDate, purchase.amountKrw(), purchase.shares(), budget.deposited());
      } catch (BusinessException e) {
        skippedRounds.add(new SkippedRound(currentDate, SkipReason.CALCULATION_ERROR));
        log.warn("적립식 {} 회차 계산 실패, 사지 않음: {}", currentDate, e.getMessage());
      }
    }

    log.info("적립식 못 산 회차 {}, 예산 부족 {}회", skippedRounds.size(), budget.shortRounds());
    return new StrategyPurchases(transactions, skippedRounds, priceMap, fxRateMap, budget.span(), null);
  }

}
