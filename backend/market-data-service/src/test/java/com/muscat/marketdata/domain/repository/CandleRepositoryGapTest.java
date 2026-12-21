package com.muscat.marketdata.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.port.AssetEventPort;
import java.math.BigDecimal;
import java.time.LocalDate;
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
@DisplayName("일봉 빈 구간 종목 조회 통합 테스트")
class CandleRepositoryGapTest {

  private static final LocalDate FROM = LocalDate.of(2025, 1, 1);

  @Autowired
  private CandleRepository candleRepository;

  @Autowired
  private AssetRepository assetRepository;

  @MockitoBean
  private AssetEventPort assetEventPort;

  @BeforeEach
  @AfterEach
  void clean() {
    candleRepository.deleteAll();
    assetRepository.deleteAll();
  }

  private void asset(String symbol, boolean active, LocalDate fullHistoryThrough) {
    Asset asset = Asset.builder()
      .symbol(symbol).name(symbol).country("US").currency("USD").assetType("EQUITY")
      .fullHistoryThrough(fullHistoryThrough)
      .build();
    ReflectionTestUtils.setField(asset, "active", active);
    assetRepository.save(asset);
  }

  private void candles(String symbol, LocalDate... dates) {
    for (LocalDate date : dates) {
      candleRepository.save(Candle.builder()
        .symbol(symbol).date(date).currency("USD")
        .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN)
        .adjustedClose(BigDecimal.TEN).volume(1L)
        .build());
    }
  }

  @Test
  @DisplayName("시작일 이후 두 일봉 사이가 20일 넘게 빈 활성 종목을 이름순으로 한 번씩 준다")
  void 빈_구간_종목만() {
    asset("GAPPY", true, null);
    asset("BGAP", true, null);
    asset("AAPL", true, null);
    asset("OLDGAP", true, null);
    asset("GONE", false, null);
    asset("FIXED", true, LocalDate.of(2025, 6, 30));
    // 두 달 빔(두 번 비어도 한 번)
    candles("GAPPY", LocalDate.of(2025, 3, 3), LocalDate.of(2025, 5, 5), LocalDate.of(2025, 5, 6),
      LocalDate.of(2025, 8, 1));
    // 21일 빔
    candles("BGAP", LocalDate.of(2025, 2, 3), LocalDate.of(2025, 2, 24));
    // 연휴 나흘은 빈 구간 아님
    candles("AAPL", LocalDate.of(2025, 12, 24), LocalDate.of(2025, 12, 29), LocalDate.of(2025, 12, 30));
    // 시작일 앞의 빈 구간
    candles("OLDGAP", LocalDate.of(2024, 3, 1), LocalDate.of(2024, 6, 1), LocalDate.of(2025, 1, 2));
    // 비활성 종목
    candles("GONE", LocalDate.of(2025, 3, 3), LocalDate.of(2025, 9, 1));
    // 처음부터 다시 받은 뒤에도 남은 빈 구간(공급원에 없는 날)
    candles("FIXED", LocalDate.of(2025, 3, 3), LocalDate.of(2025, 5, 5));

    assertThat(candleRepository.findSymbolsWithGaps(FROM, 20)).containsExactly("BGAP", "GAPPY");
  }
}
