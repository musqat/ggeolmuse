package com.muscat.marketdata.domain.repository.impl;

import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.QAsset;
import com.muscat.marketdata.domain.entity.QCandle;
import com.muscat.marketdata.domain.repository.CandleRepositoryCustom;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CandleRepositoryCustomImpl implements CandleRepositoryCustom {

  private static final QCandle candle = QCandle.candle;
  private static final QAsset asset = QAsset.asset;

  // 이미 있는 (종목, 날짜, 통화) 행은 DB 가 건너뛰는 묶음 넣기
  private static final String INSERT_IGNORING_EXISTING = """
    INSERT INTO candle (symbol, date, currency, open, high, low, close, volume,
                        adjusted_close, dividend_amount, split_coefficient)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT (symbol, date, currency) DO NOTHING
    """;

  // 한 번에 보내는 행 수
  private static final int BATCH_SIZE = 500;

  private final JPAQueryFactory queryFactory;
  private final JdbcTemplate jdbcTemplate;

  @PersistenceContext
  private EntityManager entityManager;

  @Override
  public int insertIgnoringExisting(List<Candle> candles) {
    int inserted = 0;
    for (int[] batch : jdbcTemplate.batchUpdate(INSERT_IGNORING_EXISTING, candles, BATCH_SIZE, (ps, c) -> {
      ps.setString(1, c.getSymbol());
      ps.setObject(2, c.getDate());
      ps.setString(3, c.getCurrency());
      ps.setBigDecimal(4, c.getOpen());
      ps.setBigDecimal(5, c.getHigh());
      ps.setBigDecimal(6, c.getLow());
      ps.setBigDecimal(7, c.getClose());
      ps.setObject(8, c.getVolume());
      ps.setBigDecimal(9, c.getAdjustedClose());
      ps.setBigDecimal(10, c.getDividendAmount());
      ps.setBigDecimal(11, c.getSplitCoefficient());
    })) {
      for (int count : batch) {
        inserted += Math.max(count, 0);
      }
    }
    return inserted;
  }

  @Override
  public List<Candle> findBySymbolsAndDateRange(List<String> symbols, LocalDate startDate, LocalDate endDate) {
    return queryFactory
      .selectFrom(candle)
      .where(candle.symbol.in(symbols)
        .and(candle.date.between(startDate, endDate)))
      .orderBy(candle.symbol.asc(), candle.date.asc())
      .fetch();
  }

  @Override
  public Optional<Candle> findLatestBySymbol(String symbol) {
    Candle result = queryFactory
      .selectFrom(candle)
      .where(candle.symbol.eq(symbol))
      .orderBy(candle.date.desc())
      .limit(1)
      .fetchOne();
    return Optional.ofNullable(result);
  }

  @Override
  public Optional<Candle> findLatestBySymbolBeforeDate(String symbol, LocalDate date) {
    Candle result = queryFactory
      .selectFrom(candle)
      .where(candle.symbol.eq(symbol)
        .and(candle.date.lt(date)))
      .orderBy(candle.date.desc())
      .limit(1)
      .fetchOne();
    return Optional.ofNullable(result);
  }

  @Override
  public List<String> findSymbolsWithSplits(LocalDate from) {
    // 상장폐지 종목 제외(야후 404 라 다시 못 받음)
    return queryFactory
      .select(candle.symbol).distinct()
      .from(candle)
      .join(asset).on(asset.symbol.eq(candle.symbol))
      .where(candle.date.goe(from)
        // 1 은 SQL 에 직접(파라미터로 넘기면 부분 인덱스 idx_candle_split_date 를 못 탐)
        .and(Expressions.booleanTemplate("{0} <> 1", candle.splitCoefficient))
        .and(asset.active.isTrue())
        // 분할일 봉까지 전 기간을 받은 종목 제외(분할일 = 기록 날짜면 받은 것)
        .and(asset.fullHistoryThrough.isNull().or(candle.date.gt(asset.fullHistoryThrough))))
      .orderBy(candle.symbol.asc())
      .fetch();
  }
}
