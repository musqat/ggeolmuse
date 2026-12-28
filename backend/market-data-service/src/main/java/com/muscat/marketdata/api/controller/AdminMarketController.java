package com.muscat.marketdata.api.controller;

import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.marketdata.common.enums.FxCollectMode;
import com.muscat.marketdata.common.enums.SymbolScanKind;
import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.datasource.common.SymbolCollector;
import com.muscat.marketdata.domain.dto.AssetSummaryDto;
import com.muscat.marketdata.domain.dto.admin.AdminAssetDto;
import com.muscat.marketdata.domain.dto.admin.AssetListStatus;
import com.muscat.marketdata.domain.dto.admin.AssetResponse;
import com.muscat.marketdata.domain.dto.admin.BulkDeleteRequest;
import com.muscat.marketdata.domain.dto.admin.BulkDeleteResponse;
import com.muscat.marketdata.domain.dto.admin.BulkRestoreRequest;
import com.muscat.marketdata.domain.dto.admin.BulkRestoreResponse;
import com.muscat.marketdata.domain.dto.admin.CreateAssetRequest;
import com.muscat.marketdata.domain.dto.admin.FxCollectResponse;
import com.muscat.marketdata.domain.dto.admin.PageResponse;
import com.muscat.marketdata.domain.dto.admin.RefreshAllResponse;
import com.muscat.marketdata.domain.dto.admin.RefreshRequest;
import com.muscat.marketdata.domain.dto.admin.RefreshResponse;
import com.muscat.marketdata.domain.dto.admin.UnadjustedResponse;
import com.muscat.marketdata.domain.dto.admin.UpdateAssetRequest;
import com.muscat.marketdata.domain.dto.admin.UpdateResponse;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.CandleRefreshResult;
import com.muscat.marketdata.domain.model.SymbolScanResult;
import com.muscat.marketdata.domain.service.AssetPriceBatchUpdater;
import com.muscat.marketdata.domain.service.AssetService;
import com.muscat.marketdata.domain.service.CandleRefreshService;
import com.muscat.marketdata.domain.service.FxCollectionService;
import com.muscat.marketdata.domain.service.SymbolScanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

// 관리자용 종목 · 시세 관리 API
@Slf4j
@Tag(name = "Market Admin", description = "종목 · 일봉 · 환율 관리 (관리자)")
@RestController
@RequestMapping("/api/admin/market")
@RequiredArgsConstructor
@Validated
public class AdminMarketController {

  private final AssetService assetService;
  private final AssetPriceBatchUpdater priceBatchUpdater;
  private final SymbolScanService scanService;
  private final CandleRefreshService candleRefreshService;
  private final FxCollectionService fxCollectionService;
  private final AdminJobRunner jobRunner;

  // yahoo 프로바이더에서만 뜨는 빈이라 선택 주입
  private final ObjectProvider<SymbolCollector> symbolCollectorProvider;

  @Operation(summary = "종목 검색",
    description = "티커나 회사 이름으로 20개까지 찾습니다. 상장폐지 · 제외 종목도 나옵니다.")
  @GetMapping("/assets/search")
  public ResponseEntity<List<AssetSummaryDto>> searchSymbols(@RequestParam String keyword) {
    log.info("심볼 검색 요청: keyword={}", keyword);
    return ResponseEntity.ok(assetService.searchSymbols(keyword).stream().map(AssetSummaryDto::from).toList());
  }

  @Operation(summary = "등록 전 종목 미리 보기",
    description = "공급원에서 회사 정보를 받아 보여 주고 저장하지 않습니다.")
  @GetMapping("/assets/preview/{symbol}")
  public ResponseEntity<AdminAssetDto> previewSymbol(@PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.info("심볼 미리보기 요청: symbol={}", symbol);
    return assetService.previewSymbol(symbol)
      .map(AdminAssetDto::from)
      .map(ResponseEntity::ok)
      .orElse(ResponseEntity.notFound().build());
  }

