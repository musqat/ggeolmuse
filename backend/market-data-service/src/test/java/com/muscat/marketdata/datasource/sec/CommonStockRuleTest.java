package com.muscat.marketdata.datasource.sec;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.datasource.sec.SecSharesClient.IssuerShares;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("발행사 주식 수로 시가총액을 매길 티커")
class CommonStockRuleTest {

  @ParameterizedTest(name = "{1} (대표 {0})")
  @DisplayName("대표 티커와 다른 클래스 주식은 보통주")
  @CsvSource({
    "DB, DB, Deutsche Bank AG",
    "AAPL, AAPL,",
    "GOOG, GOOGL, Alphabet Inc - Class A",
    "BRK-B, BRK-A,",
    "PBR, PBR-A, Petroleo Brasileiro S.A. Petrobras",
    "MKC, MKC-V, McCormick & Co. Inc",
    "FWONA, FWONK, Liberty Media Corp Series C",
    "BBD, BBDO, Banco Bradesco S.A."
  })
  void common(String primary, String ticker, String name) {
    assertThat(CommonStockRule.isCommonStock(new IssuerShares(1, primary, 100, null), ticker, name)).isTrue();
  }

  @ParameterizedTest(name = "{1} (대표 {0})")
  @DisplayName("이름이 발행사와 같아도 대표도 클래스도 아닌 티커는 보통주가 아님")
  @CsvSource({
    "DB, DGP, Deutsche Bank AG London",
    "T, TBB, AT&T Inc",
    "CMCSA, CCZ, Comcast Corp",
    "HBAN, HBANL, Huntington Bancshares Inc",
    "JPM, VYLD,",
    "GAB, GAB-PH, Gabelli Equity Trust Inc",
    "DJT, DJT-WS, Trump Media & Technology Group Corp",
    "YCY, YCY-U, AA Mission Acquisition Corp II"
  })
  void notCommon(String primary, String ticker, String name) {
    assertThat(CommonStockRule.isCommonStock(new IssuerShares(1, primary, 100, null), ticker, name)).isFalse();
  }

  @Test
  @DisplayName("보통주가 상장돼 있지 않은 발행사는 대표 티커도 보통주가 아님")
  void issuerWithoutCommonStock() {
    assertThat(CommonStockRule.isCommonStock(new IssuerShares(312070, "ATMP", 100, null), "ATMP", "iPath Select MLP ETN")).isFalse();
  }

  @Test
  @DisplayName("대표 티커는 목록의 첫 티커이고, 그 앞부분만으로 된 티커가 있으면 그쪽")
  void primary() {
    assertThat(CommonStockRule.primary(List.of("T", "TBB", "T-PA"))).isEqualTo("T");
    assertThat(CommonStockRule.primary(List.of("CMCSA", "CCZ"))).isEqualTo("CMCSA");
    assertThat(CommonStockRule.primary(List.of("TAVIU", "TAVI", "TAVIR"))).isEqualTo("TAVI");
  }
}
