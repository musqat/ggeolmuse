package com.muscat.marketdata.api.controller;

import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.commonlib.dto.FxRateRangeDto;
import com.muscat.marketdata.common.validation.StorableDate;
import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.dto.FxRateDto;
import com.muscat.marketdata.domain.dto.OHLCPriceDto;
import com.muscat.marketdata.domain.dto.SplitDto;
import com.muscat.marketdata.domain.dto.StockPriceDto;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.DividendService;
import com.muscat.marketdata.domain.service.FxRateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 내부 서비스 간 통신용 컨트롤러
 */
@Slf4j
@Tag(name = "Internal Market", description = "서비스 사이 시세 조회 API(서비스 토큰)")
@RestController
@Validated
@RequestMapping("/api/internal/market")
@RequiredArgsConstructor
public class InternalMarketController {

  private final CandleService candleService;
  private final DividendService dividendService;
  private final FxRateService fxRateService;

  @Operation(summary = "하루 일봉 조회")
  @GetMapping("/ohlc/{symbol}")
  public ResponseEntity<OHLCPriceDto> getOHLCPrice(
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @StorableDate LocalDate date) {

    log.debug("내부 OHLC 조회 요청: symbol={}, date={}", symbol, date);

    OHLCPriceDto result = candleService.getOHLCPrice(symbol, date);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(summary = "기간 일봉 조회")
  @GetMapping("/ohlc/{symbol}/range")
  public ResponseEntity<List<OHLCPriceDto>> getOHLCPriceRange(
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @StorableDate LocalDate startDate,
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @StorableDate LocalDate endDate) {

    log.debug("내부 OHLC 범위 조회 요청: symbol={}, startDate={}, endDate={}", symbol, startDate, endDate);

    List<OHLCPriceDto> result = candleService.getOHLCPriceRange(symbol, startDate, endDate);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(summary = "분할 조회",
    description = "시작일부터 난 분할의 날짜와 비율을 돌려줍니다.")
  @GetMapping("/splits/{symbol}")
  public ResponseEntity<List<SplitDto>> getSplits(
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @StorableDate LocalDate startDate) {
    log.debug("내부 분할 조회 요청: symbol={}, startDate={}", symbol, startDate);

    return ResponseEntity.ok(candleService.getSplits(symbol, startDate));
  }

  @Operation(summary = "현재가 조회")
  @GetMapping("/price/{symbol}")
  public ResponseEntity<StockPriceDto> getCurrentPrice(
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.debug("내부 현재가 조회 요청: symbol={}", symbol);

    StockPriceDto result = candleService.getCurrentPrice(symbol);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(summary = "여러 종목 현재가 조회")
  @GetMapping("/prices")
  public ResponseEntity<Map<String, StockPriceDto>> getCurrentPrices(
    @RequestParam("symbols") List<String> symbols) {
    log.debug("내부 다중 현재가 조회 요청: symbols={}", symbols);

    return ResponseEntity.status(HttpStatus.OK).body(candleService.getCurrentPrices(symbols));
  }

  @Operation(summary = "하루 환율 조회",
    description = "환율이 없으면 404 입니다.")
  @GetMapping("/fx/{date}")
  public ResponseEntity<FxRateDto> getFxRate(
    @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) @StorableDate LocalDate date) {
    log.debug("내부 환율 조회 요청: date={}", date);

    var fxRate = fxRateService.findByDate(date);

    if (fxRate == null) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    return ResponseEntity.status(HttpStatus.OK).body(FxRateDto.from(fxRate));
  }

  @Operation(summary = "가장 최근 환율 조회",
    description = "저장된 환율이 없으면 404 입니다.")
  @GetMapping("/fx/latest")
  public ResponseEntity<FxRateDto> getLatestFxRate() {
    log.debug("내부 최신 환율 조회 요청");

    var fxRate = fxRateService.getLatestRate();

    if (fxRate.isEmpty()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    return ResponseEntity.status(HttpStatus.OK).body(FxRateDto.from(fxRate.get()));
  }

  @Operation(summary = "환율 최저 · 최고 조회",
    description = "저장된 환율 전체가 대상이고, 환율이 없으면 404 입니다.")
  @GetMapping("/fx/range")
  public ResponseEntity<FxRateRangeDto> getFxRateRange() {
    return fxRateService.getRange()
      .map(ResponseEntity::ok)
      .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).build());
  }

  @Operation(summary = "여러 날짜 환율 조회",
    description = "날짜를 키로 돌려줍니다.")
  @PostMapping("/fx/bulk")
  public ResponseEntity<Map<String, BigDecimal>> getBulkFxRates(
    @RequestBody @Size(max = FxRateService.MAX_BULK_DATES) List<@NotNull @StorableDate LocalDate> dates) {
    log.debug("내부 Bulk 환율 조회 요청: dates size={}", dates.size());

    // 날짜 문자열 -> 환율
    Map<String, BigDecimal> result = new HashMap<>();
    fxRateService.findByDates(dates).forEach((date, rate) -> result.put(date.toString(), rate));

    log.debug("Bulk 환율 조회 완료: {}개 요청, {}개 반환", dates.size(), result.size());

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(summary = "배당 이력 조회",
    description = "시작일 · 끝일을 비우면 그쪽 제한이 없습니다.")
  @GetMapping("/dividend/{symbol}")
  public ResponseEntity<List<DividendDto>> getDividendHistory(
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @RequestParam(required = false) @StorableDate LocalDate startDate,
    @RequestParam(required = false) @StorableDate LocalDate endDate) {
    log.debug("내부 배당 이력 조회 요청: symbol={}, startDate={}, endDate={}", symbol, startDate, endDate);

    List<DividendDto> dividends = dividendService.getDividendHistory(symbol, startDate, endDate);

    return ResponseEntity.status(HttpStatus.OK).body(dividends);
  }
}
