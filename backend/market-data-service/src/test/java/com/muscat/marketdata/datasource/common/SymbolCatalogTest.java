package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.muscat.marketdata.domain.entity.Asset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

// 중복 · 보통주 아닌 것 거르기(정상 종목이 빠지는 오탐 쪽 중점)
@ExtendWith(MockitoExtension.class)
@DisplayName("SymbolCatalog 단위 테스트")
class SymbolCatalogTest {

  @Mock
  private ListingStatusSource listingSource;

  @Mock
  private BundledSymbolSource bundledSource;

  @InjectMocks
  private SymbolCatalog catalog;

  @BeforeEach
  void setUp() {
    setPatterns(SymbolCatalog.DEFAULT_EXCLUDE_NAME_PATTERNS);
    ReflectionTestUtils.setField(catalog, "symbolMaxLength", 16);
    ReflectionTestUtils.setField(catalog, "csvFallback", false);
  }

  @Test
  @DisplayName("목록이 비고 폴백이 켜져 있으면 번들 CSV 를 쓴다")
  void fetchAll_EmptyListingWithFallback_UsesBundledCsv() {
    ReflectionTestUtils.setField(catalog, "csvFallback", true);
    given(listingSource.fetch()).willReturn(List.of());
    given(bundledSource.fetch()).willReturn(List.of(asset("AAPL", "Apple Inc. Common Stock")));

    List<Asset> kept = catalog.fetchAll();

    assertThat(kept).extracting(Asset::getSymbol).containsExactly("AAPL");
  }

  @Test
  @DisplayName("폴백이 꺼져 있으면 빈 목록을 그대로 돌려준다")
  void fetchAll_EmptyListingWithoutFallback_ReturnsEmpty() {
    given(listingSource.fetch()).willReturn(List.of());

    assertThat(catalog.fetchAll()).isEmpty();
  }

