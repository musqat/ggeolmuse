package com.muscat.marketdata.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.port.AssetEventPort;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("캔들 묶음 넣기(Postgres)")
class CandleBatchInsertTest {

  private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

  @Autowired
  private CandleRepository candleRepository;

  @MockitoBean
  private AssetEventPort assetEventPort;

  @AfterEach
  void clean() {
    candleRepository.deleteAll();
  }

  private static Candle candle(LocalDate date, String close) {
    BigDecimal price = new BigDecimal(close);
    return Candle.builder().symbol("AAPL").date(date).currency("USD").open(price).high(price).low(price).close(price)
      .adjustedClose(price).volume(10L).build();
  }

  @Test
  @DisplayName("없는 봉만 한 번에 넣고 넣은 수를 돌려주며 이미 있는 날의 값은 바꾸지 않는다")
  void insertsOnlyMissing() {
    candleRepository.save(candle(DAY, "100"));
    List<Candle> fetched = IntStream.range(0, 1200).mapToObj(i -> candle(DAY.plusDays(i), "200")).toList();

    int inserted = candleRepository.insertIgnoringExisting(fetched);

    assertThat(inserted).isEqualTo(1199);
    assertThat(candleRepository.count()).isEqualTo(1200);
    assertThat(candleRepository.findBySymbolAndDateBetweenOrderByDateAsc("AAPL", DAY, DAY).get(0).getClose())
      .isEqualByComparingTo("100");
    assertThat(candleRepository.findBySymbolAndDateBetweenOrderByDateAsc("AAPL", DAY.plusDays(1199), DAY.plusDays(1199))
      .get(0).getDividendAmount()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("빈 목록은 아무것도 넣지 않는다")
  void empty() {
    assertThat(candleRepository.insertIgnoringExisting(List.of())).isZero();
  }
}
