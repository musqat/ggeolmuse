package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.response.TransactionHistoryItem;
import java.util.List;

// 매매와 배당을 합친 거래 내역
public interface TransactionHistoryService {

  // 최근 매매 1000 건과 모든 배당 몫(거래일 최신순, 같은 날은 매매 · 배당 순서)
  List<TransactionHistoryItem> history(String userId);
}
