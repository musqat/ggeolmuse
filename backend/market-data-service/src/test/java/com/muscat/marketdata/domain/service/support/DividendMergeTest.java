package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.repository.DividendRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("받은 배당을 저장된 배당과 맞춤")
class DividendMergeTest {

  private static final String SYMBOL = "NVDA";
  private static final LocalDate EX_DATE = LocalDate.of(2023, 12, 5);

  private final DividendRepository repository = mock(DividendRepository.class);

  private static DividendDto fetched(String amount) {
    return DividendDto.builder().symbol(SYMBOL).exDate(EX_DATE).amount(new BigDecimal(amount)).currency("USD").build();
  }

  private void givenStored(String amount) {
    given(repository.findBySymbolsAndDateRange(eq(List.of(SYMBOL)), any(), any())).willReturn(List.of(
      Dividend.builder().id(7L).symbol(SYMBOL).exDate(EX_DATE).amount(new BigDecimal(amount)).currency("USD").build()));
  }

  @Test
  @DisplayName("없던 배당은 새 행으로 돌려준다")
  void newDividend_Returned() {
    List<Dividend> rows = DividendMerge.changedRows(repository, List.of(fetched("0.004")));

    assertThat(rows).singleElement().satisfies(row -> {
      assertThat(row.getId()).isNull();
      assertThat(row.getAmount()).isEqualByComparingTo("0.004");
    });
  }

  @Test
  @DisplayName("분할 뒤 주당 금액이 바뀌면 저장된 행의 금액을 고쳐 돌려준다")
  void changedAmount_UpdatesStoredRow() {
    givenStored("0.04000000");

    List<Dividend> rows = DividendMerge.changedRows(repository, List.of(fetched("0.004")));

    assertThat(rows).singleElement().satisfies(row -> {
      assertThat(row.getId()).isEqualTo(7L);
      assertThat(row.getAmount()).isEqualByComparingTo("0.004");
    });
  }

  @Test
  @DisplayName("주당 금액이 같으면 돌려주지 않는다")
  void sameAmount_Skipped() {
    givenStored("0.04000000");

    assertThat(DividendMerge.changedRows(repository, List.of(fetched("0.04")))).isEmpty();
  }

  @Test
  @DisplayName("긴 소수를 저장 자리(8)로 반올림해 같으면 돌려주지 않는다")
  void sameAfterRounding_Skipped() {
    givenStored("0.09464286");

    assertThat(DividendMerge.changedRows(repository, List.of(fetched("0.0946428571")))).isEmpty();
  }

  @Test
  @DisplayName("바뀐 행마다 바꾸기 전 주당 금액(없던 배당은 빈 값), 저장된 배당은 받은 기간으로 한 번만 조회")
  void changes_KeepPreviousAmount() {
    LocalDate newExDate = EX_DATE.plusMonths(3);
    givenStored("0.04000000");

    List<DividendMerge.Change> changes = DividendMerge.changes(repository, List.of(fetched("0.004"),
      DividendDto.builder().symbol(SYMBOL).exDate(newExDate).amount(new BigDecimal("0.01")).currency("USD").build()));

    assertThat(changes).extracting(change -> change.row().getExDate(), DividendMerge.Change::before)
      .containsExactly(org.assertj.core.groups.Tuple.tuple(EX_DATE, new BigDecimal("0.04000000")),
        org.assertj.core.groups.Tuple.tuple(newExDate, null));
    assertThat(changes.getFirst().row().getAmount()).isEqualByComparingTo("0.004");
    verify(repository).findBySymbolsAndDateRange(List.of(SYMBOL), EX_DATE, newExDate);
  }

  @Test
  @DisplayName("받은 배당이 없으면 저장된 배당을 읽지 않는다")
  void nothingFetched_NoQuery() {
    assertThat(DividendMerge.changes(repository, List.of())).isEmpty();

    verifyNoInteractions(repository);
  }
}
