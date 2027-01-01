package com.muscat.marketdata.domain.repository;

import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.model.DividendPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface DividendRepositoryCustom {

  // 여러 심볼의 배당 이력을 한 번에 조회
  List<Dividend> findBySymbolsAndDateRange(List<String> symbols, LocalDate startDate, LocalDate endDate);

  // 배당락일이 그 날짜 앞인 배당의 주당 금액에 비율을 곱함, 바꾼 행 수
  long scaleAmountsBefore(String symbol, LocalDate date, BigDecimal ratio);

  // 종목별 from 이후 배당을 배당락일 순으로(한 번에 종가의 specialRatio 를 넘는 특별 · 청산 배당은 뺌)
  List<DividendPayment> findRegularPayments(Collection<String> symbols, LocalDate from, BigDecimal specialRatio);

  // 상장 중인 종목(지수 뺌) 전체의 from 이후 배당을 배당락일 순으로(특별 · 청산 배당은 뺌)
  List<DividendPayment> findListedRegularPayments(LocalDate from, BigDecimal specialRatio);
}
