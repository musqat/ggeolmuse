package com.muscat.marketdata.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.model.DividendPayment;
import com.muscat.marketdata.domain.model.DividendYieldRule;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.service.support.DividendYieldOrder;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// 운영과 같은 Postgres 에 Flyway 로 만든 테이블과 엔티티 대조(다른 테스트는 H2 create-drop 이라 테이블을 Hibernate 가 다시 만듦)
@SpringBootTest(properties = {
  "spring.flyway.enabled=true",
  "spring.jpa.hibernate.ddl-auto=validate",
  "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect"
})
@ActiveProfiles("test")
@Testcontainers
@DisplayName("마이그레이션과 엔티티가 운영 Postgres 에서 맞는다")
class MarketDataMigrationIT {

  // 운영 RDS 와 같은 Postgres 15
  @Container
  @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  @Autowired
  private CandleRepository candleRepository;

  @Autowired
  private AssetRepository assetRepository;

  @Autowired
  private FxRateRepository fxRateRepository;

  @Autowired
  private DividendRepository dividendRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private TaskRuns taskRuns;

  @MockitoBean
  private AssetEventPort assetEventPort;

  // 마이그레이션이 넣은 지수 줄까지 테스트마다 먼저 비움
  @BeforeEach
  void clean() {
    candleRepository.deleteAll();
    dividendRepository.deleteAll();
    assetRepository.deleteAll();
  }

  @Test
  @DisplayName("마이그레이션으로 만든 테이블에 종목 · 봉을 쓰고 QueryDSL 조회로 읽는다")
  void writesAndReadsThroughMigratedSchema() {
    assetRepository.save(Asset.builder().symbol("AAPL").name("Apple").country("US").currency("USD")
      .assetType("EQUITY").latestDate(LocalDate.of(2024, 3, 15)).build());
    candleRepository.save(Candle.builder().symbol("AAPL").date(LocalDate.of(2024, 3, 14)).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(new BigDecimal("172.50"))
      .adjustedClose(new BigDecimal("172.50")).volume(1L).build());
    candleRepository.save(Candle.builder().symbol("AAPL").date(LocalDate.of(2024, 3, 15)).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(new BigDecimal("173.00"))
      .adjustedClose(new BigDecimal("173.00")).volume(1L).build());

    assertThat(candleRepository.findLatestBySymbol("AAPL"))
      .hasValueSatisfying(candle -> assertThat(candle.getDate()).isEqualTo(LocalDate.of(2024, 3, 15)));
    assertThat(assetRepository.countWithCandles()).isEqualTo(1);
    assertThat(assetRepository.findActiveSymbols()).containsExactly("AAPL");
  }

  @Test
  @DisplayName("환율이 없으면 최신 환율 조회가 비어 있다")
  void latestFxRate_EmptyOnFreshSchema() {
    assertThat(fxRateRepository.findLatestRate()).isEmpty();
  }

  @Test
  @DisplayName("작업 성공 시각을 표에 남기고, 다시 뜬 파드가 그 값을 읽어 지표로 낸다")
  void taskSuccessSurvivesRestart() {
    taskRuns.succeeded(TaskRuns.CANDLES);
    taskRuns.succeeded(TaskRuns.CANDLES);
    Long stored = jdbcTemplate.queryForObject("SELECT succeeded_at FROM task_success WHERE task = ?", Long.class,
      TaskRuns.CANDLES);

    SimpleMeterRegistry restarted = new SimpleMeterRegistry();
    new TaskRuns(restarted, jdbcTemplate).load();

    assertThat(restarted.get("marketdata.task.last.success").tag("task", TaskRuns.CANDLES).gauge().value())
      .isEqualTo(stored.doubleValue());
  }

