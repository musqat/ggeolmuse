package com.muscat.marketdata.api.controller;

import com.muscat.marketdata.datasource.common.CandleBatchService;
import com.muscat.marketdata.domain.dto.BatchResult;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.CandleUpdateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 관리자 전용 데이터 수집 API
@Slf4j
@Tag(name = "Market Batch Admin", description = "일봉 수집 (관리자, Alpha Vantage 를 쓸 때만)")
@RestController
@RequestMapping("/api/admin/market/batch")
@RequiredArgsConstructor
@ConditionalOnProperty(
  name = "marketdata.provider",
  havingValue = "alphavantage"
)
public class DataCollectionController {

  private static final ZoneId MARKET_TIMEZONE = ZoneId.of("America/New_York");

  @Value("${marketdata.batch.default-lookback-days.all:365}")
  private int defaultLookbackDaysAll;

  @Value("${marketdata.batch.default-lookback-days.single:90}")
  private int defaultLookbackDaysSingle;

  private final CandleBatchService batchService;
  private final CandleUpdateService candleUpdateService;
  private final CandleService candleService;
  private final Clock clock;

  @Operation(summary = "전 종목 일봉 수집",
    description = "기간을 비우면 오늘까지 정해진 일수만큼 받고, 끝난 뒤 성공 · 실패 수를 돌려줍니다.")
  @PostMapping("/candles")
  public ResponseEntity<Map<String, Object>> collectAllSymbols(
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
    @RequestParam(defaultValue = "true") boolean includeDividends) {

    log.info("전체 심볼 데이터 수집 시작: from={}, to={}, includeDividends={}", from, to, includeDividends);

    LocalDate endDate = to != null ? to : LocalDate.now(clock.withZone(MARKET_TIMEZONE));
    LocalDate startDate = from != null ? from : endDate.minusDays(defaultLookbackDaysAll);

    BatchResult result = batchService.collectAll(startDate, endDate, includeDividends);

    Map<String, Object> responseData = Map.of(
      "period", Map.of("from", startDate, "to", endDate),
      "summary", Map.of(
        "totalSymbols", result.totalSymbols(),
        "successCount", result.successCount(),
        "failureCount", result.failureCount(),
        "totalSavedRecords", result.totalSavedRecords()
      ),
      "options", Map.of("includeDividends", includeDividends)
    );

    log.info("전체 심볼 데이터 수집 완료: 성공={}, 실패={}", result.successCount(), result.failureCount());
    return ResponseEntity.ok(responseData);
  }

  @Operation(summary = "한 종목 일봉 수집",
    description = "기간을 비우면 오늘까지 정해진 일수만큼 받습니다.")
  @PostMapping("/candles/{symbol}")
  public ResponseEntity<Map<String, Object>> collectSingleSymbol(
    @PathVariable String symbol,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
    @RequestParam(defaultValue = "true") boolean includeDividends) {

    log.info("단일 심볼 데이터 수집 시작: symbol={}, from={}, to={}", symbol, from, to);

    LocalDate endDate = to != null ? to : LocalDate.now(clock.withZone(MARKET_TIMEZONE));
    LocalDate startDate = from != null ? from : endDate.minusDays(defaultLookbackDaysSingle);

    int savedRecords = includeDividends
      ? candleUpdateService.saveBoth(symbol, startDate, endDate)
      : candleUpdateService.saveCandles(symbol, startDate, endDate).count();
    if (savedRecords > 0) {
      candleService.evictCandleCaches();
    }

    Map<String, Object> responseData = Map.of(
      "symbol", symbol.toUpperCase(),
      "period", Map.of("from", startDate, "to", endDate),
      "result", Map.of(
        "savedRecords", savedRecords,
        "includeDividends", includeDividends
      )
    );

    log.info("단일 심볼 데이터 수집 완료: symbol={}, savedRecords={}", symbol, savedRecords);
    return ResponseEntity.ok(responseData);
  }

  @Operation(summary = "수집 설정 조회",
    description = "대상 종목 수와 기본 수집 일수를 돌려줍니다.")
  @GetMapping("/status")
  public ResponseEntity<Map<String, Object>> getBatchStatus() {
    log.debug("배치 상태 조회 요청");

    List<String> symbols = batchService.loadSymbols();

    Map<String, Object> responseData = Map.of(
      "symbolsCount", symbols.size(),
      "marketTimezone", MARKET_TIMEZONE.toString(),
      "defaultLookbackDays", Map.of(
        "allAssets", defaultLookbackDaysAll,
        "singleSymbol", defaultLookbackDaysSingle
      )
    );

    return ResponseEntity.ok(responseData);
  }

}
