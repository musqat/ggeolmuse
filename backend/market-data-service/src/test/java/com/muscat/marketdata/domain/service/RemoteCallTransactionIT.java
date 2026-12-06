package com.muscat.marketdata.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import com.muscat.marketdata.datasource.common.MarketDataProvider.CandleSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.yf.client.NasdaqScreenerClient;
import com.muscat.marketdata.datasource.yf.client.NasdaqScreenerParser;
import com.muscat.marketdata.datasource.yf.provider.YfSymbolSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.infra.kafka.AssetEventProducer;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// 야후 · 나스닥 호출을 부르는 순간 트랜잭션 · DB 커넥션을 쥐고 있는지 Flyway 로 만든 Postgres 에서 봄
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("바깥 시세 호출의 트랜잭션 범위")
class RemoteCallTransactionIT {

  private static final LocalDate DAY = LocalDate.of(2026, 11, 30);

  @MockitoBean
  private YfSymbolSource symbolSource;

  // 테스트 설정이 둔 일봉 공급원 목
  @Autowired
  private CandleSource candleSource;

  @MockitoBean
  private NasdaqScreenerClient nasdaqClient;

  @MockitoBean
  private NasdaqScreenerParser nasdaqParser;

  @MockitoBean
  private AssetEventProducer assetEventProducer;

  @Autowired
  private AssetService assetService;

  @Autowired
  private MarketCapSource marketCapSource;

  @Autowired
  private AssetRepository assetRepository;

  @Autowired
  private CandleRepository candleRepository;

  // 바깥 호출마다 그 순간 트랜잭션이 열려 있었는지
  private final List<Boolean> txDuringCall = new ArrayList<>();

  @AfterEach
  void clean() {
    candleRepository.deleteAll();
    assetRepository.deleteAll();
  }

  private <T> Answer<T> recording(T value) {
    return invocation -> {
      txDuringCall.add(TransactionSynchronizationManager.isActualTransactionActive());
      return value;
    };
  }

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).name(symbol + " Inc.").country("US").currency("USD").assetType("EQUITY")
      .active(true).build();
  }

  @Test
  @DisplayName("미리보기는 트랜잭션 없이 종목 정보를 받는다")
  void preview() {
    given(symbolSource.getAsset("AAPL")).willAnswer(recording(asset("AAPL")));

    assertThat(assetService.previewSymbol("aapl")).isPresent();

    assertThat(txDuringCall).containsExactly(false);
  }

  @Test
  @DisplayName("종목 추가는 빈 정보를 트랜잭션 밖에서 받고 저장 · 발행만 트랜잭션 안에서 한다")
  void create() {
    given(symbolSource.getAsset("AAPL")).willAnswer(recording(asset("AAPL")));

    Asset saved = assetService.createAsset("aapl", null, null, null, null, false, null, null, false);

    assertThat(txDuringCall).containsExactly(false);
    assertThat(saved.getName()).isEqualTo("AAPL Inc.");
    assertThat(assetRepository.findById("AAPL")).isPresent();
  }

  @Test
  @DisplayName("가격 갱신은 캔들을 트랜잭션 밖에서 받고 저장 · 최신 종가만 트랜잭션 안에서 바꾼다")
  void updatePrice() {
    assetRepository.save(asset("AAPL"));
    Candle candle = Candle.builder().symbol("AAPL").date(DAY).currency("USD").open(new BigDecimal("1"))
      .high(new BigDecimal("2")).low(new BigDecimal("1")).close(new BigDecimal("1.5")).volume(10L)
      .adjustedClose(new BigDecimal("1.5")).build();
    given(candleSource.fetchDailyAdjusted(eq("AAPL"), any(), any())).willAnswer(recording(List.of(candle)));

    assetService.updateAssetPrice("AAPL");

    assertThat(txDuringCall).containsExactly(false);
    assertThat(candleRepository.existsBySymbolAndDate("AAPL", DAY)).isTrue();
    assertThat(assetRepository.findById("AAPL").orElseThrow().getLatestClose()).isEqualByComparingTo("1.5");
  }

  @Test
  @DisplayName("시가총액 갱신(한 종목 · 전체)은 나스닥 목록을 트랜잭션 밖에서 받는다")
  void marketCap() {
    assetRepository.save(asset("AAPL"));
    Asset listed = asset("AAPL");
    listed.setMarketCap(3_000_000L);
    given(nasdaqClient.getAllStocks(anyString(), anyString())).willAnswer(recording("[]"));
    given(nasdaqParser.parseStocks(any())).willReturn(List.of(listed));

    assetService.updateAssetMarketCap("AAPL");
    marketCapSource.updateAllMarketCaps(assetRepository.findAll());

    assertThat(txDuringCall).containsExactly(false, false, false, false);
    assertThat(assetRepository.findById("AAPL").orElseThrow().getMarketCap()).isEqualTo(3_000_000L);
  }
}
