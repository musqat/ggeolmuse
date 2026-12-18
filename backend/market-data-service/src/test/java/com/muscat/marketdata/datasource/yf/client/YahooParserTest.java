package com.muscat.marketdata.datasource.yf.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.YahooFinanceException;
import com.muscat.marketdata.domain.dto.CandleDto;
import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Asset;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("YahooParser 단위 테스트")
class YahooParserTest {

  private static final String SYMBOL = "AAPL";

  // 2024-09-16 / 09-17 / 09-18 UTC 자정
  private static final long TS_0916 = 1726444800L;
  private static final long TS_0917 = 1726531200L;
  private static final long TS_0918 = 1726617600L;

  private static final LocalDate D_0916 = LocalDate.of(2024, 9, 16);
  private static final LocalDate D_0917 = LocalDate.of(2024, 9, 17);
  private static final LocalDate D_0918 = LocalDate.of(2024, 9, 18);

  private YahooParser parser;

  @BeforeEach
  void setUp() {
    parser = new YahooParser();
  }

  private static final String CHART_JSON = """
    {
      "chart": {
        "result": [{
          "meta": { "symbol": "AAPL", "currency": "USD" },
          "timestamp": [1726444800, 1726531200, 1726617600],
          "indicators": {
            "quote": [{
              "open":   [216.54, 215.75, 217.55],
              "high":   [217.22, 216.90, 222.71],
              "low":    [213.92, 214.50, 217.54],
              "close":  [216.32, 216.79, 220.69],
              "volume": [59357400, 45519300, 318679900]
            }],
            "adjclose": [{ "adjclose": [215.30, 215.77, 219.65] }]
          }
        }]
      }
    }
    """;

  @Nested
  @DisplayName("parseDailyAdjusted")
  class ParseDailyAdjusted {

    @Test
    @DisplayName("정상 응답이면 일봉 전체를 뽑는다")
    void 정상_파싱() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, SYMBOL, null, null);

      assertThat(result).hasSize(3);

