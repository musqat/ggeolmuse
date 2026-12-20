package com.muscat.marketdata.datasource.yf.client;

import com.muscat.commonlib.util.Amounts;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.datasource.common.MarketDataProvider;
import com.muscat.marketdata.domain.dto.KoreaEximRateItem;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 수출입은행(Korea Exim) USD/KRW 환율 제공자
@Slf4j
@Component
@ConditionalOnProperty(
  name = "marketdata.provider",
  havingValue = "yahoo"
)
@RequiredArgsConstructor
public class KoreaEximFxClient implements MarketDataProvider.FxSource {

  @Value("${korea-exim.api.url:https://oapi.koreaexim.go.kr/site/program/financial/exchangeJSON}")
  private String baseUrl;

  @Value("${korea-exim.api.auth-key:}")
  private String authKey;

  private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

  private final RestClient restClient;
  private final ObjectMapper objectMapper;

  @Override
  public Optional<BigDecimal> fetchFx(LocalDate date) {
    return fetchFxRate(date)
      .map(KoreaEximRateItem::parseRate)
      .filter(rate -> isInRange(date, rate));
  }

  // 정상 범위 밖 환율은 버림
  private static boolean isInRange(LocalDate date, BigDecimal rate) {
    if (Amounts.isExchangeRateInRange(rate)) {
      return true;
    }
    log.warn("Korea Exim API - Rate out of range, ignored: date={}, rate={}", date, rate);
    return false;
  }

  // 그 날짜 USD 항목(휴일 · 미게시면 빈 값, 서버 오류 · 오류 응답은 FX_SOURCE_FAILED)
  public Optional<KoreaEximRateItem> fetchFxRate(LocalDate date) {
    try {
      String response = restClient.get().uri(buildUri(date)).retrieve().body(String.class);

      if (response == null || response.trim().isEmpty()) {
        log.warn("Korea Exim API - No data for date: {}", date);
        return Optional.empty();
      }

      List<KoreaEximRateItem> items = parseResponse(response);
      return items.stream()
        .filter(Objects::nonNull)
        .filter(KoreaEximRateItem::isUsd)
        .filter(item -> item.parseRate() != null)
        .findFirst();

    } catch (MarketDataException e) {
      throw e;
    } catch (Exception e) {
      log.error("Korea Exim API - Failed to fetch rate for date: {} error: {}", date, e.getMessage());
      throw new MarketDataException(MarketDataResponse.FX_SOURCE_FAILED, e);
    }
  }

  private URI buildUri(LocalDate date) {
    return UriComponentsBuilder.fromUriString(baseUrl)
      .queryParam("searchdate", date.format(DATE_FORMAT))
      .queryParam("data", "AP01")
      .queryParam("authkey", authKey)
      .build(true)
      .toUri();
  }

  private List<KoreaEximRateItem> parseResponse(String json) throws JacksonException {
    JsonNode root = objectMapper.readTree(json);

    if (!root.isArray()) {
      log.warn("Korea Exim API - Unexpected response format");
      throw new MarketDataException(MarketDataResponse.FX_SOURCE_FAILED);
    }

    return objectMapper.convertValue(root,
      objectMapper.getTypeFactory().constructCollectionType(List.class, KoreaEximRateItem.class));
  }
}
