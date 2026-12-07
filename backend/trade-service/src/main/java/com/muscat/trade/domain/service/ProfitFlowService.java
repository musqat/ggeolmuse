package com.muscat.trade.domain.service;

import com.muscat.trade.common.enums.type.FlowPeriod;
import com.muscat.trade.domain.dto.response.ProfitFlowResponse;
import com.muscat.trade.domain.dto.response.ProfitFlowResponse.ProfitPoint;
import com.muscat.trade.domain.service.support.PortfolioStatsReader.AccountActivity;
import java.time.LocalDate;
import java.util.List;

// 계좌 수익 흐름 조회(저장분을 읽고 모자라거나 바뀐 날짜만 다시 계산해 저장, 원격 호출은 트랜잭션 밖)
public interface ProfitFlowService {

  ProfitFlowResponse flow(String userId, String accountId, FlowPeriod period);

  List<ProfitPoint> points(String userId, List<AccountActivity> activities, LocalDate today);
}
