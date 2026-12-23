package com.muscat.trade.infra.client;

import com.muscat.trade.common.enums.response.TradeResponse;
import com.muscat.trade.common.exception.TradeException;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.dto.account.DividendSettlementPageDto;
import com.muscat.trade.domain.dto.account.ExchangeRecordDto;
import com.muscat.trade.domain.port.AccountPort;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// Resilience4j 패턴 적용 Wrapper(서킷브레이커 · 재시도)
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceClientWrapper implements AccountPort {

  private final UserServiceClient userServiceClient;

  @CircuitBreaker(name = "userService")
  @Retry(name = "userService", fallbackMethod = "getAccountBalanceFallback")
  public AccountBalanceDto getAccountBalance(Long accountId, String keycloakId) {
    log.debug("Calling user-service getAccountBalance for accountId: {}", accountId);
    return userServiceClient.getAccountBalance(accountId, keycloakId);
  }

  @CircuitBreaker(name = "userService")
  @Retry(name = "userService", fallbackMethod = "getExchangeRecordsFallback")
  public List<ExchangeRecordDto> getExchangeRecords(String keycloakId) {
    log.debug("Calling user-service getExchangeRecords");
    return userServiceClient.getExchangeRecords(keycloakId);
  }

  // 재시도 · 대체 동작 없이 그대로(백필이 쪽마다 실패를 처리)
  @Override
  public DividendSettlementPageDto getDividendSettlements(int page, int size) {
    return userServiceClient.getDividendSettlements(page, size);
  }

  private AccountBalanceDto getAccountBalanceFallback(Long accountId, String keycloakId, Exception ex) {
    // 404 · 403 은 장애가 아니라 계좌 없음 · 접근 거부(남의 계좌도 404)
    if (ex instanceof FeignException.NotFound) {
      throw new TradeException(TradeResponse.ACCOUNT_NOT_FOUND, ex);
    }
    if (ex instanceof FeignException.Forbidden) {
      throw new TradeException(TradeResponse.ACCOUNT_ACCESS_DENIED, ex);
    }
    log.error("계좌 잔액 조회 실패(대체 동작): accountId={}, error={}", accountId, ex.getMessage());
    throw new TradeException(TradeResponse.USER_SERVICE_ERROR, ex);
  }

  // 4xx 포함 모든 실패를 사용자 서비스 오류로
  private List<ExchangeRecordDto> getExchangeRecordsFallback(String keycloakId, Exception ex) {
    log.error("환전 기록 조회 실패(대체 동작): error={}", ex.getMessage());
    throw new TradeException(TradeResponse.USER_SERVICE_ERROR, ex);
  }
}