  @Test
  @DisplayName("배당수익률 정렬 순서는 Postgres 에서도 특별 배당을 뺀 수익률 순이고, 못 구하거나 상한을 넘는 종목은 뒤에 두며, 유형 필터를 지킨다")
  void dividendYieldSortOnPostgres() {
    LocalDate today = LocalDate.now();
    assetRepository.save(yieldAsset("AAPL", "EQUITY", "200"));
    assetRepository.save(yieldAsset("KO", "EQUITY", "60"));
    assetRepository.save(yieldAsset("NODIV", "EQUITY", "10"));
    assetRepository.save(yieldAsset("SPY", "ETF", "500"));
    assetRepository.save(yieldAsset("SPECIAL", "EQUITY", "10"));
    assetRepository.save(yieldAsset("OUTLIER", "ETF", "10"));
    dividendRepository.save(Dividend.builder().symbol("AAPL").exDate(today.minusMonths(2)).amount(new BigDecimal("4.0")).currency("USD").build());
    dividendRepository.save(Dividend.builder().symbol("KO").exDate(today.minusMonths(1)).amount(new BigDecimal("1.5")).currency("USD").build());
    dividendRepository.save(Dividend.builder().symbol("SPECIAL").exDate(today.minusMonths(5)).amount(new BigDecimal("5.0")).currency("USD").build());
    dividendRepository.save(Dividend.builder().symbol("SPECIAL").exDate(today.minusMonths(1)).amount(new BigDecimal("0.3")).currency("USD").build());
    for (int m = 1; m <= 10; m += 3) {
      dividendRepository.save(Dividend.builder().symbol("OUTLIER").exDate(today.minusMonths(m)).amount(new BigDecimal("1.5")).currency("USD").build());
    }
    DividendYieldRule rule = new DividendYieldRule(today, new BigDecimal("0.20"), new BigDecimal("0.50"));

    DividendYieldOrder order = new DividendYieldOrder(assetRepository, dividendRepository);
    List<String> all = order.symbols("ALL", false, rule);
    List<String> etf = order.symbols("etf", false, rule);

    assertThat(all).containsExactly("SPECIAL", "KO", "AAPL", "NODIV", "OUTLIER", "SPY");
    assertThat(etf).containsExactly("OUTLIER", "SPY");
    assertThat(dividendRepository.findRegularPayments(List.of("AAPL", "KO", "SPY", "SPECIAL"), rule.from(), rule.specialRatio()))
      .extracting(DividendPayment::symbol).containsExactly("AAPL", "KO", "SPECIAL");
  }

  @Test
  @DisplayName("마이그레이션 뒤 배당 금액 순 인덱스는 없다")
  void highDividendIndexDropped() {
    Integer count = jdbcTemplate.queryForObject(
      "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_dividend_amount_date'", Integer.class);

    assertThat(count).isZero();
  }

  @Test
  @DisplayName("마이그레이션 뒤 봉의 날짜 오름차순 인덱스는 없고 내림차순 인덱스는 남는다")
  void candleAscIndexDropped() {
    Integer asc = jdbcTemplate.queryForObject(
      "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_candle_symbol_date'", Integer.class);
    Integer desc = jdbcTemplate.queryForObject(
      "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_candle_symbol_date_desc'", Integer.class);

    assertThat(asc).isZero();
    assertThat(desc).isEqualTo(1);
  }

  @Test
  @DisplayName("마이그레이션 뒤 봉의 배당 금액 인덱스는 없다")
  void candleDividendIndexDropped() {
    Integer count = jdbcTemplate.queryForObject(
      "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_candle_dividend_lookup'", Integer.class);

    assertThat(count).isZero();
  }

  @Test
  @DisplayName("마이그레이션 뒤 조회에 안 쓰는 종목 · 환율 · 배당 인덱스 여덟은 없고, 쓰는 넷은 남는다")
  void unusedIndexesDropped() {
    List<String> names = jdbcTemplate.queryForList(
      "SELECT indexname FROM pg_indexes WHERE tablename IN ('asset', 'fx_rate', 'dividend', 'candle')", String.class);

    assertThat(names).doesNotContain("idx_asset_country", "idx_asset_currency", "idx_asset_type", "idx_asset_filters",
        "idx_asset_active_filters", "idx_asset_market_cap", "idx_fx_rate_date", "idx_dividend_ex_date")
      .contains("idx_asset_active", "idx_asset_active_market_cap", "idx_fx_rate_date_desc", "idx_candle_split_date");
  }

  private static Asset yieldAsset(String symbol, String type, String latestClose) {
    return Asset.builder().symbol(symbol).name(symbol).country("US").currency("USD").assetType(type)
      .latestClose(new BigDecimal(latestClose)).build();
  }

