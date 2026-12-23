package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.domain.entity.Asset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

// 상장 목록과 저장된 종목을 견주어 바꿀 종목을 가름(저장 · 발행 없음)
public final class ListingReconciliation {

  // 상장폐지 판정에 쓸 수 있는 목록인지(PARTIAL 은 상한 · 대체 목록, TOO_SHORT 는 활성 종목의 절반 미만)
  public enum Coverage { FULL, PARTIAL, TOO_SHORT }

  // 목록 이름이 바뀐 종목과 그 목록 줄
  public record Rename(Asset stored, Asset listed) {

    // 이름을 바꿨으면 true
    public boolean apply() {
      return stored.followListing(listed.getName(), listed.getAssetType());
    }
  }

  /**
   * @param renames        목록 이름이 바뀐 종목
   * @param missing        거르기 전 목록에도 없는 활성 종목
   * @param filtered       목록에는 있지만 이름 규칙에 걸린 활성 종목
   * @param relisted       상장폐지로 내렸다가 목록에 다시 나온 종목
   * @param withoutCandles 일봉이 끊겨 내렸지만 목록에 있는 종목
   * @param newcomers      저장된 적 없는 종목
   * @param activeCount    지수를 뺀 활성 종목 수
   */
  public record Plan(List<Rename> renames, Coverage coverage, List<Asset> missing, List<Asset> filtered,
                     List<Asset> relisted, List<Asset> withoutCandles, List<Asset> newcomers, int activeCount) {
  }

  private ListingReconciliation() {
  }

  // kept 는 이름 규칙까지 거른 목록, listedSymbols 는 거르기 전 심볼
  public static Plan plan(List<Asset> kept, Set<String> listedSymbols, boolean complete, List<Asset> stored) {
    Map<String, Asset> known = stored.stream()
      .collect(Collectors.toMap(Asset::getSymbol, a -> a, (first, dup) -> first));
    Set<String> keptSymbols = kept.stream().map(Asset::getSymbol).collect(Collectors.toSet());

    List<Rename> renames = kept.stream()
      .filter(a -> known.containsKey(a.getSymbol()))
      .map(a -> new Rename(known.get(a.getSymbol()), a))
      .filter(r -> r.stored().isRenamedInListing(r.listed().getName()))
      .toList();

    List<Asset> active = stored.stream().filter(a -> a.isListed() && !a.isIndex()).toList();
    Coverage coverage = coverage(listedSymbols.size(), complete, active.size());
    // 상장 목록에서 온 활성 종목만 내릴 대상
    List<Asset> closable = coverage == Coverage.FULL
      ? active.stream().filter(a -> a.isFromListing() && !keptSymbols.contains(a.getSymbol())).toList()
      : List.of();
    Map<Boolean, List<Asset>> byListed = closable.stream()
      .collect(Collectors.partitioningBy(a -> listedSymbols.contains(a.getSymbol())));

    // 목록에 두 번 나온 심볼은 한 번만
    Set<String> seen = new HashSet<>(known.keySet());
    return new Plan(
      renames,
      coverage,
      byListed.get(false),
      byListed.get(true),
      stored.stream().filter(a -> a.isRelistable() && keptSymbols.contains(a.getSymbol())).toList(),
      stored.stream().filter(a -> a.isClosedForNoCandles() && keptSymbols.contains(a.getSymbol())).toList(),
      kept.stream().filter(a -> seen.add(a.getSymbol())).toList(),
      active.size());
  }

  private static Coverage coverage(int listedCount, boolean complete, int activeCount) {
    if (!complete) {
      return Coverage.PARTIAL;
    }
    return listedCount < activeCount * 0.5 ? Coverage.TOO_SHORT : Coverage.FULL;
  }
}
