package com.muscat.marketdata.datasource.common;


import com.muscat.marketdata.datasource.common.MarketDataProvider.ListingSource;
import com.muscat.marketdata.domain.entity.Asset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// 상장 종목 목록을 받아 거르는 곳(출처는 ListingSource)
@Slf4j
@Component
@RequiredArgsConstructor
public class SymbolCatalog {

  // 티커에 쓰는 글자(CAPTW(EXP20260807) 처럼 만기 표기가 든 줄은 야후에서도 404)
  private static final Pattern TICKER = Pattern.compile("[A-Za-z0-9.^/-]+");

  // 거래소 테스트 종목(이름이 빈 줄이 많아 기호로 거름, ETF 인 TEST 는 앞 글자가 없어 안 걸림)
  private static final Pattern TEST_ISSUE_SYMBOL = Pattern.compile("[A-Z]TEST(-[A-Z])?|ZTST|Z[A-Z]ZZT");

  // 보통주가 아닌 기호 꼴(우선주 -P- · -P · /, 워런트 -WS, 유닛 -U · -UN, 발행 · 분배 전 거래 -W · -WD)
  private static final Pattern NON_COMMON_SYMBOL = Pattern.compile(".*(-P-|/).*|.*-(W|WS|WD|U|UN|P)|.*-WS-.*");

  // 기호가 평범한 테스트 종목(CBO · CBX · IGZ · ZVV · ZBZX)은 이름으로 거름
  private static final String TEST_ISSUE_NAMES = "listed test,test stock";

  private final ListingSource listingSource;
  private final BundledSymbolSource bundledSource;

  // 목록 API 가 비어 있을 때 이미지에 든 CSV 로 대체할지(로컬 · E2E 에서만 켬)
  @Value("${marketdata.symbol-listing.csv-fallback:false}")
  private boolean csvFallback;

  // 보통주가 아닌 종목(워런트 · 유닛 · 권리 · 우선주 · 채권)을 거를 이름 낱말(티커 접미사 W · WS 는 LOW · GLW 도 잡아 안 씀)
  public static final String DEFAULT_EXCLUDE_NAME_PATTERNS =
    "warrant,unit,right,preferred stock,preferred share,preferred securities,depositary shares series,notes due";

  // 우선주에 투자하는 상장 펀드(이름이 Fund 로 끝남, 그 펀드의 우선주는 뒤에 종류가 더 적힘)
  private static final Pattern FUND_NAME = Pattern.compile("(?i).*\\bfund( inc\\.?)?\\s*");

  @Value("${marketdata.symbol-loader.exclude-name-patterns:" + DEFAULT_EXCLUDE_NAME_PATTERNS + "}")
  private String excludeNamePatterns;

  // asset.symbol 칸 길이(넘는 심볼은 INSERT 실패)
  @Value("${marketdata.constants.database.symbol-max-length:16}")
  private int symbolMaxLength;

  // 상장 목록 조회 결과(listedSymbols 는 거르기 전 심볼, complete 는 상한 · 대체 없이 받은 목록인지)
  public record Listing(List<Asset> assets, Set<String> listedSymbols, boolean complete) {
  }

  private static final Listing EMPTY = new Listing(List.of(), Set.of(), false);

  public List<Asset> fetchAll() {
    return fetchListing().assets();
  }

  // 중복 · 저장 못 할 심볼 · 테스트 종목 · 보통주 아닌 것을 거름
  // 실패하면 빈 목록(일부만 받으면 나머지가 상장폐지처럼 보임)
  public Listing fetchListing() {
    List<Asset> fetched;

    try {
      fetched = listingSource.fetch();
    } catch (Exception e) {
      log.error("[종목목록] 조회 실패", e);
      return EMPTY;
    }

    boolean complete = !listingSource.isCapped();

    if (fetched == null || fetched.isEmpty()) {
      if (!csvFallback) {
        log.warn("[종목목록] 목록이 비어 있다. 출처나 API 키를 확인할 것");
        return EMPTY;
      }

      fetched = bundledSource.fetch();
      complete = false;
      log.warn("[종목목록] 목록이 비어 번들 CSV 로 대체한다: {}개", fetched.size());

      if (fetched.isEmpty()) {
        return EMPTY;
      }
    }

    List<Asset> deduped = dedupeBySymbol(fetched);
    List<Asset> storable = excludeUnstorableSymbols(deduped);
    List<Asset> real = excludeTestIssues(storable);
    List<Asset> kept = excludeNonCommonStock(real);

    log.info("[종목목록] 조회 {}개 -> 중복 제거 {}개 -> 최종 {}개",
      fetched.size(), deduped.size(), kept.size());

    Set<String> listed = fetched.stream()
      .map(Asset::getSymbol)
      .collect(Collectors.toSet());

    return new Listing(kept, listed, complete);
  }

