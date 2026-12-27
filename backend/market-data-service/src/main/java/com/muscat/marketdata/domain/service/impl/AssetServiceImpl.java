package com.muscat.marketdata.domain.service.impl;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.datasource.common.MarketCapUpdater;
import com.muscat.marketdata.datasource.common.MarketDataProvider.AssetInfoSource;
import com.muscat.marketdata.domain.dto.AssetSummaryDto;
import com.muscat.marketdata.domain.dto.admin.AssetListStatus;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.service.AssetService;
import com.muscat.marketdata.domain.service.CandleUpdateService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
public class AssetServiceImpl implements AssetService {

  // 종목 추가 때 비운 수집 기간의 길이
  private static final int DEFAULT_COLLECT_DAYS = 365;

  private final AssetRepository assetRepository;
  private final CandleUpdateService candleUpdateService;
  private final AssetEventPort assetEventPort;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  // 켜진 공급원의 구현 하나만 주입됨(marketdata.provider)
  @Autowired(required = false)
  private AssetInfoSource assetInfoSource;   // 단일 종목 상세 (preview/등록)

  @Autowired(required = false)
  private MarketCapUpdater marketCapUpdater;   // 시가총액 갱신

  public AssetServiceImpl(
    AssetRepository assetRepository,
    CandleUpdateService candleUpdateService,
    AssetEventPort assetEventPort,
    TransactionTemplate transactionTemplate,
    Clock clock) {
    this.assetRepository = assetRepository;
    this.candleUpdateService = candleUpdateService;
    this.assetEventPort = assetEventPort;
    this.transactionTemplate = transactionTemplate;
    this.clock = clock;
  }

