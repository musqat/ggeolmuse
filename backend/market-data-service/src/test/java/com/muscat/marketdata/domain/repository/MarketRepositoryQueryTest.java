package com.muscat.marketdata.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.domain.dto.admin.AssetListStatus;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.model.DividendPayment;
import com.muscat.marketdata.domain.model.DividendYieldRule;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.service.support.DividendYieldOrder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

// QueryDSL 로 조립한 조회(실제 쿼리를 H2 에 보내 정렬 · 필터 · 페이지 확인)
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("종목 · 캔들 · 배당 · 환율 조회")
class MarketRepositoryQueryTest {

  private static final LocalDate D1 = LocalDate.of(2024, 3, 1);
  private static final LocalDate D2 = LocalDate.of(2024, 3, 4);
  private static final LocalDate D3 = LocalDate.of(2024, 3, 5);

  @Autowired
  private AssetRepository assetRepository;

  @Autowired
  private CandleRepository candleRepository;

  @Autowired
  private DividendRepository dividendRepository;

  @Autowired
  private FxRateRepository fxRateRepository;

  @MockitoBean
  private AssetEventPort assetEventPort;

  @AfterEach
  void tearDown() {
    candleRepository.deleteAll();
    dividendRepository.deleteAll();
    fxRateRepository.deleteAll();
    assetRepository.deleteAll();
  }

  private void asset(String symbol, String name, String type, Long marketCap, boolean active) {
    Asset asset = Asset.builder().symbol(symbol).name(name).country("US").currency("USD").assetType(type)
      .marketCap(marketCap).build();
    ReflectionTestUtils.setField(asset, "active", active);
    assetRepository.save(asset);
  }

  private void yieldAsset(String symbol, String type, String latestClose, boolean active) {
    Asset asset = Asset.builder().symbol(symbol).name(symbol).country("US").currency("USD").assetType(type)
      .latestClose(latestClose == null ? null : new BigDecimal(latestClose)).build();
    ReflectionTestUtils.setField(asset, "active", active);
    assetRepository.save(asset);
  }

