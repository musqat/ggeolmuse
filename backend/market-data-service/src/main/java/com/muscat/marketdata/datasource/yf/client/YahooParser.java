package com.muscat.marketdata.datasource.yf.client;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.YahooFinanceException;
import com.muscat.marketdata.datasource.common.AssetTypeRule;
import com.muscat.marketdata.domain.dto.CandleDto;
import com.muscat.marketdata.domain.dto.DividendDto;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.ChartMetadata;
import com.muscat.marketdata.domain.model.TimeSeriesData;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
public class YahooParser {

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
  private static final String DEFAULT_CURRENCY = "USD";
  private static final String YAHOO_SOURCE = "Yahoo";
  private static final String NULL_TEXT = "null";

  public List<CandleDto> parseDailyAdjusted(String rawJson, String symbolOverride,
                                            LocalDate fromDate, LocalDate toDate) {
    log.debug("Yahoo 일봉 데이터 파싱 시작: symbol={}, from={}, to={}", symbolOverride, fromDate, toDate);

    try {
      JsonNode root = OBJECT_MAPPER.readTree(rawJson);
      JsonNode chartResult = getChartResult(root);

      ChartMetadata metadata = extractMetadata(chartResult, symbolOverride);
      TimeSeriesData timeSeriesData = extractTimeSeriesData(chartResult);
      Map<LocalDate, BigDecimal> splits = extractSplits(chartResult);

      List<CandleDto> results = buildDailyAdjustedDtos(timeSeriesData, metadata, fromDate, toDate, splits);
      log.debug("Yahoo 일봉 데이터 파싱 완료: symbol={}, 건수={}", symbolOverride, results.size());
      return results;

    } catch (YahooFinanceException e) {
      // 데이터 없음(상폐/신규 종목)은 정상 케이스 → 스택트레이스 없이 한 줄
      log.debug("Yahoo 일봉 데이터 없음: symbol={}, reason={}", symbolOverride, e.getMessage());
      throw e;
    } catch (Exception e) {
      log.error("Yahoo 일봉 파싱 실패: symbol={}, error={}", symbolOverride, e.getMessage());
      throw new YahooFinanceException(MarketDataResponse.YAHOO_RESPONSE_INVALID, e);
    }
  }

  public List<DividendDto> parseDividends(String rawJson, String symbol, LocalDate fromDate,
                                          LocalDate toDate) {
    log.debug("Yahoo 배당 데이터 파싱 시작: symbol={}", symbol);

    try {
      JsonNode root = OBJECT_MAPPER.readTree(rawJson);
      JsonNode chartResult = getChartResult(root);

      JsonNode dividends = chartResult.path("events").path("dividends");
      if (dividends.isMissingNode() || dividends.isNull()) {
        log.debug("배당 데이터 없음: symbol={}", symbol);
        return List.of();
      }

      List<DividendDto> results = extractDividendEvents(dividends, symbol, fromDate, toDate);
      log.debug("Yahoo 배당 데이터 파싱 완료: symbol={}, 건수={}", symbol, results.size());
      return results;

    } catch (YahooFinanceException e) {
      // 데이터 없음(상폐/신규 종목)은 정상 케이스 → 스택트레이스 없이 한 줄
      log.debug("Yahoo 배당 데이터 없음: symbol={}, reason={}", symbol, e.getMessage());
      throw e;
    } catch (Exception e) {
      log.error("Yahoo 배당 파싱 실패: symbol={}, error={}", symbol, e.getMessage());
      throw new YahooFinanceException(MarketDataResponse.YAHOO_RESPONSE_INVALID, e);
    }
  }

  private JsonNode getChartResult(JsonNode root) {
    JsonNode chartResult = root.path("chart").path("result").get(0);
    if (chartResult == null || chartResult.isNull()) {
      throw new YahooFinanceException(MarketDataResponse.YAHOO_NO_DATA);
    }
    return chartResult;
  }

  private ChartMetadata extractMetadata(JsonNode chartResult, String symbolOverride) {
    JsonNode meta = chartResult.path("meta");
    String symbol = symbolOverride != null ? symbolOverride : getTextValue(meta, "symbol");
    String currency = getTextValue(meta, "currency");

    return new ChartMetadata(symbol, currency != null ? currency : DEFAULT_CURRENCY);
  }

