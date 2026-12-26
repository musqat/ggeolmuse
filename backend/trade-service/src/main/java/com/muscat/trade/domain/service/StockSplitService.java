package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.SplitApplyResult;
import com.muscat.trade.domain.dto.SplitRatio;
import java.util.List;

// 분할 전 체결을 분할 기준 수량 · 체결가로 맞추고 보유 · 배당 몫을 다시 계산
public interface StockSplitService {

  SplitApplyResult apply(String symbol, List<SplitRatio> splits);
}