  // 공급원 호출뿐이라 트랜잭션 없음
  @Override
  public Optional<Asset> previewSymbol(String symbol) {
    log.debug("심볼 미리보기 요청: symbol={}", symbol);

    if (assetInfoSource == null) {
      log.warn("AssetInfoSource가 활성화되지 않음");
      return Optional.empty();
    }

    Asset asset = assetInfoSource.getAsset(symbol.toUpperCase());
    if (asset != null) {
      log.debug("심볼 미리보기 성공: symbol={}, name={}", symbol, asset.getName());
    } else {
      log.warn("심볼 미리보기 실패: symbol={}", symbol);
    }

    return Optional.ofNullable(asset);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Asset> searchSymbols(String keyword) {
    log.debug("심볼 검색 요청: keyword={}", keyword);

    List<Asset> results = assetRepository.searchByKeyword(keyword, 20);

    log.debug("심볼 검색 성공: keyword={}, count={}", keyword, results.size());
    return results;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Asset> searchListedSymbols(String keyword, int limit) {
    return assetRepository.searchListedByKeyword(keyword.trim(), limit);
  }

  // 빈 정보는 트랜잭션 밖에서 받고 저장 · 발행만 트랜잭션 안
  @Override
  public Asset createAsset(String symbol, String name, String country,
                           String currency, String assetType,
                           boolean collectData, LocalDate fromDate,
                           LocalDate toDate, boolean includeDividends) {
    log.info("종목 추가 요청: symbol={}, collectData={}", symbol, collectData);

    String finalSymbol = symbol.toUpperCase();

    if (assetRepository.findById(finalSymbol).isPresent()) {
      throw new MarketDataException(MarketDataResponse.ASSET_ALREADY_EXISTS);
    }

    // 정보가 부족하면 SymbolSource에서 조회
    if (name == null || country == null || currency == null || assetType == null) {
      if (assetInfoSource == null) {
        throw new MarketDataException(MarketDataResponse.DATA_SOURCE_UNAVAILABLE);
      }

      Asset fetched = assetInfoSource.getAsset(finalSymbol);
      if (fetched == null) {
        throw new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND);
      }

      name = name != null ? name : fetched.getName();
      country = country != null ? country : fetched.getCountry();
      currency = currency != null ? currency : fetched.getCurrency();
      assetType = assetType != null ? assetType : fetched.getAssetType();
    }

    LocalDate collectTo = toDate != null ? toDate : LocalDate.now(clock);
    LocalDate collectFrom = fromDate != null ? fromDate : collectTo.minusDays(DEFAULT_COLLECT_DAYS);

    Asset asset = Asset.builder()
      .symbol(finalSymbol)
      .name(name)
      .country(country)
      .currency(currency)
      .assetType(assetType)
      .build();

    return transactionTemplate.execute(status -> {
      // 공급원을 부르는 사이 같은 종목이 들어왔는지 다시 확인
      if (assetRepository.findById(finalSymbol).isPresent()) {
        throw new MarketDataException(MarketDataResponse.ASSET_ALREADY_EXISTS);
      }
      Asset saved = assetRepository.save(asset);
      log.info("종목 추가 성공: symbol={}", finalSymbol);

      // Kafka 이벤트 발행 (비동기 데이터 수집)
      assetEventPort.publishAssetCreated(
        saved, collectData, collectFrom, collectTo, includeDividends);
      return saved;
    });
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Asset> getAsset(String symbol) {
    log.debug("종목 조회 요청: symbol={}", symbol);

    Optional<Asset> asset = assetRepository.findById(symbol.toUpperCase());
    if (asset.isPresent()) {
      log.debug("종목 조회 성공: symbol={}", symbol);
    } else {
      log.warn("종목 조회 실패: symbol={} (존재하지 않음)", symbol);
    }

    return asset;
  }

  @Override
  @Transactional(readOnly = true)
  public List<String> getActiveSymbols() {
    log.debug("활성 티커 조회 요청");

    List<String> symbols = assetRepository.findActiveSymbols();
    log.debug("활성 티커 조회 성공: count={}", symbols.size());

    return symbols;
  }

  @Override
  @Transactional(readOnly = true)
  public Page<AssetSummaryDto> getAllAssetSummaries(Pageable pageable, AssetListStatus status) {
    log.debug("전체 종목 요약 정보 조회 요청 (페이지: {}, 크기: {})",
      pageable.getPageNumber(), pageable.getPageSize());

    // 최신가/최신날짜가 asset에 비정규화되어 있어 candle 조회 없이 DB에서 직접 정렬+페이징
    // (candle 2967만 행을 매 요청마다 조회하던 병목 제거)
    Pageable dbPageable = remapSort(pageable);
    Page<Asset> page = assetRepository.findSorted(dbPageable, status);

    List<AssetSummaryDto> content = page.getContent().stream()
      .map(AssetSummaryDto::from)
      .collect(Collectors.toList());

    log.debug("종목 요약 조회 완료: status={}, page={}, totalElements={}",
      status, pageable.getPageNumber(), page.getTotalElements());
    return new PageImpl<>(content, pageable, page.getTotalElements());
  }

  // 요청의 정렬 필드 → 엔티티 필드(currentPrice → latestClose, latestDataDate → latestDate, NULL 순서는 저장소 몫)
  private Pageable remapSort(Pageable pageable) {
    Sort sort = pageable.getSort();
    if (sort.isUnsorted()) {
      return pageable;
    }
    Sort mapped = Sort.by(sort.stream()
      .map(order -> {
        String prop = switch (order.getProperty()) {
          case "currentPrice" -> "latestClose";
          case "latestDataDate" -> "latestDate";
          default -> order.getProperty();
        };
        return new Sort.Order(order.getDirection(), prop);
      })
      .collect(Collectors.toList()));
    return org.springframework.data.domain.PageRequest.of(
      pageable.getPageNumber(), pageable.getPageSize(), mapped);
  }

  // 최근 365일 일봉을 수집과 같은 경로로 저장(분할이나 빈 구간이 보이면 전 기간 재수집 요청까지)
  @Override
  @CacheEvict(cacheNames = "dividendYieldOrder", allEntries = true)
  public void updateAssetPrice(String symbol) {
    log.info("종목 가격 업데이트 요청: symbol={}", symbol);

    String upperSymbol = symbol.toUpperCase();

    if (!assetRepository.existsById(upperSymbol)) {
      throw new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND);
    }

    LocalDate to = LocalDate.now(clock);
    CandleSave result = candleUpdateService.saveCandles(upperSymbol, to.minusDays(DEFAULT_COLLECT_DAYS), to);
    switch (result.outcome()) {
      case SAVED -> log.info("종목 가격 업데이트 완료: symbol={}, 받은 캔들={}", upperSymbol, result.count());
      case RESYNC_REQUESTED -> log.info("종목 가격 업데이트를 전 기간 재수집으로 넘김: symbol={}", upperSymbol);
      case EMPTY -> throw new MarketDataException(MarketDataResponse.PRICE_DATA_NOT_FOUND);
      case SOURCE_FAILED -> throw new MarketDataException(MarketDataResponse.DATA_SOURCE_FAILED);
      case STORE_FAILED -> throw new MarketDataException(MarketDataResponse.PRICE_SAVE_FAILED);
    }
  }

  // 공급원이 받아 온 뒤 저장(공급원 호출 동안 트랜잭션 없음)
  @Override
  public void updateAssetMarketCap(String symbol) {
    log.info("종목 시가총액 업데이트 요청: symbol={}", symbol);

    String upperSymbol = symbol.toUpperCase();

    if (!assetRepository.existsById(upperSymbol)) {
      throw new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND);
    }

    if (marketCapUpdater == null) {
      log.warn("시가총액 소스가 활성화되지 않음");
      throw new MarketDataException(MarketDataResponse.DATA_SOURCE_UNAVAILABLE);
    }

    boolean ok = marketCapUpdater.updateOne(upperSymbol);
    if (!ok) {
      throw new MarketDataException(MarketDataResponse.MARKET_CAP_UNAVAILABLE);
    }
  }

