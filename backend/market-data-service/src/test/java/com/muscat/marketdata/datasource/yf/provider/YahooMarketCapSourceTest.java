package com.muscat.marketdata.datasource.yf.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.datasource.common.MarketCapUpdater;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCaps;
import com.muscat.marketdata.datasource.sec.SecSharesClient;
import com.muscat.marketdata.datasource.sec.SecSharesClient.IssuerShares;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// SEC 주식 수 × 최근 종가로 보유 종목의 시총 덮어쓰기(주식 수 · 종가가 없는 종목은 그대로)
@DisplayName("야후 시총")
class YahooMarketCapSourceTest {

  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-21T01:00:00Z"), ZoneOffset.UTC);
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);

  private final SecSharesClient sec = mock(SecSharesClient.class);
  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final YahooMarketCapSource source = new YahooMarketCapSource(sec, CLOCK);
  private final MarketCapUpdater service = new MarketCapUpdater(source, assetRepository, mock(CandleRepository.class),
    mock(TaskRuns.class), new SimpleMeterRegistry());

  // 티커 하나만 있는 발행사
  private static IssuerShares own(String symbol, long count) {
    return own(symbol, count, null);
  }

  private static IssuerShares own(String symbol, long count, LocalDate asOf) {
    return new IssuerShares(1, symbol, count, asOf);
  }

  private static Asset named(String symbol, String name) {
    return Asset.builder().symbol(symbol).name(name).latestClose(BigDecimal.TEN).build();
  }

  private static Asset asset(String symbol, String close) {
    return Asset.builder().symbol(symbol).latestClose(close == null ? null : new BigDecimal(close)).build();
  }

  @Test
  @DisplayName("주식 수와 종가가 둘 다 있는 종목만 곱해 돌려준다")
  void multipliesSharesByClose() {
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("AAPL", own("AAPL", 15_000_000_000L), "NOCLOSE", own("NOCLOSE", 1_000L)));

    MarketCaps caps = source.fetchMarketCaps(
      List.of(asset("AAPL", "200.50"), asset("NOCLOSE", null), asset("ETF", "10")));

    assertThat(caps.none()).isEmpty();
    assertThat(caps.found()).containsOnly(Map.entry("AAPL", 3_007_500_000_000L));
  }

  @Test
  @DisplayName("공시 주식 수로 계산한 종목은 주식 수 기준일을 함께 돌려준다")
  void returnsSharesDate() {
    LocalDate asOf = LocalDate.of(2026, 6, 1);
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("NVDA", own("NVDA", 3_000_000_000L, asOf), "NOCLOSE", own("NOCLOSE", 1_000L, asOf)));

    MarketCaps caps = source.fetchMarketCaps(List.of(asset("NVDA", "100"), asset("NOCLOSE", null)));

    assertThat(caps.sharesAsOf()).containsOnly(Map.entry("NVDA", asOf));
  }

  @Test
  @DisplayName("예탁증서는 본주 수를 한 증서의 본주 수로 나눠 곱한다")
  void dividesByDepositaryRatio() {
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of(
      "TSM", own("TSM", 25_932_524_521L), "SNY", own("SNY", 1_219_427_096L), "SMFG", own("SMFG", 3_827_498_140L), "PBR-A", own("PBR-A", 1_000L)));

    Map<String, Long> caps = source.fetchMarketCaps(
      List.of(asset("tsm", "358.04"), asset("SNY", "50"), asset("SMFG", "21.96"), asset("PBR-A", "14"))).found();

    assertThat(caps).containsOnly(Map.entry("TSM", 1_856_976_215_900L), Map.entry("SNY", 121_942_709_600L),
      Map.entry("SMFG", 140_086_431_924L), Map.entry("PBR-A", 7_000L));
  }

  @Test
  @DisplayName("발행사가 같은 우선주 · 회사채 · 지수증권은 시가총액이 없는 종목으로, 다른 클래스 주식은 계산한다")
  void skipsNonCommonStock() {
    IssuerShares deutsche = new IssuerShares(1159508, "DB", 100, null);
    IssuerShares alphabet = new IssuerShares(1652044, "GOOG", 200, null);
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("DB", deutsche, "DGP", deutsche, "GOOG", alphabet, "GOOGL", alphabet,
      "VXX", new IssuerShares(312070, "ATMP", 300, null)));

    MarketCaps caps = source.fetchMarketCaps(List.of(named("DB", "Deutsche Bank AG"), named("DGP", "Deutsche Bank AG London"),
      named("GOOG", "Alphabet Inc - Class C"), named("GOOGL", "Alphabet Inc - Class A"), named("VXX", "iPath Series B")));

    assertThat(caps.found()).containsOnly(Map.entry("DB", 1_000L), Map.entry("GOOG", 2_000L), Map.entry("GOOGL", 2_000L));
    assertThat(caps.none()).containsOnly("DGP", "VXX");
  }

  @Test
  @DisplayName("회사 주식 수가 없으면 보통주는 그대로 두고 회사채 · 우선주만 시가총액이 없는 종목으로")
  void skipsIssuerWithoutCount() {
    IssuerShares comcast = new IssuerShares(1166691, "CMCSA", 0, null);
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("CMCSA", comcast, "CCZ", comcast));

    MarketCaps caps = source.fetchMarketCaps(List.of(named("CMCSA", "Comcast Corp - Class A"), named("CCZ", "Comcast Corp")));

    assertThat(caps.found()).isEmpty();
    assertThat(caps.none()).containsOnly("CCZ");
  }

  @Test
  @DisplayName("SEC 호출이 실패하면 빈 결과라 아무것도 바꾸지 않는다")
  void secFailure() {
    given(sec.sharesByTicker(any())).willThrow(new IllegalStateException("down"));

    assertThat(service.updateAll(List.of(asset("AAPL", "200")))).isZero();
    verify(assetRepository, never()).updateMarketCap(anyString(), anyLong());
  }

  @Test
  @DisplayName("한 종목 갱신은 저장된 종가로 계산하고, 주식 수가 없으면 false")
  void updatesOne() {
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("AAPL", own("AAPL", 15_000_000_000L)));
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(asset("AAPL", "200")));
    given(assetRepository.findById("ZZZ")).willReturn(Optional.of(asset("ZZZ", "5")));
    given(assetRepository.updateMarketCap("AAPL", 3_000_000_000_000L)).willReturn(1);

    assertThat(service.updateOne("aapl")).isTrue();
    assertThat(service.updateOne("zzz")).isFalse();
    verify(assetRepository).updateMarketCap(anyString(), anyLong());
  }
}
