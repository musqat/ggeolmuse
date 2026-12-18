package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.common.enums.type.StrategyType;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.port.MarketDataPort;

// 투자 전략(자기 타입의 요청만 받음)
public interface InvestmentStrategy {

  StrategyType getStrategyType();

  StrategyResponse execute(StrategyRequest request);

  // 같은 설정에 시세 포트만 바꾼 전략(요청 하나 동안 받은 시세를 다시 묻지 않게)
  InvestmentStrategy withMarket(MarketDataPort market);
}
