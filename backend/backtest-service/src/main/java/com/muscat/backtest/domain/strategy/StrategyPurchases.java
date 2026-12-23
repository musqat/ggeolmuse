package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.domain.dto.response.SignalChart;
import com.muscat.backtest.domain.model.SkippedRound;
import com.muscat.backtest.domain.model.SkippedSpan;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

// 전략이 사고판 거래 · 사지 못한 회차 · 기간 일봉 · 날마다 환율(수동 환율이면 빈 맵) · 예산 부족 구간과 신호 차트(없으면 null)
record StrategyPurchases(List<StrategyTransaction> transactions, List<SkippedRound> skippedRounds,
                         Map<LocalDate, OHLCPriceDto> priceMap, FxRates dailyFx, @Nullable SkippedSpan skippedSpan,
                         @Nullable SignalChart signalChart) {}
