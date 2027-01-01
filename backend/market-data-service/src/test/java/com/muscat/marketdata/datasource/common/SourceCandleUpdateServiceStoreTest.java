package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.common.enums.CandleSaveOutcome;
import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.repository.DividendRepository;
import com.muscat.marketdata.infra.kafka.DividendEventProducer;
import com.muscat.marketdata.infra.kafka.SplitEventProducer;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// 실제 트랜잭션 · Postgres 저장으로 본 종목 하나의 캔들 · 배당 저장
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("야후 캔들 · 배당 저장(실제 트랜잭션)")
class SourceCandleUpdateServiceStoreTest {

  private static final LocalDate FROM = LocalDate.of(2012, 1, 1);
  private static final LocalDate TO = LocalDate.of(2026, 11, 2);
  // NUMERIC(24,8) 도 넘는 값(10^16 이상)
  private static final BigDecimal TOO_LARGE = new BigDecimal("100000000000000000");

  @Autowired
  private SourceCandleUpdateService service;

  @Autowired
  private DividendRepository dividendRepository;

  @Autowired
  private CandleRepository candleRepository;

  @MockitoBean
  private MarketDataProvider.DividendSource dividendSource;

  @MockitoBean
  private MarketDataProvider.CandleSource candleSource;

  @MockitoBean
  private DividendEventProducer dividendEventProducer;

  @MockitoBean
  private AssetEventPort assetEventPort;

  @MockitoBean
  private SplitEventProducer splitEventProducer;

  @AfterEach
  void tearDown() {
    dividendRepository.deleteAll();
    candleRepository.deleteAll();
  }