  private void candle(String symbol, LocalDate date, String dividend) {
    candleRepository.save(Candle.builder().symbol(symbol).date(date).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN).adjustedClose(BigDecimal.TEN)
      .volume(1L).dividendAmount(new BigDecimal(dividend)).splitCoefficient(BigDecimal.ONE).build());
  }

  private void dividend(String symbol, LocalDate exDate, String amount) {
    dividendRepository.save(Dividend.builder().symbol(symbol).exDate(exDate).amount(new BigDecimal(amount)).currency("USD").build());
  }

  @Nested
  @DisplayName("종목")
  class AssetQueries {

    // 시총 AAPL 3조 · MSFT 2.8조 · SPY(ETF) 5천억 · NOCAP 없음, GONE 은 폐지
    private void assets() {
      asset("MSFT", "Microsoft Corp", "EQUITY", 2_800_000_000_000L, true);
      asset("AAPL", "Apple Inc", "EQUITY", 3_000_000_000_000L, true);
      asset("SPY", "SPDR S&P 500 ETF", "ETF", 500_000_000_000L, true);
      asset("NOCAP", "No Cap Inc", "EQUITY", null, true);
      Asset gone = Asset.builder().symbol("GONE").name("Gone Apple Corp").country("US").currency("USD").assetType("EQUITY")
        .marketCap(1L).build();
      gone.delist(LocalDate.of(2026, 1, 2));
      assetRepository.save(gone);
    }

    @Test
    @DisplayName("캔들 있는 종목 수는 종목 테이블의 최신 캔들 날짜가 채워진 종목을 세고 지수는 뺀다")
    void countWithCandles() {
      latestAsset("AAPL", D2);
      latestAsset("MSFT", D1);
      assetRepository.save(Asset.builder().symbol("^GSPC").name("S&P 500").country("US").currency("USD")
        .assetType(Asset.INDEX_TYPE).latestDate(D2).build());
      asset("OLD", "Old Corp", "EQUITY", 1L, false);
      asset("NVDA", "Nvidia", "EQUITY", 1L, true);
      candle("AAPL", D1, "0");
      candle("AAPL", D2, "0");
      candle("MSFT", D1, "0");
      candle("OLD", D1, "0");

      assertThat(assetRepository.countWithCandles()).isEqualTo(2);
    }

    // 캔들을 저장할 때처럼 최신 캔들 날짜를 채운 종목
    private void latestAsset(String symbol, LocalDate latestDate) {
      assetRepository.save(Asset.builder().symbol(symbol).name(symbol).country("US").currency("USD")
        .assetType("EQUITY").latestDate(latestDate).build());
    }

    @Test
    @DisplayName("활성 종목 코드만 이름순으로 준다")
    void activeSymbols() {
      assets();

      assertThat(assetRepository.findActiveSymbols()).containsExactly("AAPL", "MSFT", "NOCAP", "SPY");
    }

    @Test
    @DisplayName("키워드는 대소문자 없이 종목 코드나 이름에서 찾고 개수를 자른다")
    void searchByKeyword() {
      assets();

      assertThat(assetRepository.searchByKeyword("apple", 10)).extracting(Asset::getSymbol).containsExactly("AAPL", "GONE");
      assertThat(assetRepository.searchByKeyword("p", 2)).hasSize(2);
    }

    @Test
    @DisplayName("공개 이름 검색은 상장 종목만, 같은 코드 → 코드 앞부분 → 코드순으로 개수 상한까지")
    void searchListedByKeyword() {
      assets();

      assertThat(assetRepository.searchListedByKeyword("apple", 10)).extracting(Asset::getSymbol).containsExactly("AAPL");
      assertThat(assetRepository.searchListedByKeyword("s", 10)).extracting(Asset::getSymbol).containsExactly("SPY", "MSFT");
      assertThat(assetRepository.searchListedByKeyword("spy", 10)).extracting(Asset::getSymbol).containsExactly("SPY");
      assertThat(assetRepository.searchListedByKeyword("p", 1)).hasSize(1);
    }

    @Test
    @DisplayName("공개 이름 검색은 지수 제외, 관리자 검색은 지수까지")
    void listedSearchSkipsIndex() {
      assets();
      assetRepository.save(Asset.builder().symbol("^GSPC").name("S&P 500").country("US").currency("USD")
        .assetType(Asset.INDEX_TYPE).build());

      assertThat(assetRepository.searchListedByKeyword("s&p 500", 10)).extracting(Asset::getSymbol).containsExactly("SPY");
      assertThat(assetRepository.searchByKeyword("s&p 500", 10)).extracting(Asset::getSymbol)
        .containsExactly("SPY", "^GSPC");
    }

    @Test
    @DisplayName("검색어의 % · _ 는 글자 그대로 찾음")
    void likeWildcardsAsText() {
      assets();
      asset("PCT", "100% Income Fund", "ETF", 1L, true);
      asset("UND", "Under_Score Inc", "EQUITY", 1L, true);

      assertThat(assetRepository.searchListedByKeyword("%", 10)).extracting(Asset::getSymbol).containsExactly("PCT");
      assertThat(assetRepository.searchListedByKeyword("0%", 10)).extracting(Asset::getSymbol).containsExactly("PCT");
      assertThat(assetRepository.searchListedByKeyword("r_s", 10)).extracting(Asset::getSymbol).containsExactly("UND");
      assertThat(assetRepository.searchByKeyword("_", 10)).extracting(Asset::getSymbol).containsExactly("UND");
    }

    @Test
    @DisplayName("관리자 검색도 같은 코드 → 코드 앞부분 → 코드순, 폐지 종목까지")
    void searchByKeywordOrder() {
      assets();
      asset("ASPY", "Aspy Corp", "EQUITY", 1L, false);
      asset("SPYG", "Spy Growth", "ETF", 1L, true);

      assertThat(assetRepository.searchByKeyword("spy", 10)).extracting(Asset::getSymbol)
        .containsExactly("SPY", "SPYG", "ASPY");
    }

    @Test
    @DisplayName("시가총액 비우기는 그 종목의 시가총액 칸만 비우고, 없는 종목이면 0")
    void clearsMarketCap() {
      asset("DGP", "Deutsche Bank AG London", "ETF", 190L, true);
      asset("DB", "Deutsche Bank AG", "EQUITY", 60L, true);

      assertThat(assetRepository.clearMarketCap("DGP")).isEqualTo(1);
      assertThat(assetRepository.clearMarketCap("NONE")).isZero();

      assertThat(assetRepository.findAll()).extracting(Asset::getSymbol, Asset::getName, Asset::getMarketCap)
        .containsExactlyInAnyOrder(tuple("DGP", "Deutsche Bank AG London", null), tuple("DB", "Deutsche Bank AG", 60L));
    }

    @Test
    @DisplayName("시총 정렬은 활성 종목만, 시총 없는 종목은 오름 · 내림 모두 맨 뒤다")
    void sortedByMarketCap() {
      assets();

      Page<Asset> desc = assetRepository.findActiveSortedByMarketCap(PageRequest.of(0, 10), false, null);
      Page<Asset> asc = assetRepository.findActiveSortedByMarketCap(PageRequest.of(0, 10), true, "ALL");

      assertThat(desc.getContent()).extracting(Asset::getSymbol).containsExactly("AAPL", "MSFT", "SPY", "NOCAP");
      assertThat(asc.getContent()).extracting(Asset::getSymbol).containsExactly("SPY", "MSFT", "AAPL", "NOCAP");
      assertThat(desc.getTotalElements()).isEqualTo(4);
    }

    @Test
    @DisplayName("자산 유형은 대소문자 없이 거르고, 페이지는 전체 건수와 함께 자른다")
    void filterAndPage() {
      assets();

      Page<Asset> etf = assetRepository.findActiveSortedByMarketCap(PageRequest.of(0, 10), false, "etf");
      Page<Asset> second = assetRepository.findActiveSortedByMarketCap(PageRequest.of(1, 2), false, null);

      assertThat(etf.getContent()).extracting(Asset::getSymbol).containsExactly("SPY");
      assertThat(second.getContent()).extracting(Asset::getSymbol).containsExactly("SPY", "NOCAP");
      assertThat(second.getTotalElements()).isEqualTo(4);
    }

    @Test
    @DisplayName("배당수익률 정렬은 특별 배당을 뺀 1년 치 배당 합 ÷ 최신 종가 순이고, 못 구하거나 상한을 넘는 종목은 뒤에 종목 코드순이며, 비활성은 빼고 유형으로 거른다")
    void sortedByDividendYield() {
      LocalDate today = LocalDate.now();
      yieldAsset("AAPL", "EQUITY", "200", true);
      yieldAsset("MSFT", "EQUITY", "400", true);
      yieldAsset("KO", "EQUITY", "60", true);
      yieldAsset("NOCLOSE", "EQUITY", null, true);
      yieldAsset("OLD", "EQUITY", "100", true);
      yieldAsset("SPY", "ETF", "500", true);
      yieldAsset("GONE", "EQUITY", "10", false);
      yieldAsset("SPECIAL", "EQUITY", "10", true);
      yieldAsset("OUTLIER", "ETF", "10", true);
      yieldAsset("QUARTER", "EQUITY", "90", true);
      for (int m = 2; m <= 8; m += 2) {
        dividend("AAPL", today.minusMonths(m), "1.0");
      }
      dividend("MSFT", today.minusMonths(3), "3.0");
      dividend("KO", today.minusMonths(1), "1.5");
      dividend("NOCLOSE", today.minusMonths(1), "9.0");
      dividend("OLD", today.minusYears(2), "5.0");
      dividend("GONE", today.minusMonths(1), "5.0");
      // 한 번에 종가의 50% 는 특별 배당이라 빠지고 0.3(3%)만 남음
      dividend("SPECIAL", today.minusMonths(5), "5.0");
      dividend("SPECIAL", today.minusMonths(1), "0.3");
      // 한 번에 15% 씩 네 번이라 남지만 합 60% 가 상한 50% 를 넘음
      for (int m = 1; m <= 10; m += 3) {
        dividend("OUTLIER", today.minusMonths(m), "1.5");
      }
      // 분기 배당인데 1년 안에 배당락일이 다섯 번이라 네 번 치만(2%)
      for (int days = 1; days <= 361; days += 90) {
        dividend("QUARTER", today.minusDays(days), "0.5");
      }
      DividendYieldRule rule = new DividendYieldRule(today, new BigDecimal("0.20"), new BigDecimal("0.50"));

      DividendYieldOrder order = new DividendYieldOrder(assetRepository, dividendRepository);
      List<String> desc = order.symbols("ALL", false, rule);
      List<String> asc = order.symbols(null, true, rule);
      List<String> etf = order.symbols("etf", false, rule);

      assertThat(desc).containsExactly("SPECIAL", "KO", "QUARTER", "AAPL", "MSFT", "NOCLOSE", "OLD", "OUTLIER", "SPY");
      assertThat(asc).containsExactly("MSFT", "AAPL", "QUARTER", "KO", "SPECIAL", "NOCLOSE", "OLD", "OUTLIER", "SPY");
      assertThat(etf).containsExactly("OUTLIER", "SPY");
      assertThat(dividendRepository.findRegularPayments(List.of("AAPL", "SPECIAL", "SPY"), rule.from(), rule.specialRatio()))
        .extracting(DividendPayment::symbol, DividendPayment::exDate)
        .containsExactly(tuple("AAPL", today.minusMonths(8)), tuple("AAPL", today.minusMonths(6)),
          tuple("AAPL", today.minusMonths(4)), tuple("AAPL", today.minusMonths(2)), tuple("SPECIAL", today.minusMonths(1)));
      assertThat(dividendRepository.findListedRegularPayments(rule.from(), rule.specialRatio()))
        .extracting(DividendPayment::symbol).contains("KO", "OLD").doesNotContain("GONE", "NOCLOSE");
    }

    @Test
    @DisplayName("지수는 공개 티커 목록 · 시총 정렬 · 배당수익률 정렬에서 빠지고 관리자 요약 · 검색에는 남는다")
    void indexHiddenFromPublicLists() {
      assets();
      asset("^GSPC", "S&P 500", Asset.INDEX_TYPE, null, true);
      DividendYieldRule rule = new DividendYieldRule(LocalDate.now(), new BigDecimal("0.20"), new BigDecimal("0.50"));

      Page<Asset> byCap = assetRepository.findActiveSortedByMarketCap(PageRequest.of(0, 10), false, null);
      Page<Asset> indexType = assetRepository.findActiveSortedByMarketCap(PageRequest.of(0, 10), false, "index");

      assertThat(assetRepository.findActiveSymbols()).containsExactly("AAPL", "MSFT", "NOCAP", "SPY");
      assertThat(byCap.getContent()).extracting(Asset::getSymbol).containsExactly("AAPL", "MSFT", "SPY", "NOCAP");
      assertThat(byCap.getTotalElements()).isEqualTo(4);
      assertThat(indexType.getTotalElements()).isZero();
      assertThat(new DividendYieldOrder(assetRepository, dividendRepository).symbols("ALL", false, rule))
        .containsExactlyInAnyOrder("AAPL", "MSFT", "NOCAP", "SPY");
      assertThat(assetRepository.findSorted(PageRequest.of(0, 10, Sort.by("symbol")), AssetListStatus.LISTED).getContent())
        .extracting(Asset::getSymbol).contains("^GSPC");
      assertThat(assetRepository.searchByKeyword("gspc", 10)).extracting(Asset::getSymbol).containsExactly("^GSPC");
    }

    @Test
    @DisplayName("시총을 받을 종목 · 종목 수는 지수를 뺀다")
    void marketCapTargetsSkipIndex() {
      assets();
      asset("^GSPC", "S&P 500", Asset.INDEX_TYPE, null, true);

      assertThat(assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE)).extracting(Asset::getSymbol)
        .containsExactlyInAnyOrder("AAPL", "MSFT", "SPY", "NOCAP");
      assertThat(assetRepository.countByAssetTypeNot(Asset.INDEX_TYPE)).isEqualTo(5);
    }

    @Test
    @DisplayName("요약 정렬은 허용한 기준만 쓰고 모르는 기준은 무시하며, 목록 탭(상장 · 상장폐지 · 제외)으로 거른다")
    void findSorted() {
      assets();
      Asset warrant = Asset.builder().symbol("EVOXW").name("Evolution Global Acquisition Corp - Warrants").country("US").currency("USD")
        .assetType("EQUITY").build();
      warrant.deactivate(InactiveReason.NAME_RULE);
      assetRepository.save(warrant);

      Page<Asset> byCap = assetRepository.findSorted(PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "marketCap")), AssetListStatus.LISTED);
      Page<Asset> unknownSort = assetRepository.findSorted(PageRequest.of(0, 10, Sort.by("password")), AssetListStatus.LISTED);
      Page<Asset> delisted = assetRepository.findSorted(PageRequest.of(0, 10, Sort.by("name")), AssetListStatus.DELISTED);
      Page<Asset> excluded = assetRepository.findSorted(PageRequest.of(0, 10, Sort.by("name")), AssetListStatus.EXCLUDED);

      assertThat(byCap.getContent()).extracting(Asset::getSymbol).containsExactly("AAPL", "MSFT", "SPY", "NOCAP");
      assertThat(unknownSort.getContent()).extracting(Asset::getSymbol).containsExactly("AAPL", "MSFT", "NOCAP", "SPY");
      assertThat(delisted.getContent()).extracting(Asset::getSymbol).containsExactly("GONE");
      assertThat(delisted.getTotalElements()).isEqualTo(1);
      assertThat(excluded.getContent()).extracting(Asset::getSymbol).containsExactly("EVOXW");
      assertThat(excluded.getTotalElements()).isEqualTo(1);
    }
  }

  @Nested
  @DisplayName("캔들")
  class CandleQueries {

    @Test
    @DisplayName("최신 캔들 · 어떤 날 이전의 최신 캔들")
    void latestAndRecent() {
      candle("AAPL", D1, "0");
      candle("AAPL", D2, "0");
      candle("AAPL", D3, "0");
      candle("MSFT", D1, "0");

      assertThat(candleRepository.findLatestBySymbol("AAPL")).hasValueSatisfying(c -> assertThat(c.getDate()).isEqualTo(D3));
      assertThat(candleRepository.findLatestBySymbol("NONE")).isEmpty();
      assertThat(candleRepository.findLatestBySymbolBeforeDate("AAPL", D3)).hasValueSatisfying(c -> assertThat(c.getDate()).isEqualTo(D2));
      assertThat(candleRepository.findLatestBySymbolBeforeDate("AAPL", D1)).isEmpty();
    }
  }

  @Nested
  @DisplayName("배당 · 환율")
  class DividendAndFxQueries {

    @Test
    @DisplayName("여러 종목 배당은 종목순 · 최신 배당락일 먼저")
    void dividends() {
      dividend("AAPL", D1, "0.24");
      dividend("AAPL", D3, "0.25");
      dividend("KO", D2, "0.48");

      assertThat(dividendRepository.findBySymbolsAndDateRange(List.of("AAPL", "KO"), D1, D3))
        .extracting(Dividend::getSymbol, Dividend::getExDate)
        .containsExactly(tuple("AAPL", D3), tuple("AAPL", D1), tuple("KO", D2));
    }

    @Test
    @DisplayName("기간이 비면 그쪽 경계 없이 찾고, 둘 다 비면 그 종목 배당 전체를 준다")
    void dividendsWithoutRange() {
      dividend("AAPL", D1, "0.24");
      dividend("AAPL", D3, "0.25");

      assertThat(dividendRepository.findBySymbolsAndDateRange(List.of("AAPL"), null, null))
        .extracting(Dividend::getExDate).containsExactly(D3, D1);
      assertThat(dividendRepository.findBySymbolsAndDateRange(List.of("AAPL"), D2, null))
        .extracting(Dividend::getExDate).containsExactly(D3);
      assertThat(dividendRepository.findBySymbolsAndDateRange(List.of("AAPL"), null, D2))
        .extracting(Dividend::getExDate).containsExactly(D1);
    }

    @Test
    @DisplayName("최신 환율은 날짜가 가장 늦은 값, 없으면 비운다")
    void latestFx() {
      assertThat(fxRateRepository.findLatestRate()).isEmpty();

      fxRateRepository.save(FxRate.builder().date(D1).rate(new BigDecimal("1320")).build());
      fxRateRepository.save(FxRate.builder().date(D3).rate(new BigDecimal("1335")).build());

      assertThat(fxRateRepository.findLatestRate()).hasValueSatisfying(r -> assertThat(r.getRate()).isEqualByComparingTo("1335"));
    }
  }
}
