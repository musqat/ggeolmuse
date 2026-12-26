package com.muscat.backtest.domain.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.calculation.StrategyCalculator;
import com.muscat.backtest.domain.model.StrategyTransaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("날짜를 옮기며 더한 보유")
class HeldLedgerTest {

  private static final LocalDate FIRST = LocalDate.of(2020, 1, 2);

  private final List<StrategyTransaction> transactions = new ArrayList<>(List.of(buy(FIRST, "10", "100")));
  private final HeldLedger ledger = new HeldLedger(transactions);

  @Test
  @DisplayName("뒤에 더해진 거래까지 날짜마다 처음부터 센 값과 같음")
  void sameAsCountingFromStart() {
    transactions.add(buy(LocalDate.of(2021, 6, 1), "4", "150"));
    assertSameOn(LocalDate.of(2020, 12, 30));

    transactions.add(sell(LocalDate.of(2020, 12, 30), "3", "130"));
    assertSameOn(LocalDate.of(2021, 12, 30));
    assertThat(ledger.shares()).isEqualByComparingTo("11");
  }

  @Test
  @DisplayName("지나온 날짜의 거래가 뒤늦게 더해지면 그 날짜 순서로 다시 셈")
  void lateTransaction() {
    transactions.add(sell(LocalDate.of(2020, 9, 1), "5", "120"));
    assertSameOn(LocalDate.of(2020, 12, 30));

    transactions.add(buy(LocalDate.of(2020, 3, 2), "10", "50"));
    assertSameOn(LocalDate.of(2021, 12, 30));
  }

  private void assertSameOn(LocalDate date) {
    ledger.advance(date);
    List<StrategyTransaction> held = transactions.stream().filter(tx -> !tx.tradedOn().isAfter(date))
      .sorted(Comparator.comparing(StrategyTransaction::tradedOn)).toList();
    assertThat(ledger.shares()).isEqualTo(held.stream().map(StrategyTransaction::getShares)
      .reduce(BigDecimal.ZERO, BigDecimal::add));
    assertThat(ledger.costUsd()).isEqualTo(StrategyCalculator.holdingCost(held));
    assertThat(ledger.books()).isEqualTo(CapitalGainsTaxCalculator.books(held));
  }

  private static StrategyTransaction buy(LocalDate date, String shares, String price) {
    BigDecimal count = new BigDecimal(shares);
    return StrategyTransaction.buy(order(date, price), count, BigDecimal.ZERO, null, count.multiply(new BigDecimal(price)));
  }

  private static StrategyTransaction sell(LocalDate date, String shares, String price) {
    BigDecimal count = new BigDecimal(shares);
    return StrategyTransaction.sell(order(date, price), count, BigDecimal.ZERO, count.multiply(new BigDecimal(price)),
      BigDecimal.ZERO);
  }

  private static StrategyTransaction.Order order(LocalDate date, String price) {
    return new StrategyTransaction.Order(null, null, date, date, new BigDecimal(price), new BigDecimal("1300"), null, null);
  }
}
