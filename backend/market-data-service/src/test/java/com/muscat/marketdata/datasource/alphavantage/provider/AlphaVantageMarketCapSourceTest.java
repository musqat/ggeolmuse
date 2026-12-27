package com.muscat.marketdata.datasource.alphavantage.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.AlphaVantageException;
import com.muscat.marketdata.datasource.alphavantage.client.AlphaVantageClient;
import com.muscat.marketdata.datasource.alphavantage.client.AlphaVantageRateLimiter;
import com.muscat.marketdata.datasource.common.MarketCapUpdater;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

@DisplayName("AlphaVantage 시총")
class AlphaVantageMarketCapSourceTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final AlphaVantageClient client = mock(AlphaVantageClient.class);
  private final AlphaVantageRateLimiter rateLimiter = mock(AlphaVantageRateLimiter.class);
  private final AlphaVantageMarketCapSource source = new AlphaVantageMarketCapSource(client, rateLimiter);
  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final MarketCapUpdater updater = new MarketCapUpdater(source, assetRepository, mock(CandleRepository.class),
    mock(TaskRuns.class), new SimpleMeterRegistry());

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).build();
  }

  private void overview(String symbol, String body) throws Exception {
    given(client.get("OVERVIEW", Map.of("symbol", symbol))).willReturn(JSON.readTree(body));
  }

  // AAPL 시총 있음 · NONE 은 종목 정보 없음 · BAD 는 숫자 아님 · ZERO 는 0 · NOFIELD 는 칸 없음 · DOWN 은 호출 실패
  private void overviews() throws Exception {
    overview("AAPL", "{\"Symbol\":\"AAPL\",\"MarketCapitalization\":\"3000000000000\"}");
    overview("NONE", "{}");
    overview("BAD", "{\"Symbol\":\"BAD\",\"MarketCapitalization\":\"None\"}");
    overview("ZERO", "{\"Symbol\":\"ZERO\",\"MarketCapitalization\":\"0\"}");
    overview("NOFIELD", "{\"Symbol\":\"NOFIELD\"}");
    given(client.get("OVERVIEW", Map.of("symbol", "DOWN"))).willThrow(new AlphaVantageException(MarketDataResponse.ALPHA_VANTAGE_RATE_LIMITED));
  }

  @Test
  @DisplayName("종목마다 호출 간격을 지켜 OVERVIEW 를 부르고, 실패 · 칸 없음 · 숫자 아님은 빼고 돌려준다")
  void fetchesPerSymbol() throws Exception {
    overviews();

    Map<String, Long> caps = source.fetchMarketCaps(
      Stream.of("AAPL", "NONE", "BAD", "ZERO", "NOFIELD", "DOWN").map(AlphaVantageMarketCapSourceTest::asset).toList()).found();

    assertThat(caps).containsOnly(Map.entry("AAPL", 3_000_000_000_000L), Map.entry("ZERO", 0L));
    verify(rateLimiter, times(6)).waitIfNeeded();
  }

  @Test
  @DisplayName("목록 갱신은 0 보다 큰 시총만 저장하고, 한 종목 갱신은 받으면 true · 못 받으면 false")
  void updatesThroughCommonUpdater() throws Exception {
    overviews();
    given(assetRepository.updateMarketCap("AAPL", 3_000_000_000_000L)).willReturn(1);
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(asset("AAPL")));
    given(assetRepository.findById("BAD")).willReturn(Optional.of(asset("BAD")));

    assertThat(updater.updateAll(List.of(asset("AAPL"), asset("ZERO"), asset("DOWN"), asset("NONE")))).isEqualTo(1);
    assertThat(updater.updateOne("aapl")).isTrue();
    assertThat(updater.updateOne("BAD")).isFalse();
    verify(assetRepository, times(2)).updateMarketCap(anyString(), anyLong());
    verify(assetRepository, times(2)).updateMarketCap("AAPL", 3_000_000_000_000L);
  }
}