  @Operation(summary = "종목 목록 조회",
    description = "상장 · 상장폐지 · 제외 가운데 하나를 가격과 최신 일봉 날짜를 더해 돌려줍니다.")
  @GetMapping("/assets/summary")
  public ResponseEntity<PageResponse<AssetSummaryDto>> getAllAssetSummaries(
    @RequestParam(defaultValue = "0") @Min(0) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(CommonConstants.MAX_PAGE_SIZE) int size,
    @RequestParam(defaultValue = "symbol") String sortBy,
    @RequestParam(defaultValue = "asc") String direction,
    @RequestParam(defaultValue = "LISTED") AssetListStatus status) {

    log.info("심볼 요약 조회 (status={}, page={}, size={}, sort={},{})",
      status, page, size, sortBy, direction);

    Sort.Direction sortDirection = direction.equalsIgnoreCase("desc")
      ? Sort.Direction.DESC : Sort.Direction.ASC;
    Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sortBy));

    Page<AssetSummaryDto> summaries = assetService.getAllAssetSummaries(pageable, status);
    return ResponseEntity.ok(PageResponse.from(summaries));
  }

  @Operation(summary = "종목 조회")
  @GetMapping("/assets/{symbol}")
  public ResponseEntity<AdminAssetDto> getAsset(@PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.info("심볼 조회: symbol={}", symbol);
    return assetService.getAsset(symbol)
      .map(AdminAssetDto::from)
      .map(ResponseEntity::ok)
      .orElse(ResponseEntity.notFound().build());
  }

  @Operation(summary = "종목 추가",
    description = "이름 · 국가 · 통화 · 유형이 비면 공급원에서 채웁니다. 원하면 일봉 수집도 시작합니다.")
  @PostMapping("/assets")
  public ResponseEntity<AssetResponse> createAsset(@Valid @RequestBody CreateAssetRequest request) {
    log.info("심볼 추가 요청: symbol={}, collectData={}", request.getSymbol(), request.isCollectData());

    Asset asset = assetService.createAsset(
      request.getSymbol(),
      request.getName(),
      request.getCountry(),
      request.getCurrency(),
      request.getAssetType(),
      request.isCollectData(),
      request.getFromDate(),
      request.getToDate(),
      request.isIncludeDividends()
    );

    String message = request.isCollectData() ? "심볼이 추가되었고 데이터 수집이 시작되었습니다." : "심볼이 추가되었습니다.";
    return ResponseEntity.status(HttpStatus.CREATED).body(AssetResponse.of(asset, message));
  }

  @Operation(summary = "종목 이름 수정")
  @PutMapping("/assets/{symbol}")
  public ResponseEntity<AssetResponse> updateAsset(
    @PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol,
    @Valid @RequestBody UpdateAssetRequest request) {
    log.info("종목 이름 수정 요청: symbol={}, name={}", symbol, request.getName());

    Asset asset = assetService.updateAssetName(symbol, request.getName());
    return ResponseEntity.ok(AssetResponse.of(asset, "종목 이름이 수정되었습니다."));
  }

  @Operation(summary = "종목 내리기",
    description = "지우지 않고 비활성으로 바꾼 뒤 폐지일을 오늘로 적습니다.")
  @DeleteMapping("/assets/{symbol}")
  public ResponseEntity<Void> deleteAsset(@PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.info("심볼 삭제 요청: symbol={}", symbol);

    assetService.deleteAsset(symbol);
    return ResponseEntity.noContent().build();
  }

  @Operation(summary = "종목 되살리기",
    description = "폐지일을 지우고 수집 대상에 다시 넣습니다.")
  @PostMapping("/assets/{symbol}/restore")
  public ResponseEntity<Void> restoreAsset(@PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.info("심볼 복구 요청: symbol={}", symbol);

    assetService.restoreAsset(symbol);
    return ResponseEntity.noContent().build();
  }

  @Operation(summary = "여러 종목 내리기",
    description = "지우지 않고 비활성으로 바꿉니다.")
  @PostMapping("/assets/bulk-delete")
  public ResponseEntity<BulkDeleteResponse> bulkDeleteAssets(@Valid @RequestBody BulkDeleteRequest request) {
    int size = request.getSymbols() == null ? 0 : request.getSymbols().size();
    log.info("심볼 일괄 삭제 요청: {}개", size);

    int deleted = assetService.deleteAssets(request.getSymbols());
    return ResponseEntity.ok(BulkDeleteResponse.builder()
      .requested(size)
      .deleted(deleted)
      .message(deleted + "개 종목이 비활성화되었습니다.")
      .build());
  }

  @Operation(summary = "여러 종목 되살리기",
    description = "폐지일을 지우고 수집 대상에 다시 넣습니다.")
  @PostMapping("/assets/bulk-restore")
  public ResponseEntity<BulkRestoreResponse> bulkRestoreAssets(@Valid @RequestBody BulkRestoreRequest request) {
    int size = request.getSymbols() == null ? 0 : request.getSymbols().size();
    log.info("심볼 일괄 복구 요청: {}개", size);

    int restored = assetService.restoreAssets(request.getSymbols());
    return ResponseEntity.ok(BulkRestoreResponse.builder()
      .requested(size)
      .restored(restored)
      .message(restored + "개 종목을 되살렸습니다.")
      .build());
  }

  @Operation(summary = "한 종목 일봉 갱신",
    description = "최근 일봉을 바로 받아 저장합니다.")
  @PostMapping("/assets/{symbol}/update-price")
  public ResponseEntity<UpdateResponse> updateAssetPrice(@PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.info("종목 가격 업데이트 요청: symbol={}", symbol);

    assetService.updateAssetPrice(symbol);
    return ResponseEntity.ok(UpdateResponse.of("종목 가격 데이터가 업데이트되었습니다: " + symbol));
  }

  @Operation(summary = "한 종목 시가총액 갱신")
  @PostMapping("/assets/{symbol}/update-market-cap")
  public ResponseEntity<UpdateResponse> updateAssetMarketCap(@PathVariable @NotBlank @Pattern(regexp = CommonConstants.SYMBOL_PATTERN) String symbol) {
    log.info("종목 시가총액 업데이트 요청: symbol={}", symbol);

    assetService.updateAssetMarketCap(symbol);
    return ResponseEntity.ok(UpdateResponse.of("종목 시가총액이 업데이트되었습니다: " + symbol));
  }

  @Operation(summary = "전 종목 시가총액 갱신",
    description = "백그라운드로 시작합니다.")
  @PostMapping("/update/market-cap")
  public ResponseEntity<UpdateResponse> updateMarketCaps() {
    log.info("시가총액 수동 업데이트 요청");

    boolean started = jobRunner.submit("시가총액 전체 갱신", assetService::updateAllMarketCaps);
    if (!started) {
      throw jobBusy();
    }

    return ResponseEntity.ok(UpdateResponse.of("시가총액 업데이트가 백그라운드에서 시작되었습니다."));
  }

  @Operation(summary = "전 종목 일봉 갱신",
    description = "백그라운드로 시작합니다.")
  @PostMapping("/update/candles")
  public ResponseEntity<UpdateResponse> updateCandles() {
    log.info("캔들 데이터 수동 업데이트 요청");

    boolean started = jobRunner.submit("캔들 전체 갱신", priceBatchUpdater::updateAllPrices);
    if (!started) {
      throw jobBusy();
    }

    return ResponseEntity.ok(UpdateResponse.of("캔들 데이터 업데이트가 백그라운드에서 시작되었습니다."));
  }

  @Operation(summary = "새 종목 수집",
    description = "평일 아침 예약과 같은 일을 백그라운드로 시작합니다.")
  @PostMapping("/update/symbols")
  public ResponseEntity<UpdateResponse> collectNewSymbols() {
    log.info("신규 종목 수동 수집 요청");

    SymbolCollector collector = symbolCollectorProvider.getIfAvailable();
    if (collector == null) {
      throw new MarketDataException(MarketDataResponse.SYMBOL_COLLECTOR_UNAVAILABLE);
    }

    boolean started = jobRunner.submit("신규 종목 수집", collector::collectNewlyListedDaily);
    if (!started) {
      throw jobBusy();
    }

    return ResponseEntity.ok(UpdateResponse.of("신규 종목 수집이 백그라운드에서 시작되었습니다."));
  }

  private MarketDataException jobBusy() {
    log.warn("관리자 전체 갱신이 이미 돌고 하나가 기다리는 중이라 받지 않음");
    return new MarketDataException(MarketDataResponse.ADMIN_JOB_BUSY);
  }

  @Operation(summary = "분할 종목 탐색 결과",
    description = "진행 여부와 마지막 탐색 결과를 돌려줍니다.")
  @GetMapping("/candles/unadjusted")
  public ResponseEntity<UnadjustedResponse> findUnadjusted() {
    return ResponseEntity.ok(lastScan(SymbolScanKind.SPLITS));
  }

  @Operation(summary = "분할 종목 탐색 시작",
    description = "백그라운드로 시작하고 결과는 GET 으로 봅니다.")
  @PostMapping("/candles/unadjusted/scan")
  public ResponseEntity<UnadjustedResponse> scanUnadjusted(
    @RequestParam(defaultValue = "1970-01-01") LocalDate from) {

    boolean started = scanService.start(SymbolScanKind.SPLITS, from);
    log.info("분할 종목 탐색 요청: from={}, started={}", from, started);

    return ResponseEntity.accepted().body(UnadjustedResponse.builder()
      .running(true)
      .from(from)
      .build());
  }

  @Operation(summary = "일봉이 오래 빈 종목 결과",
    description = "진행 여부와 마지막 탐색 결과를 돌려줍니다.")
  @GetMapping("/candles/gaps")
  public ResponseEntity<UnadjustedResponse> findCandleGaps() {
    return ResponseEntity.ok(lastScan(SymbolScanKind.GAPS));
  }

  // 진행 여부와 마지막 탐색 결과(탐색한 적이 없으면 진행 여부만)
  private UnadjustedResponse lastScan(SymbolScanKind kind) {
    SymbolScanResult last = scanService.getLast(kind);
    UnadjustedResponse.UnadjustedResponseBuilder body = UnadjustedResponse.builder().running(scanService.isRunning(kind));
    if (last != null) {
      body.from(last.getFrom())
        .count(last.getCount())
        .symbols(last.getSymbols())
        .finishedAt(last.getFinishedAt() != null ? last.getFinishedAt().toString() : null)
        .tookMillis(last.getTookMillis())
        .error(last.getError());
    }
    return body.build();
  }

  @Operation(summary = "일봉이 오래 빈 종목 탐색 시작",
    description = "시작일을 비우면 최근 2년을 봅니다. 결과는 GET 으로 봅니다.")
  @PostMapping("/candles/gaps/scan")
  public ResponseEntity<UnadjustedResponse> scanCandleGaps(@RequestParam(required = false) LocalDate from) {
    boolean started = scanService.start(SymbolScanKind.GAPS, from);
    log.info("빈 구간 종목 탐색 요청: from={}, started={}", from, started);

    return ResponseEntity.accepted().body(UnadjustedResponse.builder().running(true).from(from).build());
  }

  @Operation(summary = "고른 종목 일봉 다시 받기",
    description = "시작일을 비우면 전 기간을 받습니다. 상장폐지 종목은 뺍니다.")
  @PostMapping("/candles/refresh")
  public ResponseEntity<RefreshResponse> refreshCandles(@Valid @RequestBody RefreshRequest request) {
    CandleRefreshResult result = candleRefreshService.refresh(request.getSymbols(), request.getFrom());
    return ResponseEntity.ok(RefreshResponse.builder()
      .requested(result.requested())
      .published(result.published())
      .notFound(result.notFound())
      .from(result.from())
      .to(result.to())
      .build());
  }

  @Operation(summary = "전 종목 전 기간 일봉 다시 받기",
    description = "종목을 조금씩 나눠 받습니다. 앞의 요청이 끝나고 정해진 간격이 지나야 다시 받습니다.")
  @PostMapping("/candles/refresh-all")
  public ResponseEntity<RefreshAllResponse> refreshAllCandles() {
    return ResponseEntity.ok(RefreshAllResponse.of(candleRefreshService.refreshAll()));
  }

  @Operation(summary = "마지막 전체 다시 받기 조회",
    description = "한 번도 안 했으면 빈 값입니다.")
  @GetMapping("/candles/refresh-all")
  public ResponseEntity<RefreshAllResponse> lastRefreshAll() {
    return ResponseEntity.ok(candleRefreshService.lastRefreshAll()
      .map(RefreshAllResponse::of)
      .orElseGet(RefreshAllResponse::new));
  }

  @Operation(summary = "환율 수집 상태",
    description = "환율이 빈 날과 진행 중이거나 마지막인 수집을 돌려줍니다.")
  @GetMapping("/fx/collect")
  public ResponseEntity<FxCollectResponse> fxCollectStatus() {
    return ResponseEntity.ok(FxCollectResponse.of(fxCollectionService.status()));
  }

  @Operation(summary = "환율 수집 시작",
    description = "missing 은 빠진 날만, all 은 전체를 다시 받습니다. 진행은 GET 으로 봅니다.")
  @PostMapping("/fx/collect")
  public ResponseEntity<FxCollectResponse> startFxCollect(@RequestParam(defaultValue = "missing") String mode) {
    FxCollectMode parsed = switch (mode.toLowerCase(Locale.ROOT)) {
      case "missing" -> FxCollectMode.MISSING;
      case "all" -> FxCollectMode.ALL;
      default -> null;
    };
    if (parsed == null) {
      throw new MarketDataException(MarketDataResponse.INVALID_FX_COLLECT_MODE);
    }

    boolean started = fxCollectionService.start(parsed);
    log.info("환율 수집 요청: mode={}, started={}", parsed, started);

    if (!started) {
      throw new MarketDataException(MarketDataResponse.FX_COLLECT_IN_PROGRESS);
    }
    return ResponseEntity.accepted().body(FxCollectResponse.of(fxCollectionService.status()));
  }
}
