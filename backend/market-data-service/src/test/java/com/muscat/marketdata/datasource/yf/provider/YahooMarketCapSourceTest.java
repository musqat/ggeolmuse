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
import com.muscat.marketdata.datasource.sec.SecSharesClient;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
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
  private final MarketCapUpdater service = new MarketCapUpdater(source, assetRepository, new SimpleMeterRegistry());

  private static Asset asset(String symbol, String close) {
    return Asset.builder().symbol(symbol).latestClose(close == null ? null : new BigDecimal(close)).build();
  }

  @Test
  @DisplayName("주식 수와 종가가 둘 다 있는 종목만 곱해 돌려준다")
  void multipliesSharesByClose() {
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("AAPL", 15_000_000_000L, "NOCLOSE", 1_000L));

    Map<String, Long> caps = source.fetchMarketCaps(
      List.of(asset("AAPL", "200.50"), asset("NOCLOSE", null), asset("ETF", "10")));

    assertThat(caps).containsOnly(Map.entry("AAPL", 3_007_500_000_000L));
  }

  @Test
  @DisplayName("예탁증서는 본주 수를 한 증서의 본주 수로 나눠 곱한다")
  void dividesByDepositaryRatio() {
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of(
      "TSM", 25_932_524_521L, "SNY", 1_219_427_096L, "SMFG", 3_827_498_140L, "PBR-A", 1_000L));

    Map<String, Long> caps = source.fetchMarketCaps(
      List.of(asset("tsm", "358.04"), asset("SNY", "50"), asset("SMFG", "21.96"), asset("PBR-A", "14")));

    assertThat(caps).containsOnly(Map.entry("TSM", 1_856_976_215_900L), Map.entry("SNY", 121_942_709_600L),
      Map.entry("SMFG", 140_086_431_924L), Map.entry("PBR-A", 7_000L));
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
    given(sec.sharesByTicker(TODAY)).willReturn(Map.of("AAPL", 15_000_000_000L));
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(asset("AAPL", "200")));
    given(assetRepository.findById("ZZZ")).willReturn(Optional.of(asset("ZZZ", "5")));
    given(assetRepository.updateMarketCap("AAPL", 3_000_000_000_000L)).willReturn(1);

    assertThat(service.updateOne("aapl")).isTrue();
    assertThat(service.updateOne("zzz")).isFalse();
    verify(assetRepository).updateMarketCap(anyString(), anyLong());
  }
}
