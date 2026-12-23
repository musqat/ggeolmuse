package com.muscat.marketdata.domain.entity;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.common.enums.InactiveReason;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("종목 상태 규칙")
class AssetTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);
  private static final LocalDate EARLIER = LocalDate.of(2026, 11, 1);

  private static Asset asset() {
    return Asset.builder().symbol("AAPL").name("Apple Inc").sourceName("Apple Inc")
      .country("US").currency("USD").assetType("EQUITY").build();
  }

  static Stream<Arguments> closings() {
    return Stream.of(
      Arguments.of("상장 중", (Consumer<Asset>) a -> { }, false),
      Arguments.of("상장폐지", (Consumer<Asset>) a -> a.delist(EARLIER), true),
      Arguments.of("관리자 삭제", (Consumer<Asset>) a -> a.deleteByAdmin(EARLIER), false),
      Arguments.of("일봉 끊김", (Consumer<Asset>) a -> a.delistForNoCandles(EARLIER), false),
      Arguments.of("폐지일 없는 비활성", (Consumer<Asset>) a -> a.deactivate(InactiveReason.LOW_VOLUME), false));
  }

  @ParameterizedTest(name = "{0} → {2}")
  @MethodSource("closings")
  @DisplayName("목록에 다시 나오면 되살릴 종목은 상장폐지로 내린 종목뿐이다")
  void relistable(String name, Consumer<Asset> close, boolean expected) {
    Asset asset = asset();
    close.accept(asset);

    assertThat(asset.isRelistable()).isEqualTo(expected);
  }

  @ParameterizedTest(name = "마지막 일봉 {0} → {1}")
  @CsvSource({"2026-11-23,true", "2026-11-24,false", "2026-12-23,false"})
  @DisplayName("마지막 일봉 뒤 30일이 지나야 일봉이 끊긴 종목이다")
  void staleCandles(LocalDate latest, boolean expected) {
    Asset asset = asset();
    asset.updateLatestClose(BigDecimal.TEN, latest);

    assertThat(asset.hasStaleCandles(TODAY)).isEqualTo(expected);
  }

  @Test
  @DisplayName("일봉이 없던 종목과 이미 내린 종목은 일봉이 끊긴 종목이 아니다")
  void notStale() {
    Asset closed = asset();
    closed.updateLatestClose(BigDecimal.TEN, EARLIER);
    closed.delist(EARLIER);

    assertThat(asset().hasStaleCandles(TODAY)).isFalse();
    assertThat(closed.hasStaleCandles(TODAY)).isFalse();
  }

  @ParameterizedTest(name = "들어온 일봉 {0} → {1}")
  @CsvSource({"2026-11-23,false", "2026-11-24,true"})
  @DisplayName("일봉 끊김으로 내린 종목은 30일 안의 일봉이 들어오면 되살아난다")
  void revive(LocalDate candleDate, boolean expected) {
    Asset asset = asset();
    asset.delistForNoCandles(EARLIER);

    assertThat(asset.reviveByCandle(candleDate, TODAY)).isEqualTo(expected);
    assertThat(asset.isListed()).isEqualTo(expected);
    assertThat(asset.getDelistedDate()).isEqualTo(expected ? null : EARLIER);
  }

  @Test
  @DisplayName("다른 까닭으로 내린 종목은 일봉이 들어와도 되살아나지 않는다")
  void reviveOnlyNoCandles() {
    Asset asset = asset();
    asset.deleteByAdmin(EARLIER);

    assertThat(asset.reviveByCandle(TODAY, TODAY)).isFalse();
    assertThat(asset.getInactiveReason()).isEqualTo(InactiveReason.ADMIN_DELETED);
  }

  @Test
  @DisplayName("저장된 날짜보다 오래된 일봉은 최신 종가를 바꾸지 않는다")
  void latestClose() {
    Asset asset = asset();

    assertThat(asset.updateLatestClose(new BigDecimal("10"), EARLIER)).isTrue();
    assertThat(asset.updateLatestClose(new BigDecimal("11"), EARLIER)).isTrue();
    assertThat(asset.updateLatestClose(new BigDecimal("9"), EARLIER.minusDays(1))).isFalse();
    assertThat(asset.getLatestClose()).isEqualByComparingTo("11");
    assertThat(asset.getLatestDate()).isEqualTo(EARLIER);
  }
}
