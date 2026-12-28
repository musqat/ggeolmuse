package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.muscat.marketdata.domain.model.DividendPayment;
import com.muscat.marketdata.domain.model.DividendYieldRule;
import com.muscat.marketdata.domain.model.ListedClose;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.DividendRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("배당수익률 정렬 순서")
class DividendYieldOrderTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

  @Test
  @DisplayName("수익률 순으로 놓고, 같은 수익률은 종목 코드순이며, 못 구하거나 상한을 넘는 종목은 두 방향 모두 맨 뒤다")
  void ordersByYield() {
    AssetRepository assets = mock(AssetRepository.class);
    DividendRepository dividends = mock(DividendRepository.class);
    DividendYieldRule rule = new DividendYieldRule(TODAY, new BigDecimal("0.20"), new BigDecimal("0.50"));
    given(assets.findListedCloses("ALL")).willReturn(List.of(close("A", "100"), close("B", "100"), close("C", "100"),
      close("NOCLOSE", null), close("NODIV", "100"), close("OVER", "1")));
    given(dividends.findListedRegularPayments(TODAY.minusYears(3), new BigDecimal("0.20"))).willReturn(List.of(
      paid("A", "2"), paid("B", "3"), paid("C", "2"), paid("NOCLOSE", "2"), paid("OVER", "0.6")));
    DividendYieldOrder order = new DividendYieldOrder(assets, dividends);

    assertThat(order.symbols("ALL", false, rule)).containsExactly("B", "A", "C", "NOCLOSE", "NODIV", "OVER");
    assertThat(order.symbols("ALL", true, rule)).containsExactly("A", "C", "B", "NOCLOSE", "NODIV", "OVER");
  }

  private static ListedClose close(String symbol, String close) {
    return new ListedClose(symbol, close == null ? null : new BigDecimal(close));
  }

  private static DividendPayment paid(String symbol, String amount) {
    return new DividendPayment(symbol, TODAY.minusDays(30), new BigDecimal(amount));
  }
}