  private List<Asset> dedupeBySymbol(List<Asset> assets) {
    return new ArrayList<>(
      assets.stream()
        .filter(a -> a.getSymbol() != null && !a.getSymbol().isBlank())
        .collect(Collectors.toMap(
          Asset::getSymbol,
          a -> a,
          (first, dup) -> first,
          LinkedHashMap::new))
        .values());
  }

  // 칸 길이를 넘거나 티커에 안 쓰는 글자가 든 심볼을 뺌
  // 이름이 어긋난 줄도 있어(CAPTW(EXP20260807) → Abcam plc) 이름 필터와 따로 봄
  List<Asset> excludeUnstorableSymbols(List<Asset> assets) {
    List<String> dropped = new ArrayList<>();
    List<Asset> kept = assets.stream()
      .filter(a -> {
        String symbol = a.getSymbol();
        boolean storable = symbol.length() <= symbolMaxLength && TICKER.matcher(symbol).matches();
        if (!storable) {
          dropped.add(symbol);
        }
        return storable;
      })
      .toList();

    if (!dropped.isEmpty()) {
      log.info("[종목목록] 저장할 수 없는 심볼 제외: {}개 {}", dropped.size(), dropped);
    }

    return kept;
  }

  List<Asset> excludeTestIssues(List<Asset> assets) {
    List<Asset> bySymbol = assets.stream()
      .filter(a -> !TEST_ISSUE_SYMBOL.matcher(a.getSymbol()).matches())
      .toList();
    List<Asset> kept = excludeByNamePatterns(bySymbol, TEST_ISSUE_NAMES);

    int removed = assets.size() - kept.size();
    if (removed > 0) {
      log.info("[종목목록] 거래소 테스트 종목 제외: {}개", removed);
    }

    return kept;
  }

  // 보통주가 아닌 종목 제외(ETF 는 남김, 만료 없이 주식처럼 거래)
  List<Asset> excludeNonCommonStock(List<Asset> assets) {
    Set<String> passed = excludeByNamePatterns(assets, excludeNamePatterns).stream()
      .map(Asset::getSymbol)
      .collect(Collectors.toSet());
    List<Asset> kept = assets.stream()
      .filter(a -> passed.contains(a.getSymbol()) || a.getName() != null && FUND_NAME.matcher(a.getName()).matches())
      .filter(a -> !NON_COMMON_SYMBOL.matcher(a.getSymbol()).matches())
      .toList();

    int removed = assets.size() - kept.size();
    if (removed > 0) {
      log.info("[종목목록] 보통주가 아닌 종목 제외: {}개", removed);
    }

    return kept;
  }

  // 이름에 패턴(쉼표 구분)이 낱말로 든 종목 제외(ETF 는 남김)
  public static List<Asset> excludeByNamePatterns(List<Asset> assets, String patternsCsv) {
    if (patternsCsv == null) {
      return assets;
    }
    List<Pattern> patterns = Arrays.stream(patternsCsv.split(","))
      .map(p -> p.strip().toLowerCase())
      .filter(p -> !p.isBlank())
      .map(p -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(p) + "s?(?![a-z0-9])"))
      .toList();

    if (patterns.isEmpty()) {
      return assets;
    }

    return assets.stream()
      .filter(a -> {
        if ("ETF".equals(a.getAssetType())) {
          return true;
        }
        String name = a.getName();
        if (name == null) {
          return true;   // 이름이 없으면 판단 근거가 없어 남김
        }
        String lower = name.toLowerCase();
        return patterns.stream().noneMatch(p -> p.matcher(lower).find());
      })
      .toList();
  }
}
