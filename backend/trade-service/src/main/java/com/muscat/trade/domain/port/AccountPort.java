package com.muscat.trade.domain.port;

import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.account.DividendSettlementPageDto;
import com.muscat.trade.domain.dto.account.ExchangeRecordDto;
import java.util.List;

// 계좌 잔액 · 환전 기록 · 배당 정산 조회 포트
public interface AccountPort {

  // 받은 Keycloak ID 사용자의 계좌 하나(없거나 남의 계좌면 ACCOUNT_NOT_FOUND, 못 받으면 USER_SERVICE_ERROR)
  AccountBalanceDto getAccountBalance(Long accountId, String keycloakId);

  // 받은 Keycloak ID 사용자의 모든 계좌 환전 기록(오래된 것부터)
  List<ExchangeRecordDto> getExchangeRecords(String keycloakId);

  // 배당 정산 한 쪽(관리자 토큰으로만 됨)
  DividendSettlementPageDto getDividendSettlements(int page, int size);
}
