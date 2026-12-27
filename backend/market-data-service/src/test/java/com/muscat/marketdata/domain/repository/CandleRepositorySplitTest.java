package com.muscat.marketdata.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.port.AssetEventPort;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("분할 종목 조회 통합 테스트")
class CandleRepositorySplitTest {

  @Autowired
  private CandleRepository candleRepository;

  @Autowired
  private AssetRepository assetRepository;

  @MockitoBean
  private AssetEventPort assetEventPort;

  @BeforeEach
  void setUp() {
    candleRepository.deleteAll();
    assetRepository.deleteAll();
  }

  @AfterEach
  void tearDown() {
    candleRepository.deleteAll();
    assetRepository.deleteAll();
  }

  private void asset(String symbol, boolean active) {
    Asset asset = Asset.builder()
      .symbol(symbol).name(symbol).country("US").currency("USD").assetType("EQUITY")
      .build();
    ReflectionTestUtils.setField(asset, "active", active);
    assetRepository.save(asset);
  }

  private void candle(String symbol, LocalDate date, String coefficient) {
    candleRepository.save(Candle.builder()
      .symbol(symbol).date(date).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN)
      .adjustedClose(BigDecimal.TEN).volume(1L).dividendAmount(BigDecimal.ZERO)
      .splitCoefficient(new BigDecimal(coefficient))
      .build());
  }

  @Test
  @DisplayName("활성 종목 중 시작일 이후 분할 계수가 기록된 종목을 한 번씩 이름순으로 준다")
  void 분할_종목만() {
    asset("NVDA", true);
    asset("AAPL", true);
    asset("MSFT", true);
    asset("KO", true);
    asset("ADTX", false);
    candle("NVDA", LocalDate.of(2024, 6, 10), "10");
    candle("AAPL", LocalDate.of(2014, 6, 9), "7");
    candle("AAPL", LocalDate.of(2020, 8, 28), "1");
    candle("AAPL", LocalDate.of(2020, 8, 31), "4");
    candle("MSFT", LocalDate.of(2003, 2, 18), "2");   // 시작일 이전
    candle("KO", LocalDate.of(2020, 1, 2), "1");      // 계수 1 뿐
    candle("ADTX", LocalDate.of(2023, 1, 3), "0.02"); // 비활성

    List<String> result = candleRepository.findSymbolsWithSplits(LocalDate.of(2014, 1, 1));

    assertThat(result).containsExactly("AAPL", "NVDA");
  }

  @Test
  @DisplayName("시작일부터 모든 종목의 분할 봉만 준다")
  void 모든_종목의_분할_봉() {
    candle("AAPL", LocalDate.of(2020, 8, 28), "1");
    candle("AAPL", LocalDate.of(2020, 8, 31), "4");
    candle("NVDA", LocalDate.of(2024, 6, 10), "10");
    candle("MSFT", LocalDate.of(2003, 2, 18), "2");   // 시작일 이전

    assertThat(candleRepository.findSplitsSince(LocalDate.of(2020, 8, 31)))
      .extracting(Candle::getSymbol).containsExactlyInAnyOrder("AAPL", "NVDA");
  }

  @Test
  @DisplayName("한 종목의 시작일부터 계수가 1 이 아닌 봉만 날짜 순으로 반환")
  void 한_종목의_분할_봉() {
    candle("AAPL", LocalDate.of(2014, 6, 9), "7");
    candle("AAPL", LocalDate.of(2020, 8, 28), "1");
    candle("AAPL", LocalDate.of(2020, 8, 31), "4");
    candle("AAPL", LocalDate.of(2005, 2, 28), "2");   // 시작일 이전
    candle("NVDA", LocalDate.of(2024, 6, 10), "10");  // 조회하지 않는 종목

    List<Candle> result = candleRepository.findBySymbolAndDateGreaterThanEqualAndSplitCoefficientNotOrderByDateAsc(
      "AAPL", LocalDate.of(2014, 6, 9), BigDecimal.ONE);

    assertThat(result).extracting(Candle::getDate)
      .containsExactly(LocalDate.of(2014, 6, 9), LocalDate.of(2020, 8, 31));
  }

  @Test
  @DisplayName("그 날짜 앞 봉의 수정 종가에만 비율을 곱하고 다른 종목 · 그 날짜부터의 봉은 그대로")
  void 앞_날짜_수정_종가_맞추기() {
    LocalDate from = LocalDate.of(2025, 9, 12);
    candle("KO", LocalDate.of(2024, 9, 12), "1");
    candle("KO", LocalDate.of(2025, 9, 11), "1");
    candle("KO", from, "1");
    candle("PEP", LocalDate.of(2025, 9, 11), "1");

    assertThat(candleRepository.scaleAdjustedCloseBefore("KO", "USD", from, new BigDecimal("0.9912345678912345")))
      .isEqualTo(2);

    assertThat(candleRepository.findAll())
      .extracting(Candle::getSymbol, Candle::getDate, c -> c.getAdjustedClose().stripTrailingZeros().toPlainString())
      .containsExactlyInAnyOrder(
        tuple("KO", LocalDate.of(2024, 9, 12), "9.91234568"),
        tuple("KO", LocalDate.of(2025, 9, 11), "9.91234568"),
        tuple("KO", from, "10"),
        tuple("PEP", LocalDate.of(2025, 9, 11), "10"));
  }

  private void asset(String symbol, LocalDate fullHistoryThrough) {
    Asset asset = Asset.builder()
      .symbol(symbol).name(symbol).country("US").currency("USD").assetType("EQUITY")
      .build();
    asset.markFullHistoryThrough(fullHistoryThrough);
    assetRepository.save(asset);
  }

  @Test
  @DisplayName("분할일 이후 날짜까지 전 기간을 받은 종목은 빼고, 분할 전에 받았거나 기록이 없는 종목은 남긴다")
  void 다시_받은_종목은_뺀다() {
    asset("NVDA", LocalDate.of(2024, 6, 12));  // 분할 뒤에 받음
    asset("AAPL", LocalDate.of(2020, 8, 31));  // 분할일 봉까지 받음
    asset("TSLA", LocalDate.of(2022, 8, 24));  // 분할 전에 받음
    asset("GOOG", null);                       // 기록 없음
    candle("NVDA", LocalDate.of(2024, 6, 10), "10");
    candle("AAPL", LocalDate.of(2020, 8, 31), "4");
    candle("TSLA", LocalDate.of(2022, 8, 25), "3");
    candle("GOOG", LocalDate.of(2022, 7, 18), "20");

    List<String> result = candleRepository.findSymbolsWithSplits(LocalDate.of(2014, 1, 1));

    assertThat(result).containsExactly("GOOG", "TSLA");
  }
}
