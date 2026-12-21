package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("시가총액 갱신")
class MarketCapUpdaterTest {

  private final MarketCapSource marketCapSource = mock(MarketCapSource.class);
  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final MarketCapUpdater updater = new MarketCapUpdater(marketCapSource, assetRepository);

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).name(symbol).build();
  }

  @Test
  @DisplayName("받은 값이 있는 종목은 시가총액 칸만 바꾸고 읽어 둔 종목 전체를 다시 저장하지 않는다")
  void updatesOnlyMarketCapColumn() {
    List<Asset> assets = List.of(asset("AAPL"), asset("MSFT"), asset("ZERO"));
    given(assetRepository.updateMarketCap("AAPL", 3_000L)).willReturn(1);
    given(marketCapSource.fetchMarketCaps(assets)).willReturn(Map.of("AAPL", 3_000L, "ZERO", 0L));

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
    given(marketCapSource.fetchMarketCaps(List.of(aapl))).willReturn(Map.of("AAPL", 3_000L));
    given(marketCapSource.fetchMarketCaps(List.of(none))).willReturn(Map.of());
    given(assetRepository.updateMarketCap("AAPL", 3_000L)).willReturn(1);

    assertThat(updater.updateOne("aapl")).isTrue();
    assertThat(updater.updateOne("none")).isFalse();
    assertThat(updater.updateOne("gone")).isFalse();

    verify(assetRepository).updateMarketCap(anyString(), anyLong());
    verify(assetRepository).updateMarketCap("AAPL", 3_000L);
    verify(assetRepository, never()).save(any());
  }
}
