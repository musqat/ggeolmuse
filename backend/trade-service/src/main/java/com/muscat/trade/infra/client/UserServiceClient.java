package com.muscat.trade.infra.client;

import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.account.DividendSettlementPageDto;
import com.muscat.trade.domain.dto.account.ExchangeRecordDto;
import com.muscat.trade.infra.client.dto.AdminRoleDto;
import java.util.List;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "user-service", url = "http://user-service:8080")
public interface UserServiceClient {

  // 받은 Keycloak ID 사용자의 계좌 하나의 주문용 잔액(서비스 토큰)
  @GetMapping("/api/internal/accounts/{accountId}/balance")
  AccountBalanceDto getAccountBalance(@PathVariable("accountId") Long accountId,
                                      @RequestParam("keycloakId") String keycloakId);

  // user 관리자 경로라 관리자 토큰으로만 됨
  @GetMapping("/api/admin/users/dividend-settlements")
  DividendSettlementPageDto getDividendSettlements(@RequestParam("page") int page, @RequestParam("size") int size);

  // 받은 Keycloak ID 사용자의 모든 계좌 환전 기록(오래된 것부터, 서비스 토큰)
  @GetMapping("/api/internal/accounts/exchanges")
  List<ExchangeRecordDto> getExchangeRecords(@RequestParam("keycloakId") String keycloakId);

  // 받은 Keycloak ID 사용자가 활성 관리자인지(서비스 토큰)
  @GetMapping("/api/internal/users/admin-role")
  AdminRoleDto getAdminRole(@RequestParam("keycloakId") String keycloakId);
}
