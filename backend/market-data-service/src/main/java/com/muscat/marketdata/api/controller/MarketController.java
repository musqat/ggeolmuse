package com.muscat.marketdata.api.controller;

import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.marketdata.common.enums.StockSort;
import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.domain.dto.OHLCPriceDto;
import com.muscat.marketdata.domain.dto.StockPriceDto;
import com.muscat.marketdata.domain.dto.SymbolDto;
import com.muscat.marketdata.domain.dto.SymbolSearchDto;
import com.muscat.marketdata.domain.service.AssetService;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.FxRateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@Validated
@RequestMapping("/api/market")
@RequiredArgsConstructor
@Tag(name = "시장 데이터", description = "공개 시장 데이터 API - 주식 시세, OHLC 데이터, 배당 정보, 환율 조회 (인증 선택적)")
public class MarketController {

  // 기간 시세 한 번의 종목 수 × 일수 상한(한 종목은 100년 남짓)
  private static final long MAX_SYMBOL_DAYS = 40_000;

  private final CandleService candleService;
  private final AssetService assetService;
  private final FxRateService fxRateService;

  @Operation(
    summary = "OHLC 데이터 조회",
    description = "지정된 종목과 날짜의 OHLC(시가, 고가, 저가, 종가) 데이터를 조회합니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "OHLC 데이터 조회 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = OHLCPriceDto.class)
      )
    ),
    @ApiResponse(
      responseCode = "404",
      description = "해당 날짜의 데이터를 찾을 수 없음",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    )
  })
  @GetMapping("/ohlc/{symbol}")
  public ResponseEntity<OHLCPriceDto> getOHLCPrice(
    @Parameter(description = "종목 코드 (예: AAPL, MSFT)", example = "AAPL", required = true)
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @Parameter(description = "조회할 날짜", example = "2024-01-15", required = true)
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

    log.debug("OHLC 조회 요청: symbol={}, date={}", symbol, date);

    OHLCPriceDto result = candleService.getOHLCPrice(symbol, date);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(
    summary = "한 종목 기간 OHLC 조회",
    description = "한 종목의 기간 일봉을 날짜 오름차순으로 조회합니다(기간 4만 일까지)"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "기간 OHLC 조회 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = OHLCPriceDto.class)
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 날짜 범위 또는 기간 초과"
    )
  })
  @GetMapping("/ohlc/{symbol}/range")
  public ResponseEntity<List<OHLCPriceDto>> getOHLCPriceRange(
    @Parameter(description = "종목 코드 (예: AAPL, MSFT)", example = "AAPL", required = true)
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @Parameter(description = "시작 날짜", example = "2024-01-01", required = true)
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
    @Parameter(description = "종료 날짜", example = "2024-12-31", required = true)
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
    log.debug("기간 OHLC 조회 요청: symbol={}, startDate={}, endDate={}", symbol, startDate, endDate);
    checkRange(1, startDate, endDate);

    List<OHLCPriceDto> result = candleService.getOHLCPriceRange(symbol, startDate, endDate);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(
    summary = "주식 현재가 조회",
    description = "지정된 종목의 현재가 정보를 조회합니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "현재가 조회 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = StockPriceDto.class),
        examples = @ExampleObject(
          value = """
            {
              "symbol": "AAPL",
              "price": 238.15,
              "timestamp": "2024-09-18T15:30:00Z"
            }
            """
        )
      )
    ),
    @ApiResponse(
      responseCode = "404",
      description = "종목을 찾을 수 없음",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = ProblemDetail.class)
      )
    )
  })
  @GetMapping("/price/{symbol}")
  public ResponseEntity<StockPriceDto> getCurrentPrice(
    @Parameter(description = "종목 코드 (예: AAPL, MSFT)", example = "AAPL", required = true)
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.debug("현재가 조회 요청: symbol={}", symbol);

    StockPriceDto result = candleService.getCurrentPrice(symbol);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  @Operation(
    summary = "여러 종목 현재가 일괄 조회",
    description = "여러 종목의 현재가를 한 번에 조회합니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "현재가 일괄 조회 성공",
      content = @Content(
        mediaType = "application/json"
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청 (종목 수 초과)"
    )
  })
  @GetMapping("/prices")
  public ResponseEntity<Map<String, StockPriceDto>> getCurrentPrices(
    @Parameter(description = "종목 코드 리스트 (1-50개, 예: AAPL,MSFT,GOOGL)", required = true)
    @RequestParam("symbols") @Size(min = 1, max = 50) List<String> symbols) {
    log.debug("다중 현재가 조회 요청: symbols={}", symbols);

    return ResponseEntity.status(HttpStatus.OK).body(candleService.getCurrentPrices(symbols));
  }

  @Operation(
    summary = "종목 티커 목록 조회",
    description = "상장 중인 종목의 티커만 조회합니다(지수 제외). 검색 자동완성에 씁니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "티커 목록 조회 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = SymbolDto.class)
      )
    )
  })
  @GetMapping("/symbols")
  public ResponseEntity<List<SymbolDto>> getActiveSymbols() {
    log.debug("활성 종목 티커 조회 요청");

    List<SymbolDto> symbols = assetService.getActiveSymbols().stream()
      .map(SymbolDto::new)
      .toList();

    log.debug("활성 종목 티커 조회 완료: {} 개", symbols.size());
    return ResponseEntity.status(HttpStatus.OK).body(symbols);
  }

  @Operation(
    summary = "종목 이름 검색",
    description = "상장 중인 종목(지수 제외)에서 티커나 회사 이름에 검색어가 든 종목, 같은 티커 → 티커 앞부분 → 티커순"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "종목 이름 검색 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = SymbolSearchDto.class)
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "빈 검색어 · 50자 넘는 검색어 · 1~20 밖의 개수"
    )
  })
  @GetMapping("/symbols/search")
  public ResponseEntity<List<SymbolSearchDto>> searchSymbols(
    @Parameter(description = "검색어 (티커나 회사 이름 일부, 50자까지)", example = "apple", required = true)
    @RequestParam @NotBlank @Size(max = 50) String q,
    @Parameter(description = "개수 (1~20)", example = "20")
    @RequestParam(defaultValue = "20") @Min(1) @Max(20) int limit) {
    List<SymbolSearchDto> matches = assetService.searchListedSymbols(q, limit).stream()
      .map(asset -> new SymbolSearchDto(asset.getSymbol(), asset.getName()))
      .toList();
    return ResponseEntity.ok(matches);
  }

  @Operation(
    summary = "종목 목록과 현재가 조회 (페이지네이션)",
    description = "상장 중인 종목(지수 제외)의 기본 정보와 최신 종가를 페이지 단위로 조회합니다. 시가총액 또는 최근 1년 배당수익률로 정렬하고, 전일 종가 · 등락률 · 거래량은 비워 둡니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "종목 목록과 현재가 조회 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = StockPriceDto.class)
      )
    )
  })
  @GetMapping("/stocks")
  public ResponseEntity<Page<StockPriceDto>> getAllStocksWithPrices(
    @Parameter(description = "페이지 번호 (0부터 시작)", example = "0")
    @RequestParam(defaultValue = "0") @Min(0) int page,
    @Parameter(description = "페이지 크기 (1~200)", example = "50")
    @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size,
    @Parameter(description = "정렬 방향 (asc: 오름차순, desc: 내림차순)", example = "desc")
    @RequestParam(defaultValue = "desc") String direction,
    @Parameter(description = "자산 유형 필터 (ALL, EQUITY, ETF)", example = "ALL")
    @RequestParam(required = false) String assetType,
    @Parameter(description = "정렬 기준 (marketCap: 시가총액, dividendYield: 최근 1년 배당수익률)", example = "marketCap")
    @RequestParam(defaultValue = "marketCap") String sort) {
    log.debug("종목 목록과 현재가 조회 요청: page={}, size={}, direction={}, assetType={}, sort={}",
      page, size, direction, assetType, sort);

    Pageable pageable =
      PageRequest.of(page, size);
    Page<StockPriceDto> stocks =
      candleService.getAllStocksWithPrices(pageable, direction, assetType, StockSort.from(sort));

    log.debug("종목 목록과 현재가 조회 완료: {} 개 (전체 {}개 중)", stocks.getNumberOfElements(), stocks.getTotalElements());
    return ResponseEntity.status(HttpStatus.OK).body(stocks);
  }

  @Operation(
    summary = "다중 종목 OHLC 데이터 조회",
    description = "여러 종목의 지정 기간 OHLC 데이터를 일괄 조회합니다"
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "다중 OHLC 데이터 조회 성공",
      content = @Content(
        mediaType = "application/json",
        schema = @Schema(implementation = OHLCPriceDto.class)
      )
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청 (종목 수 초과 또는 잘못된 날짜 범위)"
    )
  })
  @GetMapping("/ohlc/multiple")
  public ResponseEntity<List<OHLCPriceDto>> getMultipleOHLCPrices(
    @Parameter(description = "종목 코드 목록 (1-50개)", example = "[\"AAPL\", \"MSFT\", \"GOOGL\"]", required = true)
    @RequestParam @Size(min = 1, max = 50) List<@Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String> symbols,
    @Parameter(description = "시작 날짜", example = "2024-01-01", required = true)
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
    @Parameter(description = "종료 날짜", example = "2024-12-31", required = true)
    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
    log.debug("다중 OHLC 조회 요청: symbols={}, startDate={}, endDate={}", symbols, startDate, endDate);
    checkRange(symbols.size(), startDate, endDate);

    List<OHLCPriceDto> result = candleService.getMultipleOHLCPrices(symbols, startDate, endDate);

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

  // 시작일이 종료일보다 늦거나 종목 수 × 일수가 상한을 넘으면 400
  private static void checkRange(int symbols, LocalDate startDate, LocalDate endDate) {
    if (startDate.isAfter(endDate)) {
      throw new MarketDataException(MarketDataResponse.INVALID_DATE_RANGE);
    }
    if (symbols * (ChronoUnit.DAYS.between(startDate, endDate) + 1) > MAX_SYMBOL_DAYS) {
      throw new MarketDataException(MarketDataResponse.OHLC_RANGE_TOO_LARGE);
    }
  }

  @Operation(
    summary = "Bulk 환율 조회",
    description = "여러 날짜의 USD/KRW 환율을 한 번에 조회합니다. 그 날짜 환율이 없으면 이전 가장 가까운 영업일 환율을 줍니다. 백테스트 차트 등에서 사용됩니다. URL 길이 제한을 피하기 위해 POST 요청을 사용합니다."
  )
  @ApiResponses(value = {
    @ApiResponse(
      responseCode = "200",
      description = "Bulk 환율 조회 성공"
    ),
    @ApiResponse(
      responseCode = "400",
      description = "잘못된 요청"
    )
  })
  @PostMapping("/fx/bulk")
  public ResponseEntity<Map<String, BigDecimal>> getBulkFxRates(
    @Parameter(description = "조회할 날짜 리스트 (YYYY-MM-DD, 최대 30000개)", required = true)
    @RequestBody @Size(max = FxRateService.MAX_BULK_DATES)
    List<@NotNull LocalDate> dates) {

    log.debug("Bulk 환율 조회 요청: dates size={}", dates.size());

    // 날짜 문자열 -> 환율
    Map<String, BigDecimal> result = new HashMap<>();
    fxRateService.findByDates(dates).forEach((date, rate) -> result.put(date.toString(), rate));

    log.debug("Bulk 환율 조회 완료: {}개 요청, {}개 반환", dates.size(), result.size());

    return ResponseEntity.status(HttpStatus.OK).body(result);
  }

}
