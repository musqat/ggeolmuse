package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.engine.CapitalGainsTaxPayer;
import com.muscat.backtest.domain.model.RunOptions;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

// 한 종목 전략마다 다른 부분: 요청 검사와 사고파는 규칙
interface StrategyRule<R extends StrategyRequest> {

  Class<R> requestType();

  // 로그에 쓰는 전략 이름
  String label();

  // 로그 문맥의 작업 이름
  String logContext();

  // 요청 검사(null 도 막음)와 빈 체결 시점 채우기
  void prepare(R request);

  // 시세 · 환율을 받아 기간 동안 사고팖
  StrategyPurchases trade(R request, RunOptions options, CapitalGainsTaxPayer taxPayer);

  // 연말 정리를 사고팔면서 하는지(아니면 마무리에서 함)
  default boolean harvestsWhileTrading(R request) {
    return false;
  }

  // 첫 매수 전까지 현금으로 들고 기다리는 투자금(없으면 null)
  default @Nullable BigDecimal waitingKrw(R request) {
    return null;
  }

  // 매매 통계 · 사서 보유한 결과 비교를 응답에 넣는지
  default boolean showsTradeStats() {
    return true;
  }
}