  @Test
  @DisplayName("상장 목록은 거른 종목과 거르기 전 심볼을 함께 준다")
  void fetchListing_KeepsSymbolsBeforeFilters() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("EVOX", "Evolution Global Acquisition Corp - Class A"),
      asset("EVOXW", "Evolution Global Acquisition Corp - Warrants"),
      asset("ZVZZT", "NASDAQ TEST STOCK")));

    SymbolCatalog.Listing listing = catalog.fetchListing();

    assertThat(listing.assets()).extracting(Asset::getSymbol).containsExactly("EVOX");
    assertThat(listing.listedSymbols()).containsExactlyInAnyOrder("EVOX", "EVOXW", "ZVZZT");
    assertThat(listing.complete()).isTrue();
  }

  @Test
  @DisplayName("번들 CSV 로 대체한 목록은 전체 목록으로 치지 않는다")
  void fetchListing_BundledFallback_NotComplete() {
    ReflectionTestUtils.setField(catalog, "csvFallback", true);
    given(listingSource.fetch()).willReturn(List.of());
    given(bundledSource.fetch()).willReturn(List.of(asset("AAPL", "Apple Inc")));

    SymbolCatalog.Listing listing = catalog.fetchListing();

    assertThat(listing.assets()).extracting(Asset::getSymbol).containsExactly("AAPL");
    assertThat(listing.complete()).isFalse();
  }

  @Test
  @DisplayName("상한에서 잘린 목록은 전체 목록으로 치지 않는다")
  void fetchListing_Capped_NotComplete() {
    given(listingSource.fetch()).willReturn(List.of(asset("AAPL", "Apple Inc")));
    given(listingSource.isCapped()).willReturn(true);

    SymbolCatalog.Listing listing = catalog.fetchListing();

    assertThat(listing.listedSymbols()).containsExactly("AAPL");
    assertThat(listing.complete()).isFalse();
  }

  @Test
  @DisplayName("목록 조회가 실패하면 빈 결과를 준다")
  void fetchListing_Failure_Empty() {
    given(listingSource.fetch()).willThrow(new IllegalStateException("429"));

    SymbolCatalog.Listing listing = catalog.fetchListing();

    assertThat(listing.assets()).isEmpty();
    assertThat(listing.listedSymbols()).isEmpty();
    assertThat(listing.complete()).isFalse();
  }

  private void setPatterns(String patterns) {
    ReflectionTestUtils.setField(catalog, "excludeNamePatterns", patterns);
  }

  private static Asset asset(String symbol, String name) {
    return asset(symbol, name, "EQUITY");
  }

  private static Asset asset(String symbol, String name, String type) {
    return Asset.builder().symbol(symbol).name(name).country("US")
      .currency("USD").assetType(type).build();
  }

  @ParameterizedTest
  @DisplayName("보통주가 아닌 것은 걸러진다")
  @ValueSource(strings = {
    "EVgo Inc - Warrants (28/06/2026)",
    "Quetta Acquisition Corp - Units (1 1 Rights)",
    "Valley National Bancorp 625 FixedtoFloating Rate Series A NonCumulative Perpetual Preferred Stock",
    "Compass Diversified Holdings 7250 Series A Preferred Shares representing beneficial interest in",
    "Cohen & Steers Tax-Advantaged Preferred Securities & Income Fund 5.25% Preferred Shares",
    "Athene Holding Ltd. Depositary Shares Series B",
    "Calisa Acquisition Corp Right",
    "Abacus Life Inc Warrant",
    "Acme Corp 5.5% Notes due 2030"
  })
  void 제외(String name) {
    given(listingSource.fetch()).willReturn(List.of(asset("X", name)));

    assertThat(catalog.fetchAll()).isEmpty();
  }

  @ParameterizedTest
  @DisplayName("정상 종목은 남는다")
  @ValueSource(strings = {
    "Apple Inc",
    "Lowe`s Cos. Inc",
    "Corning Inc",
    "International Seaways Inc",
    "FS Bancorp Inc",
    "SPDR S&P 500 ETF Trust",
    "Vanguard Total Stock Market ETF",
    "Preferred Bank",
    "BrightSpire Capital Inc - Class A",
    "BrightSpring Health Services Inc",
    "BrightSphere Investment Group Inc",
    "XChange TEC.Inc American Depositary Shares",
    "Nuveen Variable Rate Preferred & Income Fund",
    "Cohen & Steers Tax-Advantaged Preferred Securities & Income Fund"
  })
  void 유지(String name) {
    given(listingSource.fetch()).willReturn(List.of(asset("X", name)));

    assertThat(catalog.fetchAll()).hasSize(1);
  }

  @Test
  @DisplayName("United 는 unit 에 걸리지 않는다")
  void united_오탐_없음() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("UAL", "United Airlines Holdings Inc"),
      asset("UNH", "UnitedHealth Group Inc"),
      asset("UNP", "Union Pacific Corp")));

    assertThat(catalog.fetchAll()).hasSize(3);
  }

  @Test
  @DisplayName("ETF 는 거르지 않는다")
  void etf_유지() {
    // 워런트와 달리 만료 없이 주식처럼 거래(백테스트에 유효)
    given(listingSource.fetch()).willReturn(List.of(
      asset("SPY", "SPDR S&P 500 ETF Trust"),
      asset("QQQ", "Invesco QQQ Trust Series 1"),
      asset("HIBL", "Direxion Daily S&P 500 High Beta Bull 3X ETF")));

    assertThat(catalog.fetchAll()).hasSize(3);
  }

  @Test
  @DisplayName("이름에 우선주 · 유닛 같은 말이 든 ETF · 펀드도 이름으로 거르지 않는다")
  void etf_이름_필터_안_함() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("PFF", "iShares Preferred and Income Securities ETF", "ETF"),
      asset("GPRF", "GOLDMAN SACHS ACCESS U.S. PREFERRED STOCK AND HYBRID SECURITIES ETF", "ETF"),
      asset("JPC", "Nuveen Preferred & Income Opportunities Fund", "ETF"),
      asset("USO", "United States Oil Fund LP Units", "ETF")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol).containsExactly("PFF", "GPRF", "JPC", "USO");
  }

  @Test
  @DisplayName("보통주 SPAC 은 남기고 유닛·워런트만 거른다")
  void spac() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("EVOX", "Evolution Global Acquisition Corp - Class A"),
      asset("EVOXU", "Evolution Global Acquisition Corp - Units (1 Ord Cls A & 1 Warrant)"),
      asset("EVOXW", "Evolution Global Acquisition Corp - Warrants")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol).containsExactly("EVOX");
  }

  @Test
  @DisplayName("같은 심볼이 여러 번 오면 첫 것만 남긴다")
  void 중복_제거() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("AAPL", "Apple Inc"),
      asset("AAPL", "Apple Inc Duplicate"),
      asset("MSFT", "Microsoft Corporation")));

    List<Asset> result = catalog.fetchAll();

    assertThat(result).extracting(Asset::getSymbol).containsExactly("AAPL", "MSFT");
    assertThat(result.get(0).getName()).isEqualTo("Apple Inc");
  }

  @Test
  @DisplayName("거래소 테스트 종목은 이름이 비어도 기호로 거르고, 기호가 평범하면 이름으로 거른다")
  void 테스트_종목() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("MTEST-A", ""),
      asset("PTEST-X", ""),
      asset("ZTST", ""),
      asset("ZVZZT", "NASDAQ TEST STOCK"),
      asset("ZBZZT", "ZBZZT"),
      asset("CBO", "NYSE LISTED TEST STOCK FOR CTS AND CQS"),
      asset("ZVV", "LISTED TEST SYMBOL"),
      asset("AAPL", "Apple Inc")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol).containsExactly("AAPL");
  }

  @Test
  @DisplayName("TEST 가 든 진짜 종목은 남긴다")
  void 테스트_종목_오탐_없음() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("TEST", "YIELDMAX(R) TSLA PERFORMANCE & DISTRIBUTION TARGET 25(TM) ETF"),
      asset("AEHR", "Aehr Test Systems"),
      asset("INTT", "Intest Corp"),
      asset("HSCS", "Heart Test Laboratories Inc")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol).containsExactly("TEST", "AEHR", "INTT", "HSCS");
  }

  @Test
  @DisplayName("저장 칸(16자)을 넘거나 티커에 안 쓰는 글자가 든 심볼은 거른다")
  void 심볼_형식() {
    // CAPTW(EXP20260807) 한 줄이 기동 때 신규 종목 저장 전체를 실패시키는 경우
    given(listingSource.fetch()).willReturn(List.of(
      asset("CAPTW(EXP20260807)", "Abcam plc"),
      asset("AB(EXP1)", "Short Annotated Corp"),
      asset("ABCDEFGHIJKLMNOPQ", "Seventeen Letters Corp"),
      asset("ABCDEFGHIJKLMNOP", "Sixteen Letters Corp"),
      asset("BRK-B", "Berkshire Hathaway Inc"),
      asset("AAPL", "Apple Inc")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol)
      .containsExactly("ABCDEFGHIJKLMNOP", "BRK-B", "AAPL");
  }

  @Test
  @DisplayName("우선주 · 워런트 · 유닛 · 발행 전 거래 기호 꼴은 이름이 평범해도 거른다")
  void 보통주_아닌_기호() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("LOB-P-B", "Live Oak Bancshares Inc"),
      asset("LOB/PR/B", "Live Oak Bancshares Inc"),
      asset("BC/PB", "Brunswick Corp"),
      asset("BIPF-P-A", "Brookfield Infrastructure Partners L.P"),
      asset("ACHR-WS", "Archer Aviation Inc Wt"),
      asset("XYZ-WS-A", "Xyz Corp Wt Class A"),
      asset("ALUB-U", "Alussa Energy Acquisition Corp II - Unit"),
      asset("DGAC-UN", "Disciplined Growth Acquisition Corp"),
      asset("MSGR-W", "MSG Rangers Corp Class A WhenIssued"),
      asset("JNJ-WD", "Johnson & Johnson WhenDistributed"),
      asset("NMZ-R-W", null),
      asset("ETI-P", "Entergy Texas Inc"),
      asset("BRK-B", "Berkshire Hathaway Inc"),
      asset("BF.B", "Brown-Forman Corp"),
      asset("MKC-V", "McCormick & Co. Inc"),
      asset("PW", "Power REIT")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol)
      .containsExactly("BRK-B", "BF.B", "MKC-V", "PW");
  }

  @Test
  @DisplayName("심볼이 비었으면 버린다")
  void 빈_심볼() {
    given(listingSource.fetch()).willReturn(List.of(
      asset("", "심볼 없는 행"),
      asset("AAPL", "Apple Inc")));

    assertThat(catalog.fetchAll()).extracting(Asset::getSymbol).containsExactly("AAPL");
  }

  @Test
  @DisplayName("이름이 없으면 판단 근거가 없어 남긴다")
  void 이름_없음() {
    given(listingSource.fetch()).willReturn(List.of(asset("X", null)));

    assertThat(catalog.fetchAll()).hasSize(1);
  }

  @Test
  @DisplayName("출처가 비면 빈 목록")
  void 출처_빔() {
    given(listingSource.fetch()).willReturn(List.of());

    assertThat(catalog.fetchAll()).isEmpty();
  }

  @Test
  @DisplayName("출처에서 예외가 나도 빈 목록으로 끝난다")
  void 출처_예외() {
    // 부분 목록으로 판정하면 못 받아온 종목이 상장폐지처럼 보임
    given(listingSource.fetch()).willThrow(new IllegalStateException("API 다운"));

    assertThat(catalog.fetchAll()).isEmpty();
  }

  @Test
  @DisplayName("패턴이 비면 아무것도 거르지 않는다")
  void 패턴_없음() {
    setPatterns("");
    given(listingSource.fetch())
      .willReturn(List.of(asset("X", "EVgo Inc - Warrants (28/06/2026)")));

    assertThat(catalog.fetchAll()).hasSize(1);
  }

  @Test
  @DisplayName("폴백이 켜져 있어도 번들 CSV 까지 비면 빈 목록")
  void fetchAll_BundledAlsoEmpty_ReturnsEmpty() {
    ReflectionTestUtils.setField(catalog, "csvFallback", true);
    given(listingSource.fetch()).willReturn(List.of());
    given(bundledSource.fetch()).willReturn(List.of());

    assertThat(catalog.fetchAll()).isEmpty();
  }
}