      CandleDto first = result.get(0);
      assertThat(first.getSymbol()).isEqualTo(SYMBOL);
      assertThat(first.getDate()).isEqualTo(D_0916);
      assertThat(first.getOpen()).isEqualByComparingTo("216.54");
      assertThat(first.getHigh()).isEqualByComparingTo("217.22");
      assertThat(first.getLow()).isEqualByComparingTo("213.92");
      assertThat(first.getClose()).isEqualByComparingTo("216.32");
      assertThat(first.getAdjustedClose()).isEqualByComparingTo("215.30");
      assertThat(first.getVolume()).isEqualTo(59357400L);
      assertThat(first.getCurrency()).isEqualTo("USD");
    }

    @Test
    @DisplayName("epoch 를 UTC 기준 날짜로 바꾼다")
    void 날짜_변환() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, SYMBOL, null, null);

      assertThat(result).extracting(CandleDto::getDate)
        .containsExactly(D_0916, D_0917, D_0918);
    }

    @Test
    @DisplayName("adjclose 블록이 없으면 close 로 채운다")
    void adjclose_없음() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL", "currency": "USD" },
            "timestamp": [1726444800],
            "indicators": { "quote": [{
              "open": [216.54], "high": [217.22], "low": [213.92],
              "close": [216.32], "volume": [59357400]
            }] }
          }] }
        }
        """;

      List<CandleDto> result = parser.parseDailyAdjusted(json, SYMBOL, null, null);

      assertThat(result).hasSize(1);
      assertThat(result.get(0).getAdjustedClose()).isEqualByComparingTo("216.32");
    }

    @Test
    @DisplayName("종가가 비었거나 0 이하인 날은 캔들을 만들지 않는다")
    void 종가_없거나_0이하() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL", "currency": "USD" },
            "timestamp": [1726444800, 1726531200, 1726617600, 1726704000],
            "indicators": { "quote": [{
              "open": [1, 1, 1, 1], "high": [1, 1, 1, 1], "low": [1, 1, 1, 1],
              "close": [null, 0, -1.5, 220.69], "volume": [1, 1, 1, 1]
            }] }
          }] }
        }
        """;

      List<CandleDto> result = parser.parseDailyAdjusted(json, SYMBOL, null, null);

      assertThat(result).extracting(CandleDto::getDate).containsExactly(LocalDate.of(2024, 9, 19));
    }

    @Test
    @DisplayName("조정 종가가 0 이하면 종가로 채운다")
    void 조정종가_0이하() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AVZO", "currency": "USD" },
            "timestamp": [1726444800, 1726531200],
            "indicators": {
              "quote": [{
                "open": [15.51, 15.6], "high": [15.7, 15.8], "low": [15.11, 15.2],
                "close": [15.47, 15.55], "volume": [1, 1]
              }],
              "adjclose": [{ "adjclose": [-12.33, 0] }]
            }
          }] }
        }
        """;

      List<CandleDto> result = parser.parseDailyAdjusted(json, SYMBOL, null, null);

      assertThat(result).extracting(CandleDto::getAdjustedClose)
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(new BigDecimal("15.47"), new BigDecimal("15.55"));
    }

    @Test
    @DisplayName("배열 값이 null 인 자리는 필드도 null")
    void 값_null() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL", "currency": "USD" },
            "timestamp": [1726444800],
            "indicators": {
              "quote": [{
                "open": [null], "high": [217.22], "low": [213.92],
                "close": [216.32], "volume": [null]
              }],
              "adjclose": [{ "adjclose": [null] }]
            }
          }] }
        }
        """;

      CandleDto dto = parser.parseDailyAdjusted(json, SYMBOL, null, null).get(0);

      assertThat(dto.getOpen()).isNull();
      assertThat(dto.getVolume()).isNull();
      assertThat(dto.getHigh()).isEqualByComparingTo("217.22");
      // adjclose 가 null 이면 close 로 대체
      assertThat(dto.getAdjustedClose()).isEqualByComparingTo("216.32");
    }

    @Test
    @DisplayName("timestamp 가 null 인 건은 그 건 전체를 건너뛴다")
    void timestamp_null_스킵() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL", "currency": "USD" },
            "timestamp": [1726444800, null, 1726617600],
            "indicators": { "quote": [{
              "open": [1, 2, 3], "high": [1, 2, 3], "low": [1, 2, 3],
              "close": [1, 2, 3], "volume": [1, 2, 3]
            }] }
          }] }
        }
        """;

      List<CandleDto> result = parser.parseDailyAdjusted(json, SYMBOL, null, null);

      assertThat(result).extracting(CandleDto::getDate).containsExactly(D_0916, D_0918);
    }

    @Test
    @DisplayName("fromDate 이전은 뺀다")
    void from_필터() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, SYMBOL, D_0917, null);

      assertThat(result).extracting(CandleDto::getDate).containsExactly(D_0917, D_0918);
    }

    @Test
    @DisplayName("toDate 이후는 뺀다")
    void to_필터() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, SYMBOL, null, D_0917);

      assertThat(result).extracting(CandleDto::getDate).containsExactly(D_0916, D_0917);
    }

    @Test
    @DisplayName("경계일은 포함한다")
    void 경계_포함() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, SYMBOL, D_0916, D_0916);

      assertThat(result).extracting(CandleDto::getDate).containsExactly(D_0916);
    }

    @Test
    @DisplayName("범위가 데이터 밖이면 빈 리스트")
    void 범위_밖() {
      List<CandleDto> result = parser.parseDailyAdjusted(
        CHART_JSON, SYMBOL, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 31));

      assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("symbolOverride 가 meta.symbol 보다 우선")
    void symbol_override() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, "TSLA", null, null);

      assertThat(result).extracting(CandleDto::getSymbol).containsOnly("TSLA");
    }

    @Test
    @DisplayName("symbolOverride 가 null 이면 meta.symbol 을 쓴다")
    void symbol_meta_사용() {
      List<CandleDto> result = parser.parseDailyAdjusted(CHART_JSON, null, null, null);

      assertThat(result).extracting(CandleDto::getSymbol).containsOnly("AAPL");
    }

    @Test
    @DisplayName("currency 가 없으면 USD")
    void currency_기본값() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL" },
            "timestamp": [1726444800],
            "indicators": { "quote": [{
              "open": [1], "high": [1], "low": [1], "close": [1], "volume": [1]
            }] }
          }] }
        }
        """;

      CandleDto dto = parser.parseDailyAdjusted(json, SYMBOL, null, null).get(0);

      assertThat(dto.getCurrency()).isEqualTo("USD");
    }

    @Test
    @DisplayName("chart.result 가 비면 예외")
    void result_없음() {
      String json = """
        { "chart": { "result": [] } }
        """;

      assertThatThrownBy(() -> parser.parseDailyAdjusted(json, SYMBOL, null, null))
        .isInstanceOf(YahooFinanceException.class)
        .extracting("code").isEqualTo(MarketDataResponse.YAHOO_NO_DATA);
    }

    @Test
    @DisplayName("timestamp 가 없으면 예외")
    void timestamp_없음() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL" },
            "indicators": { "quote": [{ "close": [1] }] }
          }] }
        }
        """;

      assertThatThrownBy(() -> parser.parseDailyAdjusted(json, SYMBOL, null, null))
        .isInstanceOf(YahooFinanceException.class)
        .extracting("code").isEqualTo(MarketDataResponse.YAHOO_NO_DATA);
    }

    @Test
    @DisplayName("quote 가 없으면 예외")
    void quote_없음() {
      String json = """
        {
          "chart": { "result": [{
            "meta": { "symbol": "AAPL" },
            "timestamp": [1726444800],
            "indicators": {}
          }] }
        }
        """;

      assertThatThrownBy(() -> parser.parseDailyAdjusted(json, SYMBOL, null, null))
        .isInstanceOf(YahooFinanceException.class)
        .extracting("code").isEqualTo(MarketDataResponse.YAHOO_NO_DATA);
    }

    @Test
    @DisplayName("JSON 이 깨졌으면 YahooFinanceException 으로 감싼다")
    void 깨진_json() {
      assertThatThrownBy(() -> parser.parseDailyAdjusted("{ not json", SYMBOL, null, null))
        .isInstanceOf(YahooFinanceException.class)
        .extracting("code").isEqualTo(MarketDataResponse.YAHOO_RESPONSE_INVALID);
    }
  }

  @Nested
  @DisplayName("parseDividends")
  class ParseDividends {

    private static final String DIVIDEND_JSON = """
      {
        "chart": { "result": [{
          "meta": { "symbol": "AAPL" },
          "events": { "dividends": {
            "1726444800": { "amount": 0.25, "date": 1726444800 },
            "1726617600": { "amount": 0.26, "date": 1726617600 }
          } }
        }] }
      }
      """;

    @Test
    @DisplayName("배당 이벤트를 전부 뽑는다")
    void 정상_파싱() {
      List<DividendDto> result = parser.parseDividends(DIVIDEND_JSON, SYMBOL, null, null);

      assertThat(result).hasSize(2);
      assertThat(result).extracting(DividendDto::getExDate)
        .containsExactlyInAnyOrder(D_0916, D_0918);
    }

    @Test
    @DisplayName("symbol, currency, source 는 고정값으로 채운다")
    void 고정_필드() {
      DividendDto dto = parser.parseDividends(DIVIDEND_JSON, SYMBOL, null, null).get(0);

      assertThat(dto.getSymbol()).isEqualTo(SYMBOL);
      assertThat(dto.getCurrency()).isEqualTo("USD");
      assertThat(dto.getSource()).isEqualTo("Yahoo");
      assertThat(dto.getAmount()).isEqualByComparingTo("0.25");
    }

    @Test
    @DisplayName("events.dividends 가 없으면 빈 리스트 (예외 아님)")
    void 배당_없음() {
      String json = """
        { "chart": { "result": [{ "meta": { "symbol": "AAPL" } }] } }
        """;

      assertThat(parser.parseDividends(json, SYMBOL, null, null)).isEmpty();
    }

    @Test
    @DisplayName("date 필드가 없으면 키를 timestamp 로 쓴다")
    void 키를_timestamp로() {
      String json = """
        {
          "chart": { "result": [{
            "events": { "dividends": { "1726444800": { "amount": 0.25 } } }
          }] }
        }
        """;

      List<DividendDto> result = parser.parseDividends(json, SYMBOL, null, null);

      assertThat(result).hasSize(1);
      assertThat(result.get(0).getExDate()).isEqualTo(D_0916);
    }

    @Test
    @DisplayName("date 도 없고 키도 숫자가 아니면 그 건만 버린다")
    void timestamp_없음() {
      String json = """
        {
          "chart": { "result": [{
            "events": { "dividends": { "unknown": { "amount": 0.25 } } }
          }] }
        }
        """;

      assertThat(parser.parseDividends(json, SYMBOL, null, null)).isEmpty();
    }

    @Test
    @DisplayName("깨진 건이 섞여 있어도 나머지는 살린다")
    void 일부만_깨짐() {
      String json = """
        {
          "chart": { "result": [{
            "events": { "dividends": {
              "unknown": { "amount": 0.25 },
              "1726444800": { "amount": 0.26, "date": 1726444800 }
            } }
          }] }
        }
        """;

      List<DividendDto> result = parser.parseDividends(json, SYMBOL, null, null);

      assertThat(result).hasSize(1);
      assertThat(result.get(0).getExDate()).isEqualTo(D_0916);
    }

    @Test
    @DisplayName("amount 가 0 이하거나 없으면 버린다")
    void 금액_없음() {
      String json = """
        {
          "chart": { "result": [{
            "events": { "dividends": {
              "1726444800": { "amount": 0, "date": 1726444800 },
              "1726531200": { "amount": -0.1, "date": 1726531200 },
              "1726617600": { "date": 1726617600 }
            } }
          }] }
        }
        """;

      assertThat(parser.parseDividends(json, SYMBOL, null, null)).isEmpty();
    }

    @Test
    @DisplayName("날짜 범위 밖은 버린다")
    void 범위_필터() {
      List<DividendDto> result = parser.parseDividends(DIVIDEND_JSON, SYMBOL, D_0917, null);

      assertThat(result).extracting(DividendDto::getExDate).containsExactly(D_0918);
    }

    @Test
    @DisplayName("chart.result 가 비면 예외")
    void result_없음() {
      assertThatThrownBy(
        () -> parser.parseDividends("{ \"chart\": { \"result\": [] } }", SYMBOL, null, null))
        .isInstanceOf(YahooFinanceException.class);
    }
  }

  @Nested
  @DisplayName("parseAssetInfoFromChart")
  class ParseAssetInfo {

    @Test
    @DisplayName("longName 을 우선 쓴다")
    void longName_우선() {
      String json = """
        {
          "chart": { "result": [{ "meta": {
            "longName": "Apple Inc.", "shortName": "Apple",
            "currency": "USD", "instrumentType": "EQUITY"
          } }] }
        }
        """;

      Asset asset = parser.parseAssetInfoFromChart(json, SYMBOL);

      assertThat(asset.getName()).isEqualTo("Apple Inc.");
      assertThat(asset.getSymbol()).isEqualTo(SYMBOL);
      assertThat(asset.getCountry()).isEqualTo("US");
      assertThat(asset.getCurrency()).isEqualTo("USD");
      assertThat(asset.getAssetType()).isEqualTo("EQUITY");
      assertThat(asset.getMarketCap()).isNull();
    }

    @Test
    @DisplayName("longName 이 없으면 shortName")
    void shortName_대체() {
      String json = """
        { "chart": { "result": [{ "meta": { "shortName": "Apple" } }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, SYMBOL).getName()).isEqualTo("Apple");
    }

    @Test
    @DisplayName("이름이 둘 다 없으면 symbol 을 쓴다")
    void symbol_대체() {
      String json = """
        { "chart": { "result": [{ "meta": { "currency": "USD" } }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, SYMBOL).getName()).isEqualTo(SYMBOL);
    }

    @Test
    @DisplayName("instrumentType 이 ETF 면 ETF")
    void etf() {
      String json = """
        { "chart": { "result": [{ "meta": { "instrumentType": "etf" } }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, "SPY").getAssetType()).isEqualTo("ETF");
    }

    @Test
    @DisplayName("instrumentType 이 ETF 가 아니어도 이름이 펀드면 ETF")
    void fundName_etf() {
      String json = """
        { "chart": { "result": [{ "meta": { "instrumentType": "EQUITY", "longName": "GraniteShares YieldBoost Single Stock Universe ETF" } }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, "YBST").getAssetType()).isEqualTo("ETF");
    }

    @Test
    @DisplayName("ETF 가 아닌 타입은 전부 EQUITY")
    void 그외_equity() {
      String json = """
        { "chart": { "result": [{ "meta": { "instrumentType": "MUTUALFUND" } }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, SYMBOL).getAssetType()).isEqualTo("EQUITY");
    }

    @Test
    @DisplayName("instrumentType 이 없어도 EQUITY")
    void 타입_없음() {
      String json = """
        { "chart": { "result": [{ "meta": {} }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, SYMBOL).getAssetType()).isEqualTo("EQUITY");
    }

    @Test
    @DisplayName("currency 가 없으면 USD")
    void currency_기본값() {
      String json = """
        { "chart": { "result": [{ "meta": { "longName": "Apple Inc." } }] } }
        """;

      assertThat(parser.parseAssetInfoFromChart(json, SYMBOL).getCurrency()).isEqualTo("USD");
    }

    @Test
    @DisplayName("입력이 null 이거나 공백이면 null")
    void 입력_없음() {
      assertThat(parser.parseAssetInfoFromChart(null, SYMBOL)).isNull();
      assertThat(parser.parseAssetInfoFromChart("   ", SYMBOL)).isNull();
    }

    @Test
    @DisplayName("chart.result 가 비면 null (여기선 예외를 내지 않는다)")
    void result_없음() {
      assertThat(parser.parseAssetInfoFromChart("{ \"chart\": { \"result\": [] } }", SYMBOL))
        .isNull();
    }

    @Test
    @DisplayName("JSON 이 깨져도 null")
    void 깨진_json() {
      assertThat(parser.parseAssetInfoFromChart("{ not json", SYMBOL)).isNull();
    }
  }

  private static String chartWithSplits(String splitsJson) {
    return """
      {
        "chart": {
          "result": [{
            "meta": { "symbol": "AAPL", "currency": "USD" },
            "timestamp": [1726444800, 1726531200, 1726617600],
            "events": { "splits": %s },
            "indicators": {
              "quote": [{
                "open":   [216.54, 215.75, 217.55],
                "high":   [217.22, 216.90, 222.71],
                "low":    [213.92, 214.50, 217.54],
                "close":  [216.32, 216.79, 220.69],
                "volume": [59357400, 45519300, 318679900]
              }],
              "adjclose": [{ "adjclose": [215.30, 215.77, 219.65] }]
            }
          }]
        }
      }
      """.formatted(splitsJson);
  }

  @Nested
  @DisplayName("parseDailyAdjusted - 분할 계수")
  class SplitCoefficient {

    @Test
    @DisplayName("분할일 데이터에만 numerator ÷ denominator 를 넣는다")
    void 분할일에만_계수() {
      String json = chartWithSplits("""
        { "1726531200": { "date": 1726531200, "numerator": 4, "denominator": 1, "splitRatio": "4:1" } }
        """);

      List<CandleDto> result = parser.parseDailyAdjusted(json, SYMBOL, null, null);

      assertThat(result).extracting(CandleDto::getDate).containsExactly(D_0916, D_0917, D_0918);
      assertThat(result.get(0).getSplitCoefficient()).isNull();
      assertThat(result.get(1).getSplitCoefficient()).isEqualByComparingTo("4");
      assertThat(result.get(2).getSplitCoefficient()).isNull();
    }

    @Test
    @DisplayName("역분할은 1 보다 작은 계수")
    void 역분할() {
      String json = chartWithSplits("""
        { "1726531200": { "date": 1726531200, "numerator": 1, "denominator": 10, "splitRatio": "1:10" } }
        """);

      CandleDto splitDay = parser.parseDailyAdjusted(json, SYMBOL, null, null).get(1);

      assertThat(splitDay.getSplitCoefficient()).isEqualByComparingTo("0.1");
    }

    @Test
    @DisplayName("분모가 0 이거나 숫자가 아닌 분할 정보는 건너뛰고 가격은 그대로 뽑는다")
    void 깨진_항목() {
      String json = chartWithSplits("""
        {
          "1726444800": { "date": 1726444800, "numerator": 2, "denominator": 0 },
          "1726531200": { "date": 1726531200, "numerator": "x", "denominator": 1 }
        }
        """);

      List<CandleDto> result = parser.parseDailyAdjusted(json, SYMBOL, null, null);

      assertThat(result).hasSize(3);
      assertThat(result).extracting(CandleDto::getSplitCoefficient).containsOnlyNulls();
    }

    @Test
    @DisplayName("events 가 없으면 계수는 모두 null")
    void events_없음() {
      assertThat(parser.parseDailyAdjusted(CHART_JSON, SYMBOL, null, null))
        .extracting(CandleDto::getSplitCoefficient).containsOnlyNulls();
    }
  }

  @Nested
  @DisplayName("깨진 응답 방어")
  class MalformedTests {

    @Test
    @DisplayName("배당 응답 JSON 이 깨지면 원인을 담은 응답 오류")
    void brokenDividendJson() {
      assertThatThrownBy(() -> parser.parseDividends("{not json", SYMBOL, null, null))
        .isInstanceOf(YahooFinanceException.class)
        .hasCauseInstanceOf(Exception.class)
        .extracting("code").isEqualTo(MarketDataResponse.YAHOO_RESPONSE_INVALID);
    }

    @Test
    @DisplayName("배당 · 분할 이벤트 자리가 null 이면 그 건만 건너뛴다")
    void nullEvents() {
      String dividends = """
        { "chart": { "result": [{
            "meta": { "symbol": "AAPL" },
            "events": { "dividends": { "1726444800": null, "1726531200": { "amount": 0.25, "date": 1726531200 } } }
        }] } }
        """;
      String splits = chartWithSplits("""
        { "1726444800": null, "1726531200": { "numerator": 2, "denominator": 1 } }
        """);

      assertThat(parser.parseDividends(dividends, SYMBOL, null, null)).hasSize(1);
      // 분할에 date 가 없으면 키가 시각
      assertThat(parser.parseDailyAdjusted(splits, SYMBOL, null, null))
        .extracting(CandleDto::getSplitCoefficient)
        .containsExactly(null, new java.math.BigDecimal("2.00000000"), null);
    }

    @Test
    @DisplayName("가격 자리에 숫자가 아닌 글자가 오면 그 필드만 비운다")
    void nonNumericPrice() {
      String json = """
        { "chart": { "result": [{
            "meta": { "symbol": "AAPL" },
            "timestamp": [1726444800],
            "indicators": { "quote": [{ "open": ["abc"], "high": [1], "low": [1], "close": [1], "volume": [10] }] }
        }] } }
        """;

      CandleDto dto = parser.parseDailyAdjusted(json, SYMBOL, null, null).get(0);

      assertThat(dto.getOpen()).isNull();
      assertThat(dto.getClose()).isEqualByComparingTo("1");
    }
  }
}