  @Test
  @DisplayName("V20 은 미국 국채 10년물 금리를 지수로 한 번만 넣는다")
  void treasuryYieldIndexAdded() throws IOException {
    jdbcTemplate.execute(migration("V20__Add_Treasury_Yield_Index.sql"));
    jdbcTemplate.execute(migration("V20__Add_Treasury_Yield_Index.sql"));

    assertThat(assetRepository.findAll()).extracting(Asset::getSymbol, Asset::getAssetType, Asset::getActive)
      .containsExactly(tuple("^TNX", Asset.INDEX_TYPE, true));
  }

  @Test
  @DisplayName("V10 은 이름이 펀드인데 주식으로 든 종목만 ETF 로 바꾸고, Netflix 처럼 낱말 안에 든 etf 는 그대로 둔다")
  void fundAssetTypesFixed() throws IOException {
    assetRepository.save(typedAsset("YBST", "GraniteShares YieldBoost Single Stock Universe ETF", "EQUITY"));
    assetRepository.save(typedAsset("JMMF", "JPMorgan 100 U.S. Treasury Securities Money Market", "EQUITY"));
    assetRepository.save(typedAsset("XYZ", "Some Exchange Traded Fund", "EQUITY"));
    assetRepository.save(typedAsset("NFLX", "Netflix Inc", "EQUITY"));
    assetRepository.save(typedAsset("SPY", "SPDR S&P 500 ETF Trust", "ETF"));

    jdbcTemplate.execute(migration("V10__Fix_Fund_Asset_Types.sql"));

    assertThat(assetRepository.findAll()).extracting(Asset::getSymbol, Asset::getAssetType).containsExactlyInAnyOrder(
      tuple("YBST", "ETF"), tuple("JMMF", "ETF"), tuple("XYZ", "ETF"), tuple("NFLX", "EQUITY"), tuple("SPY", "ETF"));
  }

  @Test
  @DisplayName("V11 은 거래소 테스트 종목을 기호 · 이름으로 찾아 비활성으로 바꾸고, ETF 인 TEST 와 다른 종목은 그대로 둔다")
  void testIssuesDeactivated() throws IOException {
    assetRepository.save(typedAsset("MTEST-A", "Nasdaq Test Issue", "EQUITY"));
    assetRepository.save(typedAsset("ZTST", "Ztst", "EQUITY"));
    assetRepository.save(typedAsset("CBO", "Listed Test Security", "EQUITY"));
    assetRepository.save(typedAsset("TEST", "Test Ticker ETF", "ETF"));
    assetRepository.save(typedAsset("AAPL", "Apple Inc", "EQUITY"));

    jdbcTemplate.execute(migration("V11__Deactivate_Test_Issues.sql"));

    assertThat(assetRepository.findAll()).extracting(Asset::getSymbol, Asset::getActive).containsExactlyInAnyOrder(
      tuple("MTEST-A", false), tuple("ZTST", false), tuple("CBO", false), tuple("TEST", true), tuple("AAPL", true));
  }

  @Test
  @DisplayName("V12 는 상장 목록 이름이 빈 행을 지금 이름으로 채운다")
  void sourceNameBackfilled() throws IOException {
    assetRepository.save(typedAsset("AAPL", "Apple Inc", "EQUITY"));

    jdbcTemplate.execute(migration("V12__Add_Asset_Source_Name.sql"));

    assertThat(jdbcTemplate.queryForObject("SELECT source_name FROM asset WHERE symbol = 'AAPL'", String.class))
      .isEqualTo("Apple Inc");
  }

  @Test
  @DisplayName("V13 은 최근 평균 거래량이 기준 아래인 ETF 만 비활성으로 돌린다")
  void thinEtfsDeactivated() throws IOException {
    assetRepository.save(typedAsset("THIN", "Thin Volume ETF", "ETF"));
    assetRepository.save(typedAsset("SPY", "SPDR S&P 500 ETF Trust", "ETF"));
    assetRepository.save(typedAsset("TINY", "Tiny Corp", "EQUITY"));
    for (int daysAgo = 1; daysAgo <= 20; daysAgo++) {
      candle("THIN", daysAgo, 100L);
      candle("SPY", daysAgo, 1_000_000L);
      candle("TINY", daysAgo, 100L);
    }

    jdbcTemplate.execute(migration("V13__Deactivate_Thin_Etfs.sql"));

    assertThat(assetRepository.findAll()).extracting(Asset::getSymbol, Asset::getActive).containsExactlyInAnyOrder(
      tuple("THIN", false), tuple("SPY", true), tuple("TINY", true));
  }