  private TimeSeriesData extractTimeSeriesData(JsonNode chartResult) {
    JsonNode timestamps = chartResult.path("timestamp");
    JsonNode quote = chartResult.path("indicators").path("quote").get(0);
    JsonNode adjClose = chartResult.path("indicators").path("adjclose").get(0);

    if (timestamps == null || quote == null || timestamps.isNull() || quote.isNull()
      || !timestamps.isArray() || !quote.isObject()) {
      throw new YahooFinanceException(MarketDataResponse.YAHOO_NO_DATA);
    }

    return new TimeSeriesData(
      timestamps,
      quote.path("open"),
      quote.path("high"),
      quote.path("low"),
      quote.path("close"),
      quote.path("volume"),
      adjClose != null && !adjClose.isNull() ? adjClose.path("adjclose") : null
    );
  }

  // events.splits → 분할일별 계수(numerator ÷ denominator, 날짜는 가격 데이터와 같이 UTC)
  private Map<LocalDate, BigDecimal> extractSplits(JsonNode chartResult) {
    JsonNode splits = chartResult.path("events").path("splits");
    if (!splits.isObject()) {
      return Map.of();
    }

    Map<LocalDate, BigDecimal> result = new HashMap<>();
    Iterator<String> keys = splits.propertyNames().iterator();
    while (keys.hasNext()) {
      String key = keys.next();
      JsonNode event = splits.get(key);
      if (event == null || event.isNull()) {
        continue;
      }

      Long timestamp = event.hasNonNull("date")
        ? Long.valueOf(event.get("date").asLong())
        : parseLongSafely(key);
      BigDecimal numerator = decimalOrNull(event.get("numerator"));
      BigDecimal denominator = decimalOrNull(event.get("denominator"));
      if (timestamp == null || numerator == null || denominator == null
        || numerator.signum() <= 0 || denominator.signum() <= 0) {
        continue;
      }

      LocalDate date = Instant.ofEpochSecond(timestamp).atZone(ZoneOffset.UTC).toLocalDate();
      result.put(date, numerator.divide(denominator, 8, RoundingMode.HALF_UP));
    }
    return result;
  }

