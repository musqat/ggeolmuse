package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.service.support.ListingReconciliation.Coverage;
import com.muscat.marketdata.domain.service.support.ListingReconciliation.Plan;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("상장 목록과 저장된 종목 견주기")
class ListingReconciliationTest {

  private static final LocalDate EARLIER = LocalDate.of(2025, 1, 2);

  private static Asset listed(String symbol, String name) {
    return Asset.builder().symbol(symbol).name(name).sourceName(name)
      .country("US").currency("USD").assetType("EQUITY").build();
  }

  private static Asset listed(String symbol) {
    return listed(symbol, symbol + " Inc");
  }

  @Test
  @DisplayName("관리자가 되살린 종목은 이름 규칙에 걸리거나 목록에 없어도 내리지 않고, 거른 목록에 있으면 다시 목록을 따른다")
  void restoredByAdmin() {
    Asset filtered = listed("PFF");
    filtered.deactivate(InactiveReason.NAME_RULE);
    Asset missing = listed("GONE");
    missing.delist(EARLIER);
    Asset kept = listed("BACK");
    kept.delist(EARLIER);
    List.of(filtered, missing, kept).forEach(Asset::restoreByAdmin);

    Plan plan = ListingReconciliation.plan(List.of(listed("BACK")), Set.of("BACK", "PFF"), true, List.of(filtered, missing, kept));

    assertThat(plan.coverage()).isEqualTo(Coverage.FULL);
    assertThat(plan.filtered()).isEmpty();
    assertThat(plan.missing()).isEmpty();
    plan.renames().forEach(ListingReconciliation.Rename::apply);
    assertThat(kept.isFromListing()).isTrue();
  }

  @Test
  @DisplayName("종목마다 바꿀 일을 하나씩 가르고 저장된 종목은 그대로 둔다")
  void plan() {
    Asset renamed = listed("CRCO", "Carolco Pictures");
    Asset missing = listed("BLFS");
    Asset filtered = listed("EVOXW");
    Asset relisted = listed("BACK");
    relisted.delist(EARLIER);
    Asset withoutCandles = listed("COLA");
    withoutCandles.delistForNoCandles(EARLIER);
    Asset removed = listed("GAPS");
    removed.deleteByAdmin(EARLIER);
    Asset manual = Asset.builder().symbol("005930.KS").name("삼성전자").country("KR").currency("KRW")
      .assetType("EQUITY").build();
    Asset index = Asset.builder().symbol("^GSPC").name("S&P 500").sourceName("S&P 500").country("US")
      .currency("USD").assetType(Asset.INDEX_TYPE).build();
    Asset newcomer = listed("NEWCO");
    List<Asset> kept = List.of(listed("CRCO", "YieldMax CRCO ETF"), listed("BACK"), listed("COLA"), listed("GAPS"),
      newcomer, listed("NEWCO"));

    Plan plan = ListingReconciliation.plan(kept, Set.of("CRCO", "BACK", "COLA", "GAPS", "NEWCO", "EVOXW"), true,
      List.of(renamed, missing, filtered, relisted, withoutCandles, removed, manual, index));

    assertThat(plan.renames()).extracting(ListingReconciliation.Rename::stored).containsExactly(renamed);
    assertThat(plan.missing()).containsExactly(missing);
    assertThat(plan.filtered()).containsExactly(filtered);
    assertThat(plan.relisted()).containsExactly(relisted);
    assertThat(plan.withoutCandles()).containsExactly(withoutCandles);
    assertThat(plan.newcomers()).containsExactly(newcomer);
    assertThat(plan.activeCount()).isEqualTo(4);
    assertThat(renamed.getName()).isEqualTo("Carolco Pictures");
    assertThat(missing.isListed()).isTrue();
    assertThat(relisted.getInactiveReason()).isEqualTo(InactiveReason.DELISTED);
  }

  @Test
  @DisplayName("상한 · 대체 목록이면 내릴 종목 없이 되살릴 종목만 고른다")
  void partialListing() {
    Asset relisted = listed("BACK");
    relisted.delist(EARLIER);

    Plan plan = ListingReconciliation.plan(List.of(listed("BACK")), Set.of("BACK"), false,
      List.of(listed("BLFS"), relisted));

    assertThat(plan.coverage()).isEqualTo(Coverage.PARTIAL);
    assertThat(plan.missing()).isEmpty();
    assertThat(plan.relisted()).containsExactly(relisted);
  }

  @Test
  @DisplayName("목록이 활성 종목의 절반이면 내리고 절반이 안 되면 내리지 않는다")
  void halfOfActive() {
    List<Asset> stored = List.of(listed("A"), listed("B"), listed("C"), listed("D"));

    Plan half = ListingReconciliation.plan(List.of(listed("A"), listed("B")), Set.of("A", "B"), true, stored);
    Plan less = ListingReconciliation.plan(List.of(listed("A")), Set.of("A"), true, stored);

    assertThat(half.coverage()).isEqualTo(Coverage.FULL);
    assertThat(half.missing()).extracting(Asset::getSymbol).containsExactly("C", "D");
    assertThat(less.coverage()).isEqualTo(Coverage.TOO_SHORT);
    assertThat(less.missing()).isEmpty();
  }
}
