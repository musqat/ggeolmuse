package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCaps;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("시가총액 갱신")
class MarketCapUpdaterTest {

  private final MarketCapSource marketCapSource = mock(MarketCapSource.class);
  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final CandleRepository candleRepository = mock(CandleRepository.class);
  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final TaskRuns taskRuns = mock(TaskRuns.class);
  private final MarketCapUpdater updater = new MarketCapUpdater(marketCapSource, assetRepository, candleRepository, taskRuns, registry);

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).name(symbol).build();
  }

  private static Asset asset(String symbol, Long marketCap) {
    return Asset.builder().symbol(symbol).name(symbol).marketCap(marketCap).build();
  }

  @Test
  @DisplayName("저장된 값의 10배 넘게 오르는 값은 건너뛰고, 내리는 값 · 처음 받는 값은 저장한다")
  void skipsSuddenJump() {
    List<Asset> assets = List.of(asset("UP", 100L), asset("DOWN", 1_000_000L), asset("NEW", null), asset("TENX", 100L));
    given(marketCapSource.fetchMarketCaps(assets))
      .willReturn(MarketCaps.of(Map.of("UP", 1_001L, "DOWN", 1_000L, "NEW", 5_000L, "TENX", 1_000L)));
    given(assetRepository.updateMarketCap(anyString(), anyLong())).willReturn(1);

    assertThat(updater.updateAll(assets)).isEqualTo(3);
    assertThat(registry.get("marketdata.market.cap.skipped").gauge().value()).isEqualTo(1);
    verify(assetRepository, never()).updateMarketCap(eq("UP"), anyLong());
    verify(assetRepository).updateMarketCap("DOWN", 1_000L);
    verify(assetRepository).updateMarketCap("NEW", 5_000L);
    verify(assetRepository).updateMarketCap("TENX", 1_000L);
  }

  @Test
  @DisplayName("주식 수 기준일 뒤에 난 분할 · 병합만 시가총액에 곱한다(기준일 당일까지와 최근 종가 뒤의 분할은 뺌)")
  void appliesSplitsAfterSharesDate() {
    LocalDate asOf = LocalDate.of(2026, 6, 1);
    LocalDate older = LocalDate.of(2026, 1, 5);
    List<Asset> assets = List.of(priced("NVDA"), priced("REV"), priced("OLD"));
    given(marketCapSource.fetchMarketCaps(any())).willReturn(new MarketCaps(
      Map.of("NVDA", 300L, "REV", 1_000L, "OLD", 10L), Set.of(), Map.of("NVDA", asOf, "REV", asOf, "OLD", older)));
    given(candleRepository.findSplitsSince(older)).willReturn(List.of(
      split("NVDA", asOf, "4"), split("NVDA", LocalDate.of(2026, 6, 10), "10"),
      split("REV", LocalDate.of(2026, 7, 1), "0.1"), split("OLD", LocalDate.of(2026, 12, 21), "2")));

    updater.updateAll(assets);

    verify(assetRepository).updateMarketCap("NVDA", 3_000L);
    verify(assetRepository).updateMarketCap("REV", 100L);
    verify(assetRepository).updateMarketCap("OLD", 10L);

    given(assetRepository.findById("REV")).willReturn(Optional.of(priced("REV")));
    given(marketCapSource.fetchMarketCaps(any())).willReturn(new MarketCaps(Map.of("REV", 2_000L), Set.of(), Map.of("REV", older)));
    assertThat(updater.updateOne("rev")).isTrue();
    verify(assetRepository).updateMarketCap("REV", 200L);
  }

  private static Asset priced(String symbol) {
    return Asset.builder().symbol(symbol).name(symbol).latestDate(LocalDate.of(2026, 12, 18)).build();
  }

  private static Candle split(String symbol, LocalDate date, String coefficient) {
    return Candle.builder().symbol(symbol).date(date).splitCoefficient(new BigDecimal(coefficient)).build();
  }

  @Test
  @DisplayName("전체 갱신은 넘긴 종목 가운데 바꾼 비율을 지표로 남긴다")
  void recordsCoverage() {
    List<Asset> assets = List.of(asset("AAPL"), asset("MSFT"), asset("ZERO"), asset("NONE"));
    given(marketCapSource.fetchMarketCaps(assets)).willReturn(MarketCaps.of(Map.of("AAPL", 3_000L, "MSFT", 2_000L)));
    given(assetRepository.updateMarketCap(anyString(), anyLong())).willReturn(1);

    updater.updateAll(assets);

    assertThat(registry.get("marketdata.market.cap.coverage").gauge().value()).isEqualTo(0.5);
  }

  @Test
  @DisplayName("받은 값이 있는 종목은 시가총액 칸만 바꾸고 읽어 둔 종목 전체를 다시 저장하지 않는다")
  void updatesOnlyMarketCapColumn() {
    List<Asset> assets = List.of(asset("AAPL"), asset("MSFT"), asset("ZERO"));
    given(assetRepository.updateMarketCap("AAPL", 3_000L)).willReturn(1);
    given(marketCapSource.fetchMarketCaps(assets)).willReturn(MarketCaps.of(Map.of("AAPL", 3_000L, "ZERO", 0L)));

    int updated = updater.updateAll(assets);

    assertThat(updated).isEqualTo(1);
    // 값이 없는 MSFT · 0 인 ZERO 는 바꾸지 않음
    verify(assetRepository).updateMarketCap(anyString(), anyLong());
    verify(assetRepository).updateMarketCap("AAPL", 3_000L);
    verify(assetRepository, never()).saveAll(any());
  }

  @Test
  @DisplayName("한 종목 갱신은 저장된 종목으로 받아 시가총액 칸만 바꾸고, 값 · 종목이 없으면 바꾸지 않는다")
  void updatesOneColumn() {
    Asset aapl = asset("AAPL");
    Asset none = asset("NONE");
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(aapl));
    given(assetRepository.findById("NONE")).willReturn(Optional.of(none));
    given(assetRepository.findById("GONE")).willReturn(Optional.empty());
    given(marketCapSource.fetchMarketCaps(List.of(aapl))).willReturn(MarketCaps.of(Map.of("AAPL", 3_000L)));
    given(marketCapSource.fetchMarketCaps(List.of(none))).willReturn(MarketCaps.of(Map.of()));
    given(assetRepository.updateMarketCap("AAPL", 3_000L)).willReturn(1);

    assertThat(updater.updateOne("aapl")).isTrue();
    assertThat(updater.updateOne("none")).isFalse();
    assertThat(updater.updateOne("gone")).isFalse();

    verify(assetRepository).updateMarketCap(anyString(), anyLong());
    verify(assetRepository).updateMarketCap("AAPL", 3_000L);
    verify(assetRepository, never()).save(any());
  }

  @Test
  @DisplayName("전체 갱신은 보통주가 아닌 종목에 저장된 시가총액을 비우고, 이미 빈 종목은 건드리지 않는다")
  void clearsNonCommonStock() {
    List<Asset> assets = List.of(asset("DB", 60L), asset("DGP", 190L), asset("VXX", null));
    given(marketCapSource.fetchMarketCaps(assets)).willReturn(new MarketCaps(Map.of("DB", 61L), Set.of("DGP", "VXX"), Map.of()));
    given(assetRepository.updateMarketCap("DB", 61L)).willReturn(1);

    assertThat(updater.updateAll(assets)).isEqualTo(1);
    verify(assetRepository).clearMarketCap("DGP");
    verify(assetRepository, never()).clearMarketCap("VXX");
    verify(assetRepository).updateMarketCap(anyString(), anyLong());
  }

  @Test
  @DisplayName("전체 갱신은 넘긴 종목의 30% 이상을 바꿔야 시가총액 작업의 성공으로 남긴다")
  void successNeedsCoverage() {
    List<Asset> assets = IntStream.range(0, 10).mapToObj(i -> asset("S" + i)).toList();
    given(marketCapSource.fetchMarketCaps(assets))
      .willReturn(MarketCaps.of(Map.of("S0", 1L, "S1", 1L)), MarketCaps.of(Map.of("S0", 1L, "S1", 1L, "S2", 1L)));
    given(assetRepository.updateMarketCap(anyString(), anyLong())).willReturn(1);

    updater.updateAll(assets);
    verify(taskRuns, never()).succeeded(anyString());

    updater.updateAll(assets);
    verify(taskRuns).succeeded(TaskRuns.MARKET_CAP);
  }

  @Test
  @DisplayName("한 종목 갱신은 저장된 값의 10배 넘게 오른 값도 저장하고 전체 작업의 성공은 남기지 않는다")
  void updateOneSavesJump() {
    Asset baba = asset("BABA", 100L);
    given(assetRepository.findById("BABA")).willReturn(Optional.of(baba));
    given(marketCapSource.fetchMarketCaps(List.of(baba))).willReturn(MarketCaps.of(Map.of("BABA", 1_001L)));

    assertThat(updater.updateOne("baba")).isTrue();
    verify(assetRepository).updateMarketCap("BABA", 1_001L);
    verify(taskRuns, never()).succeeded(anyString());
  }

  @Test
  @DisplayName("공급원에서 받은 값이 하나도 없으면 비우지도 않는다")
  void keepsStoredWhenSourceFails() {
    List<Asset> assets = List.of(asset("DGP", 190L));
    given(marketCapSource.fetchMarketCaps(assets)).willReturn(MarketCaps.of(Map.of()));

    assertThat(updater.updateAll(assets)).isZero();
    verify(assetRepository, never()).clearMarketCap(anyString());
  }

  @Test
  @DisplayName("한 종목 갱신도 보통주가 아니면 저장된 시가총액을 비우고 false")
  void updateOneClearsNonCommonStock() {
    Asset dgp = asset("DGP", 190L);
    given(assetRepository.findById("DGP")).willReturn(Optional.of(dgp));
    given(marketCapSource.fetchMarketCaps(List.of(dgp))).willReturn(new MarketCaps(Map.of(), Set.of("DGP"), Map.of()));

    assertThat(updater.updateOne("dgp")).isFalse();
    verify(assetRepository).clearMarketCap("DGP");
  }
}
