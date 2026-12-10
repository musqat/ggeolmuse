package com.muscat.backtest.domain.service.impl;

import com.muscat.backtest.common.enums.type.BacktestMode;
import com.muscat.backtest.domain.dto.BacktestStatRow;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse.ModeSymbol;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse.Ranked;
import com.muscat.backtest.domain.repository.BacktestHistoryRepository;
import com.muscat.backtest.domain.service.BacktestStatsService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 이력 표의 모드 · 요청 값을 읽어 메모리에서 셈
@Slf4j
@Service
@RequiredArgsConstructor
public class BacktestStatsServiceImpl implements BacktestStatsService {

  // 이력 시각은 한국 벽시계
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");

  private final BacktestHistoryRepository backtestHistoryRepository;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public BacktestStatsResponse stats(int days) {
    LocalDate today = LocalDate.ofInstant(clock.instant(), KST);
    LocalDateTime from = today.minusDays(days - 1L).atStartOfDay();
    List<BacktestStatRow> rows = backtestHistoryRepository.findByCreatedAtGreaterThanEqual(from);

    Map<String, Long> symbols = new HashMap<>();
    Map<String, Long> modes = new HashMap<>();
    Map<ModeSymbolKey, Long> modeSymbols = new HashMap<>();
    for (BacktestStatRow row : rows) {
      BacktestMode mode = row.backtestMode();
      Set<String> picked = symbolsOf(row.requestParams());
      picked.forEach(symbol -> symbols.merge(symbol, 1L, Long::sum));
      if (mode != null) {
        modes.merge(mode.name(), 1L, Long::sum);
        picked.forEach(symbol -> modeSymbols.merge(new ModeSymbolKey(mode.name(), symbol), 1L, Long::sum));
      }
    }
    return new BacktestStatsResponse(days, rows.size(), ranked(symbols), ranked(modes), rankedPairs(modeSymbols));
  }

  // 요청 값의 symbol · symbols · assets[].symbol (신호 종목은 고른 종목이 아니라 뺌), 읽지 못하면 비움
  private Set<String> symbolsOf(String requestParams) {
    Set<String> found = new LinkedHashSet<>();
    if (requestParams == null || requestParams.isBlank()) {
      return found;
    }
    try {
      JsonNode root = objectMapper.readTree(requestParams);
      add(found, root.get("symbol"));
      root.path("symbols").forEach(node -> add(found, node));
      root.path("assets").forEach(asset -> add(found, asset.get("symbol")));
    } catch (JacksonException e) {
      log.warn("이력 요청 값을 읽지 못해 종목 없이 셈: {}", e.getOriginalMessage());
    }
    return found;
  }

  private static void add(Set<String> found, JsonNode node) {
    if (node != null && node.isString() && !node.asString().isBlank()) {
      found.add(node.asString().trim().toUpperCase(Locale.ROOT));
    }
  }

  private static List<Ranked> ranked(Map<String, Long> counts) {
    return counts.entrySet().stream()
      .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
      .limit(TOP)
      .map(entry -> new Ranked(entry.getKey(), entry.getValue()))
      .toList();
  }

  private static List<ModeSymbol> rankedPairs(Map<ModeSymbolKey, Long> counts) {
    return counts.entrySet().stream()
      .sorted(Comparator.<Map.Entry<ModeSymbolKey, Long>>comparingLong(Map.Entry::getValue).reversed()
        .thenComparing(entry -> entry.getKey().mode())
        .thenComparing(entry -> entry.getKey().symbol()))
      .limit(TOP)
      .map(entry -> new ModeSymbol(entry.getKey().mode(), entry.getKey().symbol(), entry.getValue()))
      .toList();
  }

  private record ModeSymbolKey(String mode, String symbol) {
  }
}
