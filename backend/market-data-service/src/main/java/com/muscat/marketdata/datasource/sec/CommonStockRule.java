package com.muscat.marketdata.datasource.sec;

import com.muscat.marketdata.datasource.sec.SecSharesClient.IssuerShares;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

// 발행사의 보통주 수로 시가총액을 매길 티커(SEC 티커 목록은 우선주 · 회사채 · 지수증권도 발행사 CIK 하나로 묶음)
public final class CommonStockRule {

  // 보통주가 상장돼 있지 않은 발행사(회사채 · 우선주 · 지수증권만 상장한 곳, 펀드 여럿을 한 CIK 로 묶은 신탁)
  private static final Set<Long> NO_COMMON_STOCK = Set.of(
    7323L,     // Entergy Arkansas
    41091L,    // Georgia Power
    66901L,    // Entergy Mississippi
    71508L,    // Entergy New Orleans
    312070L,   // Barclays Bank
    823277L,   // CHS
    1053092L,  // Credit Suisse
    1348952L,  // Entergy Louisiana
    1376986L,  // Tennessee Valley Authority
    1406234L,  // Brookfield Infrastructure Partners
    1412100L,  // Maiden Holdings
    1415311L,  // ProShares Trust II
    1479247L,  // United States Commodity Index Funds Trust
    1545772L,  // Brookfield Property Partners
    1793497L   // VS Trust
  );

  // 티커와 이름만으로 클래스가 드러나지 않는 보통주
  private static final Set<String> OTHER_CLASSES = Set.of("BBDO", "FISK", "FWONK", "GLIBK", "LLYVK", "OGCP");

  private static final Pattern CLASS_TICKER = Pattern.compile(".+-[ABCV]");
  private static final Pattern CLASS_NAME = Pattern.compile("- Class [A-Z]\\b");

  private CommonStockRule() {
  }

  // 목록의 첫 티커, 그 앞부분만으로 된 티커가 있으면 그쪽(유닛 TAVIU 보다 TAVI)
  static String primary(List<String> tickers) {
    String first = tickers.get(0);
    return tickers.stream().filter(first::startsWith).min(Comparator.comparingInt(String::length)).orElse(first);
  }

  // 대표 티커이거나 같은 회사의 다른 클래스 주식인지(name 은 없을 수 있음)
  public static boolean isCommonStock(IssuerShares issuer, String ticker, String name) {
    if (NO_COMMON_STOCK.contains(issuer.cik())) {
      return false;
    }
    return ticker.equals(issuer.primary())
      || OTHER_CLASSES.contains(ticker)
      || CLASS_TICKER.matcher(ticker).matches()
      || name != null && CLASS_NAME.matcher(name).find();
  }
}
