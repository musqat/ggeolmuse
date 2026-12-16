package com.muscat.backtest.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RunMarketData 실행 하나의 시세 캐시")
class RunMarketDataTest {

  private static final LocalDate D0 = LocalDate.of(2024, 1, 1);

  private final MarketDataPort source = mock(MarketDataPort.class);
  private final RunMarketData data = new RunMarketData(source);

  private static List<OHLCPriceDto> days(int from, int to) {
    List<OHLCPriceDto> prices = new ArrayList<>();
    for (int i = from; i <= to; i++) {
      prices.add(new OHLCPriceDto("AAA", D0.plusDays(i), BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
        BigDecimal.ONE, BigDecimal.ONE, 1L, "USD", true));
    }
    return prices;
  }

  private static String day(int offset) {
    return D0.plusDays(offset).toString();
  }

  @Test
  @DisplayName("넓은 구간을 받은 뒤 그 안의 구간은 다시 묻지 않고 그 날짜만 잘라 준다")
  void narrowerFromHeld() {
    given(source.getOHLCPriceRange("AAA", day(0), day(9))).willReturn(days(0, 9));

    data.getOHLCPriceRange("AAA", day(0), day(9));
    List<OHLCPriceDto> narrow = data.getOHLCPriceRange("AAA", day(3), day(5));

    assertThat(narrow).extracting(OHLCPriceDto::date).containsExactly(D0.plusDays(3), D0.plusDays(4), D0.plusDays(5));
    verify(source, times(1)).getOHLCPriceRange("AAA", day(0), day(9));
  }

  @Test
  @DisplayName("받아 둔 구간을 벗어나면 다시 받고, 더 넓으면 그 구간으로 바꿔 둔다")
  void widerRefetches() {
    given(source.getOHLCPriceRange("AAA", day(3), day(5))).willReturn(days(3, 5));
    given(source.getOHLCPriceRange("AAA", day(0), day(9))).willReturn(days(0, 9));

    data.getOHLCPriceRange("AAA", day(3), day(5));
    data.getOHLCPriceRange("AAA", day(0), day(9));
    data.getOHLCPriceRange("AAA", day(1), day(8));

    verify(source, times(1)).getOHLCPriceRange("AAA", day(0), day(9));
    verify(source, times(1)).getOHLCPriceRange("AAA", day(3), day(5));
  }

  @Test
  @DisplayName("종목이 다르면 따로 받는다")
  void perSymbol() {
    given(source.getOHLCPriceRange("AAA", day(0), day(9))).willReturn(days(0, 9));
    given(source.getOHLCPriceRange("BBB", day(0), day(9))).willReturn(List.of());

    data.getOHLCPriceRange("AAA", day(0), day(9));

    assertThat(data.getOHLCPriceRange("BBB", day(0), day(9))).isEmpty();
  }

  @Test
  @DisplayName("같은 물음은 없다는 답(null)도 다시 묻지 않고, 실패는 남기지 않아 다음에 다시 묻는다")
  void memoizesAnswersNotFailures() {
    given(source.getFxRate(day(1))).willReturn(null);
    given(source.getDividendHistory("AAA", day(0), day(9)))
      .willThrow(new IllegalStateException("down"))
      .willReturn(List.of());

    assertThat(data.getFxRate(day(1))).isNull();
    assertThat(data.getFxRate(day(1))).isNull();
    assertThatThrownBy(() -> data.getDividendHistory("AAA", day(0), day(9))).isInstanceOf(IllegalStateException.class);
    assertThat(data.getDividendHistory("AAA", day(0), day(9))).isEmpty();

    verify(source, times(1)).getFxRate(day(1));
    verify(source, times(2)).getDividendHistory("AAA", day(0), day(9));
  }
}
