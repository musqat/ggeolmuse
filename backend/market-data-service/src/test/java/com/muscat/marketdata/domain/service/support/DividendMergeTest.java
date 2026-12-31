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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("받은 배당을 저장된 배당과 맞춤")
class DividendMergeTest {

  private static final String SYMBOL = "NVDA";
  private static final LocalDate EX_DATE = LocalDate.of(2023, 12, 5);
  private static final LocalDate FROM = LocalDate.of(2023, 1, 2);
  private static final LocalDate TO = LocalDate.of(2024, 12, 30);

  private final DividendRepository repository = mock(DividendRepository.class);

  private static DividendDto fetched(String amount) {
    return DividendDto.builder().symbol(SYMBOL).exDate(EX_DATE).amount(new BigDecimal(amount)).currency("USD").build();
  }

  private static DividendDto fetchedOn(LocalDate exDate) {
    return DividendDto.builder().symbol(SYMBOL).exDate(exDate).amount(new BigDecimal("0.04")).currency("USD").build();
  }

  private static Dividend storedOn(LocalDate exDate) {
    return Dividend.builder().symbol(SYMBOL).exDate(exDate).amount(new BigDecimal("0.04000000")).currency("USD").build();
  }

  private static List<Dividend> changedRows(DividendRepository repository, List<DividendDto> fetched) {
    return DividendMerge.merge(repository, fetched, FROM, TO).changes().stream().map(DividendMerge.Change::row).toList();
  }

  private void givenStored(String amount) {
    given(repository.findBySymbolsAndDateRange(eq(List.of(SYMBOL)), any(), any())).willReturn(List.of(
      Dividend.builder().id(7L).symbol(SYMBOL).exDate(EX_DATE).amount(new BigDecimal(amount)).currency("USD").build()));
  }

  @Test
  @DisplayName("없던 배당은 새 행으로 돌려준다")
  void newDividend_Returned() {
    List<Dividend> rows = changedRows(repository, List.of(fetched("0.004")));

    assertThat(rows).singleElement().satisfies(row -> {
      assertThat(row.getId()).isNull();
      assertThat(row.getAmount()).isEqualByComparingTo("0.004");
    });
  }

  @Test
  @DisplayName("분할 뒤 주당 금액이 바뀌면 저장된 행의 금액을 고쳐 돌려준다")
  void changedAmount_UpdatesStoredRow() {
    givenStored("0.04000000");

    List<Dividend> rows = changedRows(repository, List.of(fetched("0.004")));

    assertThat(rows).singleElement().satisfies(row -> {
      assertThat(row.getId()).isEqualTo(7L);
      assertThat(row.getAmount()).isEqualByComparingTo("0.004");
    });
  }

  @Test
  @DisplayName("주당 금액이 같으면 돌려주지 않는다")
  void sameAmount_Skipped() {
    givenStored("0.04000000");

    assertThat(changedRows(repository, List.of(fetched("0.04")))).isEmpty();
  }

  @Test
  @DisplayName("긴 소수를 저장 자리(8)로 반올림해 같으면 돌려주지 않는다")
  void sameAfterRounding_Skipped() {
    givenStored("0.09464286");

    assertThat(changedRows(repository, List.of(fetched("0.0946428571")))).isEmpty();
  }

  @Test
  @DisplayName("바뀐 행마다 바꾸기 전 주당 금액(없던 배당은 빈 값), 저장된 배당은 받은 기간으로 한 번만 조회")
  void changes_KeepPreviousAmount() {
    LocalDate newExDate = EX_DATE.plusMonths(3);
    givenStored("0.04000000");

    List<DividendMerge.Change> changes = DividendMerge.merge(repository, List.of(fetched("0.004"),
      DividendDto.builder().symbol(SYMBOL).exDate(newExDate).amount(new BigDecimal("0.01")).currency("USD").build()),
      FROM, TO).changes();

    assertThat(changes).extracting(change -> change.row().getExDate(), DividendMerge.Change::before)
      .containsExactly(org.assertj.core.groups.Tuple.tuple(EX_DATE, new BigDecimal("0.04000000")),
        org.assertj.core.groups.Tuple.tuple(newExDate, null));
    assertThat(changes.getFirst().row().getAmount()).isEqualByComparingTo("0.004");
    verify(repository).findBySymbolsAndDateRange(List.of(SYMBOL), EX_DATE.minusDays(4), newExDate.plusDays(4));
  }