  @Test
  @DisplayName("V14 는 10-20 이후 수집 때 내려간 기존 ETF 중 그 전 20봉 평균이 기준 위이거나 판단할 봉이 없는 것만 되돌린다")
  void refreshedEtfsReactivated() throws IOException {
    LocalDate cutoff = LocalDate.of(2026, 10, 20);
    for (String symbol : List.of("DRIFT", "THIN", "STALE", "V13", "NEW")) {
      assetRepository.save(inactiveAsset(symbol, "ETF", null));
    }
    assetRepository.save(inactiveAsset("GONE", "ETF", cutoff.plusDays(1)));
    assetRepository.save(inactiveAsset("STOCK", "EQUITY", null));
    for (int daysBefore = 1; daysBefore <= 25; daysBefore++) {
      LocalDate day = cutoff.minusDays(daysBefore);
      candleOn("DRIFT", day, 20_000L);
      candleOn("THIN", day, 100L);
      candleOn("V13", day, 100L);
      candleOn("GONE", day, 20_000L);
      candleOn("STOCK", day, 20_000L);
    }
    candleOn("STALE", LocalDate.of(2026, 7, 1), 20_000L);
    for (String symbol : List.of("DRIFT", "THIN", "STALE", "GONE", "STOCK")) {
      candleOn(symbol, cutoff, 100L);
    }
    candleOn("NEW", cutoff.plusDays(1), 100L);

    jdbcTemplate.execute(migration("V14__Reactivate_Etfs_Deactivated_On_Refresh.sql"));

    assertThat(assetRepository.findAll()).extracting(Asset::getSymbol, Asset::getActive).containsExactlyInAnyOrder(
      tuple("DRIFT", true), tuple("STALE", true), tuple("THIN", false), tuple("V13", false), tuple("NEW", false),
      tuple("GONE", false), tuple("STOCK", false));
  }

  @Test
  @DisplayName("V18 은 S&P 500 · 나스닥 100 을 상장 목록 이름 없는 활성 지수로 넣고, 이미 있는 줄은 그대로 둔다")
  void indexAssetsAdded() throws IOException {
    assetRepository.save(typedAsset("^GSPC", "S&P 500 Index", "INDEX"));

    jdbcTemplate.execute(migration("V18__Add_Index_Assets.sql"));

    assertThat(assetRepository.findAll())
      .extracting(Asset::getSymbol, Asset::getName, Asset::getCountry, Asset::getCurrency, Asset::getAssetType,
        Asset::getActive, Asset::getSourceName)
      .containsExactlyInAnyOrder(
        tuple("^GSPC", "S&P 500 Index", "US", "USD", "INDEX", true, null),
        tuple("^NDX", "NASDAQ 100", "US", "USD", "INDEX", true, null));
  }

  private void candle(String symbol, int daysAgo, long volume) {
    candleOn(symbol, LocalDate.now().minusDays(daysAgo), volume);
  }

  private void candleOn(String symbol, LocalDate date, long volume) {
    jdbcTemplate.update("INSERT INTO candle (symbol, date, currency, adjusted_close, volume) VALUES (?, ?, 'USD', 1, ?)",
      symbol, date, volume);
  }

  private static Asset inactiveAsset(String symbol, String type, LocalDate delistedDate) {
    return Asset.builder().symbol(symbol).name(symbol).country("US").currency("USD").assetType(type)
      .active(false).delistedDate(delistedDate).build();
  }

  private static Asset typedAsset(String symbol, String name, String type) {
    return Asset.builder().symbol(symbol).name(name).country("US").currency("USD").assetType(type).build();
  }

  private static String migration(String file) throws IOException {
    return new ClassPathResource("db/migration/" + file).getContentAsString(StandardCharsets.UTF_8);
  }
}