  // 공급원이 받아 온 뒤 종목마다 따로 저장(공급원 호출 동안 트랜잭션 없음)
  @Override
  public int updateAllMarketCaps() {
    log.info("전체 종목 시가총액 일괄 업데이트 요청");

    if (marketCapUpdater == null) {
      throw new MarketDataException(MarketDataResponse.DATA_SOURCE_UNAVAILABLE);
    }
    return marketCapUpdater.updateAll(assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE));
  }

  @Override
  @Transactional
  public Asset updateAssetName(String symbol, String name) {
    log.info("종목 이름 수정 요청: symbol={}, name={}", symbol, name);

    if (name == null || name.isBlank()) {
      throw new MarketDataException(MarketDataResponse.ASSET_NAME_REQUIRED);
    }

    String upperSymbol = symbol.toUpperCase();
    Asset asset = assetRepository.findById(upperSymbol)
      .orElseThrow(() -> new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND));

    asset.rename(name.trim());
    Asset saved = assetRepository.save(asset);

    log.info("종목 이름 수정 성공: symbol={}, name={}", upperSymbol, saved.getName());
    return saved;
  }

  @Override
  @Transactional
  @CacheEvict(cacheNames = "dividendYieldOrder", allEntries = true)
  public void deleteAsset(String symbol) {
    log.info("종목 삭제 요청 (soft delete): symbol={}", symbol);

    String upperSymbol = symbol.toUpperCase();

    Asset asset = assetRepository.findById(upperSymbol)
      .orElseThrow(() -> new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND));

    // Soft delete: 비활성 + 오늘 폐지일 + 관리자 삭제 사유
    asset.deleteByAdmin(LocalDate.now(clock));
    assetRepository.save(asset);

    log.info("종목 삭제 성공 (soft delete): symbol={}, delistedDate={}",
      upperSymbol, asset.getDelistedDate());
  }

  @Override
  @Transactional
  @CacheEvict(cacheNames = "dividendYieldOrder", allEntries = true)
  public void restoreAsset(String symbol) {
    String upperSymbol = symbol.toUpperCase();

    Asset asset = assetRepository.findById(upperSymbol)
      .orElseThrow(() -> new MarketDataException(MarketDataResponse.SYMBOL_NOT_FOUND));

    asset.restoreByAdmin();
    assetRepository.save(asset);

    log.info("종목 복구: symbol={}", upperSymbol);
  }

  @Override
  @Transactional
  @CacheEvict(cacheNames = "dividendYieldOrder", allEntries = true)
  public int deleteAssets(List<String> symbols) {
    if (symbols == null || symbols.isEmpty()) {
      return 0;
    }
    log.info("종목 일괄 삭제 요청 (soft delete): {}개", symbols.size());

    List<String> upper = symbols.stream()
      .filter(s -> s != null && !s.isBlank())
      .map(String::toUpperCase)
      .distinct()
      .collect(Collectors.toList());

    List<Asset> assets = assetRepository.findAllById(upper);
    LocalDate now = LocalDate.now(clock);
    for (Asset asset : assets) {
      asset.deleteByAdmin(now);
    }
    assetRepository.saveAll(assets);

    log.info("종목 일괄 삭제 완료 (soft delete): 요청 {}개, 처리 {}개", upper.size(), assets.size());
    return assets.size();
  }

  @Override
  @Transactional
  @CacheEvict(cacheNames = "dividendYieldOrder", allEntries = true)
  public int restoreAssets(List<String> symbols) {
    if (symbols == null || symbols.isEmpty()) {
      return 0;
    }
    log.info("종목 일괄 복구 요청: {}개", symbols.size());

    List<String> upper = symbols.stream()
      .filter(s -> s != null && !s.isBlank())
      .map(String::toUpperCase)
      .distinct()
      .collect(Collectors.toList());

    List<Asset> assets = assetRepository.findAllById(upper);

    assets.forEach(Asset::restoreByAdmin);
    assetRepository.saveAll(assets);

    log.info("종목 일괄 복구 완료: 요청 {}개, 처리 {}개", upper.size(), assets.size());
    return assets.size();
  }

}