  @Test
  @DisplayName("받은 배당이 없으면 저장된 배당을 읽지 않는다")
  void nothingFetched_NoQuery() {
    DividendMerge.Result result = DividendMerge.merge(repository, List.of(), FROM, TO);

    assertThat(result.changes()).isEmpty();
    assertThat(result.moved()).isEmpty();
    verifyNoInteractions(repository);
  }

  @Test
  @DisplayName("받은 목록에 없고 나흘 안에 받은 배당이 있는 저장된 배당은 배당락일이 옮겨진 것")
  void movedExDate_Returned() {
    LocalDate movedLater = EX_DATE.minusDays(1);
    LocalDate movedEarlier = EX_DATE.plusDays(4);
    given(repository.findBySymbolsAndDateRange(eq(List.of(SYMBOL)), any(), any()))
      .willReturn(List.of(storedOn(movedLater), storedOn(EX_DATE), storedOn(movedEarlier)));

    DividendMerge.Result result = DividendMerge.merge(repository, List.of(fetchedOn(EX_DATE)), FROM, TO);

    assertThat(result.moved()).extracting(Dividend::getExDate).containsExactly(movedLater, movedEarlier);
    assertThat(result.changes()).isEmpty();
  }

  @Test
  @DisplayName("받은 목록에 없어도 나흘 안에 받은 배당이 없으면 응답에서 빠진 것으로 보고 그대로 둔다")
  void missingWithoutNeighbor_Kept() {
    LocalDate next = EX_DATE.plusDays(14);
    given(repository.findBySymbolsAndDateRange(eq(List.of(SYMBOL)), any(), any()))
      .willReturn(List.of(storedOn(EX_DATE), storedOn(EX_DATE.plusDays(7)), storedOn(next)));

    assertThat(DividendMerge.merge(repository, List.of(fetchedOn(EX_DATE), fetchedOn(next)), FROM, TO).moved()).isEmpty();
  }

  @ParameterizedTest(name = "{0}일 간격 · 뒤 금액 {1} → 한 번으로 봄 {2}")
  @CsvSource({"1,0.04,true", "4,0.040000001,true", "5,0.04,false", "1,0.05,false"})
  @DisplayName("같은 금액이 나흘 안 두 날짜로 오면 뒤 날짜 하나만 남긴다")
  void repeatedDividend_KeepsLater(int days, String laterAmount, boolean repeated) {
    LocalDate later = EX_DATE.plusDays(days);

    List<Dividend> rows = changedRows(repository, List.of(
      DividendDto.builder().symbol(SYMBOL).exDate(later).amount(new BigDecimal(laterAmount)).currency("USD").build(),
      fetchedOn(EX_DATE)));

    assertThat(rows).extracting(Dividend::getExDate)
      .containsExactlyInAnyOrderElementsOf(repeated ? List.of(later) : List.of(EX_DATE, later));
  }

  @Test
  @DisplayName("이미 두 날짜로 저장된 같은 배당은 앞 날짜를 지울 배당으로 돌려준다")
  void repeatedDividend_StoredEarlierIsMoved() {
    LocalDate later = EX_DATE.plusDays(1);
    given(repository.findBySymbolsAndDateRange(eq(List.of(SYMBOL)), any(), any()))
      .willReturn(List.of(storedOn(EX_DATE), storedOn(later)));

    DividendMerge.Result result = DividendMerge.merge(repository, List.of(fetchedOn(EX_DATE), fetchedOn(later)), FROM, TO);

    assertThat(result.moved()).extracting(Dividend::getExDate).containsExactly(EX_DATE);
    assertThat(result.changes()).isEmpty();
  }

  @Test
  @DisplayName("같은 금액이 나흘 안쪽 간격으로 세 번 이상 이어지면 자주 주는 배당으로 보고 모두 남긴다")
  void frequentDividends_AllKept() {
    List<LocalDate> dates = List.of(EX_DATE, EX_DATE.plusDays(1), EX_DATE.plusDays(2), EX_DATE.plusDays(6));

    assertThat(changedRows(repository, dates.stream().map(DividendMergeTest::fetchedOn).toList()))
      .extracting(Dividend::getExDate).containsExactlyElementsOf(dates);
  }

  @Test
  @DisplayName("요청한 기간 밖의 저장된 배당은 조회하지 않는다")
  void outsideRequestedWindow_NotRead() {
    DividendMerge.merge(repository, List.of(fetchedOn(FROM.plusDays(1)), fetchedOn(TO)), FROM, TO);

    verify(repository).findBySymbolsAndDateRange(List.of(SYMBOL), FROM, TO);
  }
}
