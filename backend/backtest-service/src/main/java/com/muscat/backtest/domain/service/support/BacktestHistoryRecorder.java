package com.muscat.backtest.domain.service.support;

import com.muscat.backtest.common.enums.type.BacktestMode;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.domain.dto.request.HistorySource;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.StrategyComparisonRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.request.SymbolComparisonRequest;
import com.muscat.backtest.domain.entity.BacktestHistory;
import com.muscat.backtest.domain.repository.BacktestHistoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
@Slf4j
public class BacktestHistoryRecorder {

  private final BacktestHistoryRepository backtestHistoryRepository;
  private final ObjectMapper objectMapper;

  public BacktestHistoryRecorder(BacktestHistoryRepository backtestHistoryRepository, ObjectMapper objectMapper) {
    this.backtestHistoryRepository = backtestHistoryRepository;
    this.objectMapper = objectMapper;
  }

  // 요청 · 결과 요약 · 출처를 남김, 저장이 실패해도 예외를 내지 않음(백테스트 결과는 그대로)
  public void saveBacktestHistory(String userId, BacktestType backtestType, Object requestParams, HistoryResult result) {
    if (userId == null || userId.isBlank()) {
      log.debug("이력 주인이 없어 저장하지 않음: type={}", backtestType);
      return;
    }
    try {
      String paramsJson = objectMapper.writeValueAsString(requestParams);
      String fxRateMode = determineFxRateMode(requestParams);

      BacktestHistory history = BacktestHistory.builder()
        .userId(userId)
        .backtestType(backtestType)
        .backtestMode(modeOf(requestParams))
        .requestParams(paramsJson)
        .fxRateMode(fxRateMode)
        .totalReturnPercent(result.totalReturnPercent())
        .finalAssetKrw(result.finalAssetKrw())
        .cagr(result.cagr())
        .mdd(result.mdd())
        .source(requestParams instanceof HistorySource request ? request.getSource() : null)
        .build();
      backtestHistoryRepository.save(history);
      log.debug("백테스트 히스토리 저장 완료: userId={}, type={}, fxMode={}", userId, backtestType, fxRateMode);
    } catch (JacksonException e) {
      log.warn("JSON 변환 오류: userId={}, error={}", userId, e.getMessage());
    } catch (RuntimeException e) {
      log.warn("백테스트 히스토리 저장 실패: userId={}, error={}", userId, e.getMessage());
    }
  }

  // 요청 종류의 모드(전략 요청은 전략 타입, 그 밖은 단순 매수)
  private static BacktestMode modeOf(Object requestParams) {
    return switch (requestParams) {
      case PortfolioRequest ignored -> BacktestMode.PORTFOLIO;
      case SymbolComparisonRequest ignored -> BacktestMode.SYMBOL_COMPARISON;
      case StrategyComparisonRequest ignored -> BacktestMode.STRATEGY_COMPARISON;
      case StrategyRequest strategy -> BacktestMode.valueOf(strategy.getStrategyType().name());
      default -> BacktestMode.SIMPLE;
    };
  }

  // 매수 · 현재 환율 중 하나라도 있으면 manual, 없으면 auto
  private String determineFxRateMode(Object requestParams) {
    try {
      var jsonNode = objectMapper.valueToTree(requestParams);
      boolean hasPurchaseFxRate = jsonNode.has("purchaseFxRate") && !jsonNode.get("purchaseFxRate").isNull();
      boolean hasCurrentFxRate = jsonNode.has("currentFxRate") && !jsonNode.get("currentFxRate").isNull();

      return (hasPurchaseFxRate || hasCurrentFxRate) ? "manual" : "auto";
    } catch (Exception e) {
      log.warn("환율 모드 판단 실패, 기본값(auto) 사용: {}", e.getMessage());
      return "auto";
    }
  }
}
