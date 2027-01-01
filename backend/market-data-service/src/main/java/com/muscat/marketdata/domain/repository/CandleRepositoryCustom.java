package com.muscat.marketdata.domain.repository;

import com.muscat.marketdata.domain.entity.Candle;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CandleRepositoryCustom {

  // 최신 캔들 조회
  Optional<Candle> findLatestBySymbol(String symbol);

  // 특정 날짜 이전의 최신 캔들 조회
  Optional<Candle> findLatestBySymbolBeforeDate(String symbol, LocalDate date);

  // 없는 봉만 한 번에 넣음(종목 · 날짜 · 통화가 같은 행이 있으면 건너뜀), 넣은 수
  int insertIgnoringExisting(List<Candle> candles);

  // 그 날짜 앞 봉의 수정 종가에 비율을 곱함, 바꾼 행 수
  int scaleAdjustedCloseBefore(String symbol, String currency, LocalDate date, BigDecimal ratio);

  // 그 날짜 앞 봉의 시가 · 고가 · 저가 · 종가 · 주당 배당에 비율을 곱하고 거래량은 나눔, 바꾼 행 수
  int scalePricesBefore(String symbol, String currency, LocalDate date, BigDecimal ratio);

  // 한 종목의 그 날짜 앞 일봉을 지움, 지운 행 수
  long deleteBefore(String symbol, LocalDate date);

  // 시작일 이후 모든 종목의 분할 봉
  List<Candle> findSplitsSince(LocalDate from);

  // 활성 종목 중 시작일 이후 분할 계수가 기록된 종목(이름순)
  List<String> findSymbolsWithSplits(LocalDate from);

  // 시작일 이후 두 일봉 사이가 minGapDays 일 넘게 빈 활성 종목(처음부터 다시 받은 뒤 남은 빈 구간은 뺌)
  List<String> findSymbolsWithGaps(LocalDate from, int minGapDays);
}
