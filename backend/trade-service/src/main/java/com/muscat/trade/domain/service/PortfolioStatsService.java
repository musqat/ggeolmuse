package com.muscat.trade.domain.service;

import com.muscat.trade.common.enums.type.FlowPeriod;
import com.muscat.trade.domain.dto.response.DividendStatsResponse;
import com.muscat.trade.domain.dto.response.FxStatsResponse;
import com.muscat.trade.domain.dto.response.MarketComparisonResponse;
import com.muscat.trade.domain.dto.response.ProfitDetailResponse;
import com.muscat.trade.domain.dto.response.SymbolContributionResponse;
import com.muscat.trade.domain.dto.response.TradingHabitsResponse;

// 계좌 통계 탭 · 시장 비교 조회(열 때마다 체결 · 배당 몫 · 환전 기록 · 종가 · 환율로 계산)
public interface PortfolioStatsService {

  ProfitDetailResponse profit(String userId, String accountId, FlowPeriod period);

  SymbolContributionResponse symbols(String userId, String accountId, FlowPeriod period);

  DividendStatsResponse dividends(String userId, String accountId, FlowPeriod period);

  FxStatsResponse fx(String userId, String accountId, FlowPeriod period);

  TradingHabitsResponse habits(String userId, String accountId, FlowPeriod period);

  MarketComparisonResponse market(String userId, String accountId, FlowPeriod period);
}