  @Test
  @DisplayName("배당 저장이 실패해도 예외를 밖으로 내지 않고 0 을 돌려준다")
  void dividendFailureStaysInside() {
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(LocalDate.of(2012, 12, 27), TOO_LARGE)));

    assertThat(service.saveDividends("WHLR", FROM, TO)).isZero();
    assertThat(dividendRepository.findAll()).isEmpty();
  }

  @Test
  @DisplayName("캔들 저장이 실패해도 예외를 밖으로 내지 않고 저장 실패로 돌려준다")
  void candleFailureStaysInside() {
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any()))
      .willReturn(List.of(candle(LocalDate.of(2012, 12, 27), TOO_LARGE)));

    assertThat(service.saveCandles("WHLR", FROM, TO)).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.STORE_FAILED));
    assertThat(candleRepository.findAll()).isEmpty();
  }

  @Test
  @DisplayName("역분할로 조정된 10^11 넘는 배당도 저장한다")
  void storesHugeAdjustedDividend() {
    BigDecimal adjusted = new BigDecimal("921773280000");
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(LocalDate.of(2012, 12, 27), adjusted)));

    assertThat(service.saveDividends("WHLR", FROM, TO)).isEqualTo(1);
    assertThat(dividendRepository.findAll()).singleElement()
      .satisfies(d -> assertThat(d.getAmount()).isEqualByComparingTo(adjusted));
  }

  @Test
  @DisplayName("캔들 · 배당은 외부에서 받는 동안 트랜잭션을 열지 않는다")
  void fetchesOutsideTransaction() {
    List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any())).willAnswer(invocation -> {
      inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
      return List.of(candle(LocalDate.of(2026, 11, 2), BigDecimal.TEN));
    });
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any())).willAnswer(invocation -> {
      inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
      return List.of(dividend(LocalDate.of(2026, 10, 1), BigDecimal.ONE));
    });

    assertThat(service.saveBoth("WHLR", FROM, TO)).isEqualTo(2);

    assertThat(inTransaction).containsExactly(false, false);
    assertThat(candleRepository.findAll()).hasSize(1);
    assertThat(dividendRepository.findAll()).hasSize(1);
  }

  @Test
  @DisplayName("받은 봉에 분할이 있으면 분할 기준 배당도 트랜잭션 밖에서 받아 캔들과 같이 저장한다")
  void splitDividendsFetchedOutsideTransaction() {
    List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
    Candle split = Candle.builder().symbol("WHLR").date(LocalDate.of(2026, 11, 2)).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN)
      .adjustedClose(BigDecimal.TEN).volume(1L).splitCoefficient(new BigDecimal("2")).build();
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any())).willAnswer(invocation -> {
      inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
      return List.of(candle(LocalDate.of(2026, 10, 30), new BigDecimal("20")), split);
    });
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any())).willAnswer(invocation -> {
      inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
      return List.of(dividend(LocalDate.of(2026, 10, 1), new BigDecimal("0.5")));
    });

    assertThat(service.saveCandles("WHLR", FROM, TO)).isEqualTo(CandleSave.saved(2));

    assertThat(inTransaction).containsExactly(false, false);
    assertThat(dividendRepository.findAll()).singleElement()
      .satisfies(d -> assertThat(d.getAmount()).isEqualByComparingTo("0.5"));
  }

  @Test
  @DisplayName("공급원이 배당락일을 하루 옮기면 옛 날짜의 배당을 지우고 두 날짜 모두 배당 이벤트로 알린다")
  void movedExDateReplacesOldRow() {
    LocalDate oldDate = LocalDate.of(2026, 6, 19);
    LocalDate newDate = LocalDate.of(2026, 6, 22);
    BigDecimal amount = new BigDecimal("0.22");
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(LocalDate.of(2026, 3, 20), amount), dividend(oldDate, amount)))
      .willReturn(List.of(dividend(LocalDate.of(2026, 3, 20), amount), dividend(newDate, amount)));
    service.saveDividends("WHLR", FROM, TO);
    clearInvocations(dividendEventProducer);

    assertThat(service.saveDividends("WHLR", FROM, TO)).isEqualTo(2);

    assertThat(dividendRepository.findAll()).extracting(Dividend::getExDate)
      .containsExactlyInAnyOrder(LocalDate.of(2026, 3, 20), newDate);
    verify(dividendEventProducer, times(2)).publishBatch(argThat(rows ->
      rows.stream().map(Dividend::getExDate).toList().equals(List.of(newDate, oldDate))));
  }

  @Test
  @DisplayName("배당 이벤트를 한 번은 커밋 뒤에 보내 받는 쪽이 새 배당을 읽는다")
  void dividendEventSentAfterCommit() {
    List<Boolean> committed = new CopyOnWriteArrayList<>();
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(LocalDate.of(2026, 6, 19), BigDecimal.ONE)));
    willAnswer(invocation -> committed.add(CompletableFuture.supplyAsync(() -> dividendRepository.count() == 1).join()))
      .given(dividendEventProducer).publishBatch(any());

    assertThat(service.saveDividends("WHLR", FROM, TO)).isEqualTo(1);

    assertThat(committed).containsExactly(false, true);
  }

  @Test
  @DisplayName("옮겨진 배당 이벤트를 브로커가 받지 못하면 옛 배당을 되돌린다")
  void movedExDatePublishFailureRollsBack() {
    LocalDate oldDate = LocalDate.of(2026, 6, 19);
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(oldDate, BigDecimal.ONE)))
      .willReturn(List.of(dividend(LocalDate.of(2026, 6, 22), BigDecimal.ONE)));
    service.saveDividends("WHLR", FROM, TO);
    willThrow(new MarketDataException(MarketDataResponse.EVENT_PUBLISH_FAILED)).given(dividendEventProducer).publishBatch(any());

    assertThat(service.saveDividends("WHLR", FROM, TO)).isZero();

    assertThat(dividendRepository.findAll()).extracting(Dividend::getExDate).containsExactly(oldDate);
  }

  @Test
  @DisplayName("새 분할과 같이 받은 배당에서도 옮겨진 옛 날짜의 배당을 지운다")
  void splitDividendsDropMovedExDate() {
    LocalDate oldDate = LocalDate.of(2026, 6, 19);
    LocalDate newDate = LocalDate.of(2026, 6, 22);
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(oldDate, BigDecimal.ONE)))
      .willReturn(List.of(dividend(newDate, new BigDecimal("0.5"))));
    service.saveDividends("WHLR", FROM, TO);
    Candle split = Candle.builder().symbol("WHLR").date(LocalDate.of(2026, 11, 2)).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN)
      .adjustedClose(BigDecimal.TEN).volume(1L).splitCoefficient(new BigDecimal("2")).build();
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any())).willReturn(List.of(split));

    assertThat(service.saveCandles("WHLR", FROM, TO)).isEqualTo(CandleSave.saved(1));

    assertThat(dividendRepository.findAll()).extracting(Dividend::getExDate).containsExactly(newDate);
  }

  @Test
  @DisplayName("분할 기준 배당 공시를 브로커가 받지 못하면 캔들 · 배당 저장을 되돌려 다음 수집이 다시 받는다")
  void splitDividendPublishFailureRollsBack() {
    Candle split = Candle.builder().symbol("WHLR").date(LocalDate.of(2026, 11, 2)).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN)
      .adjustedClose(BigDecimal.TEN).volume(1L).splitCoefficient(new BigDecimal("2")).build();
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any()))
      .willReturn(List.of(candle(LocalDate.of(2026, 10, 30), new BigDecimal("20")), split));
    given(dividendSource.fetchDividends(eq("WHLR"), any(), any()))
      .willReturn(List.of(dividend(LocalDate.of(2026, 10, 1), new BigDecimal("0.5"))));
    willThrow(new MarketDataException(MarketDataResponse.EVENT_PUBLISH_FAILED)).given(dividendEventProducer).publishBatch(any());

    assertThat(service.saveCandles("WHLR", FROM, TO)).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.STORE_FAILED));

    assertThat(candleRepository.findAll()).isEmpty();
    assertThat(dividendRepository.findAll()).isEmpty();
  }

  @Test
  @DisplayName("전 기간을 받으면 긴 빈 구간 앞에 남은 옛 회사의 일봉 · 배당을 지운다")
  void fullHistoryDropsOldCompanyRows() {
    LocalDate listed = LocalDate.of(2026, 2, 4);
    candleRepository.save(candle(LocalDate.of(2007, 5, 10), BigDecimal.TEN));
    candleRepository.save(candle(LocalDate.of(2015, 3, 9), BigDecimal.ONE));
    dividendRepository.save(Dividend.builder().symbol("WHLR").exDate(LocalDate.of(2012, 6, 1))
      .amount(BigDecimal.ONE).currency("USD").build());
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any()))
      .willReturn(List.of(candle(listed, new BigDecimal("25")), candle(listed.plusDays(1), new BigDecimal("26"))));

    assertThat(service.saveCandles("WHLR", LocalDate.of(1970, 1, 1), TO)).isEqualTo(CandleSave.saved(2));

    assertThat(candleRepository.findAll()).extracting(Candle::getDate)
      .containsExactlyInAnyOrder(listed, listed.plusDays(1));
    assertThat(dividendRepository.findAll()).isEmpty();
  }

  @Test
  @DisplayName("상장 첫날 봉이 공급원에서 빠져도 빈 구간 앞의 옛 회사 일봉 · 배당만 지운다")
  void fullHistoryDropsOldCompanyRowsBeforeAdjacentBar() {
    LocalDate listed = LocalDate.of(2026, 2, 3);
    candleRepository.save(candle(listed.minusDays(117), BigDecimal.ONE));
    candleRepository.save(candle(listed, new BigDecimal("24")));
    dividendRepository.save(Dividend.builder().symbol("WHLR").exDate(LocalDate.of(2012, 6, 1))
      .amount(BigDecimal.ONE).currency("USD").build());
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any()))
      .willReturn(List.of(candle(listed.plusDays(1), new BigDecimal("25"))));

    assertThat(service.saveCandles("WHLR", LocalDate.of(1970, 1, 1), TO)).isEqualTo(CandleSave.saved(1));

    assertThat(candleRepository.findAll()).extracting(Candle::getDate)
      .containsExactlyInAnyOrder(listed, listed.plusDays(1));
    assertThat(dividendRepository.findAll()).isEmpty();
  }

  @Test
  @DisplayName("공급원이 주지 않는 앞쪽 봉 · 배당도 새 병합 비율로 맞추고 거래량은 나눈다")
  void fullHistoryScalesRowsBeforeFirstFetchedBar() {
    LocalDate first = LocalDate.of(2026, 2, 4);
    BigDecimal before = new BigDecimal("2");
    candleRepository.save(Candle.builder().symbol("WHLR").date(first.minusDays(1)).currency("USD")
      .open(before).high(before).low(before).close(before).adjustedClose(before).volume(1000L).build());
    candleRepository.save(candle(first, new BigDecimal("3")));
    dividendRepository.save(Dividend.builder().symbol("WHLR").exDate(first.minusDays(1))
      .amount(new BigDecimal("0.05")).currency("USD").build());
    given(candleSource.fetchDailyAdjusted(eq("WHLR"), any(), any()))
      .willReturn(List.of(candle(first, new BigDecimal("30"))));

    assertThat(service.saveCandles("WHLR", LocalDate.of(1970, 1, 1), TO)).isEqualTo(CandleSave.saved(1));

    assertThat(candleRepository.findAll()).filteredOn(c -> c.getDate().isBefore(first)).singleElement().satisfies(c -> {
      assertThat(List.of(c.getOpen(), c.getHigh(), c.getLow(), c.getClose(), c.getAdjustedClose()))
        .allSatisfy(price -> assertThat(price).isEqualByComparingTo("20"));
      assertThat(c.getVolume()).isEqualTo(100L);
    });
    assertThat(dividendRepository.findAll()).singleElement()
      .satisfies(d -> assertThat(d.getAmount()).isEqualByComparingTo("0.5"));
  }

  private static DividendDto dividend(LocalDate exDate, BigDecimal amount) {
    return DividendDto.builder().symbol("WHLR").exDate(exDate).amount(amount).build();
  }

  private static Candle candle(LocalDate date, BigDecimal close) {
    return Candle.builder().symbol("WHLR").date(date).currency("USD")
      .open(close).high(close).low(close).close(close).adjustedClose(close).volume(1L).build();
  }
}
