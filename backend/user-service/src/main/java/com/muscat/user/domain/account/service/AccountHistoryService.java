package com.muscat.user.domain.account.service;

import com.muscat.user.domain.account.dto.response.ExchangeRecordDto;
import java.util.List;

public interface AccountHistoryService {

  // 사용자의 모든 계좌 환전 기록, 오래된 것부터
  List<ExchangeRecordDto> getExchangeRecords(Long userId);
}