  private BigDecimal decimalOrNull(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    try {
      return new BigDecimal(node.asText());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private List<CandleDto> buildDailyAdjustedDtos(TimeSeriesData data, ChartMetadata metadata,
                                                 LocalDate fromDate, LocalDate toDate, Map<LocalDate, BigDecimal> splits) {
    List<CandleDto> results = new ArrayList<>();

    for (int i = 0; i < data.timestamps().size(); i++) {
      Long epochSecond = getLongValueAt(data.timestamps(), i);
      if (epochSecond == null) {
        continue;
      }

      LocalDate date = Instant.ofEpochSecond(epochSecond).atZone(ZoneOffset.UTC).toLocalDate();
      if (!isDateInRange(date, fromDate, toDate)) {
        continue;
      }

      CandleDto dto = createDailyAdjustedDto(data, metadata, date, i, splits.get(date));
      if (dto != null) {
        results.add(dto);
      }
    }

    return results;
  }

  private CandleDto createDailyAdjustedDto(TimeSeriesData data, ChartMetadata metadata,
                                           LocalDate date, int index, BigDecimal splitCoefficient) {
    BigDecimal open = getDecimalValueAt(data.open(), index);
    BigDecimal high = getDecimalValueAt(data.high(), index);
    BigDecimal low = getDecimalValueAt(data.low(), index);
    BigDecimal close = getDecimalValueAt(data.close(), index);
    Long volume = getLongValueAt(data.volume(), index);

    if (close == null || close.signum() <= 0) {
      log.debug("종가가 비었거나 0 이하라 캔들을 건너뜀: symbol={}, date={}", metadata.symbol(), date);
      return null;
    }

    BigDecimal adjustedClose = data.adjustedClose() != null
      ? getDecimalValueAt(data.adjustedClose(), index)
      : null;

    if (adjustedClose == null || adjustedClose.signum() <= 0) {
      adjustedClose = close;
    }

    return CandleDto.builder()
      .symbol(metadata.symbol())
      .date(date)
      .open(open)
      .high(high)
      .low(low)
      .close(close)
      .adjustedClose(adjustedClose)
      .volume(volume)
      .adjustFactor(null)
      .splitCoefficient(splitCoefficient)
      .currency(metadata.currency())
      .build();
  }

  private List<DividendDto> extractDividendEvents(JsonNode dividends, String symbol,
                                                  LocalDate fromDate, LocalDate toDate) {
    List<DividendDto> results = new ArrayList<>();

    Iterator<String> fieldNames = dividends.propertyNames().iterator();
    while (fieldNames.hasNext()) {
      String eventKey = fieldNames.next();
      JsonNode event = dividends.get(eventKey);
      if (event == null || event.isNull()) {
        continue;
      }

      DividendDto dividend = createDividendDto(event, eventKey, symbol, fromDate, toDate);
      if (dividend != null) {
        results.add(dividend);
      }
    }

    return results;
  }

  private DividendDto createDividendDto(JsonNode event, String eventKey, String symbol,
                                        LocalDate fromDate, LocalDate toDate) {
    // 삼항 양쪽 Long(long 과 섞이면 언박싱돼 null 일 때 NPE)
    Long timestamp = event.hasNonNull("date")
      ? Long.valueOf(event.get("date").asLong())
      : parseLongSafely(eventKey);

    if (timestamp == null) {
      return null;
    }

    LocalDate exDate = Instant.ofEpochSecond(timestamp).atZone(ZoneOffset.UTC).toLocalDate();
    if (!isDateInRange(exDate, fromDate, toDate)) {
      return null;
    }

    BigDecimal amount = event.hasNonNull("amount")
      ? new BigDecimal(event.get("amount").asText())
      : null;

    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      return null;
    }

    return DividendDto.builder()
      .symbol(symbol)
      .exDate(exDate)
      .amount(amount)
      .currency(DEFAULT_CURRENCY)
      .source(YAHOO_SOURCE)
      .build();
  }

  // 미리보기용 자산 정보를 chart API meta 에서 꺼냄(quote API /v7 은 401)
  public Asset parseAssetInfoFromChart(String rawJson, String symbol) {
    if (rawJson == null || rawJson.isBlank()) {
      return null;
    }
    try {
      JsonNode root = OBJECT_MAPPER.readTree(rawJson);
      JsonNode result = root.path("chart").path("result").get(0);
      if (result == null || result.isNull()) {
        log.debug("Yahoo Chart 자산 정보 없음: symbol={}", symbol);
        return null;
      }
      JsonNode meta = result.path("meta");

      String name = getTextValue(meta, "longName");
      if (name == null) name = getTextValue(meta, "shortName");
      if (name == null) name = symbol;

      String currency = getTextValue(meta, "currency");
      String instrumentType = getTextValue(meta, "instrumentType");

      return Asset.builder()
        .symbol(symbol)
        .name(name)
        .country("US")
        .currency(currency != null ? currency : DEFAULT_CURRENCY)
        .assetType(AssetTypeRule.resolve("ETF".equalsIgnoreCase(instrumentType), name))
        .marketCap(null)
        .build();
    } catch (Exception e) {
      log.error("Yahoo Chart 자산 정보 파싱 실패: symbol={}", symbol, e);
      return null;
    }
  }

  // ===== 내부 메서드 =====

  private boolean isDateInRange(LocalDate date, LocalDate fromDate, LocalDate toDate) {
    if (fromDate != null && date.isBefore(fromDate)) {
      return false;
    }
    if (toDate != null && date.isAfter(toDate)) {
      return false;
    }
    return true;
  }

  private String getTextValue(JsonNode node, String fieldName) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return null;
    }
    JsonNode fieldNode = node.path(fieldName);
    return fieldNode.isMissingNode() || fieldNode.isNull() ? null : fieldNode.asText();
  }

  private BigDecimal getDecimalValueAt(JsonNode arrayNode, int index) {
    if (arrayNode == null || !arrayNode.isArray() || index >= arrayNode.size()) {
      return null;
    }

    JsonNode valueNode = arrayNode.get(index);
    if (valueNode == null || valueNode.isNull()) {
      return null;
    }

    String textValue = valueNode.asText();
    if (textValue == null || textValue.isBlank() || NULL_TEXT.equalsIgnoreCase(textValue)) {
      return null;
    }

    try {
      return new BigDecimal(textValue);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private Long getLongValueAt(JsonNode arrayNode, int index) {
    if (arrayNode == null || !arrayNode.isArray() || index >= arrayNode.size()) {
      return null;
    }

    JsonNode valueNode = arrayNode.get(index);
    if (valueNode == null || valueNode.isNull()) {
      return null;
    }

    try {
      return valueNode.asLong();
    } catch (Exception e) {
      return null;
    }
  }

  private Long parseLongSafely(String text) {
    try {
      return Long.parseLong(text);
    } catch (NumberFormatException e) {
      return null;
    }
  }

}
