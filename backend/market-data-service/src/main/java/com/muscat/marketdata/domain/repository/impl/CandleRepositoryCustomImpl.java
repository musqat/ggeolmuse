package com.muscat.marketdata.domain.repository.impl;

import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.QAsset;
import com.muscat.marketdata.domain.entity.QCandle;
import com.muscat.marketdata.domain.repository.CandleRepositoryCustom;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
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
  public int scaleAdjustedCloseBefore(String symbol, String currency, LocalDate date, BigDecimal ratio) {
    return jdbcTemplate.update("""
      UPDATE candle SET adjusted_close = adjusted_close * ?
      WHERE symbol = ? AND currency = ? AND date < ?
      """, ratio, symbol, currency, date);
  }

  @Override
  public int scalePricesBefore(String symbol, String currency, LocalDate date, BigDecimal ratio) {
    return jdbcTemplate.update("""
      UPDATE candle SET open = open * ?, high = high * ?, low = low * ?, close = close * ?,
                        dividend_amount = dividend_amount * ?, volume = round(volume / ?)
      WHERE symbol = ? AND currency = ? AND date < ?
      """, ratio, ratio, ratio, ratio, ratio, ratio, symbol, currency, date);
  }

  @Override
  public long deleteBefore(String symbol, LocalDate date) {
    return queryFactory
      .delete(candle)
      .where(candle.symbol.eq(symbol).and(candle.date.lt(date)))
      .execute();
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
  public List<Candle> findSplitsSince(LocalDate from) {
    return queryFactory
      .selectFrom(candle)
      .where(candle.date.goe(from).and(isSplit()))
      .fetch();
  }

  // 1 은 SQL 에 직접(파라미터로 넘기면 부분 인덱스 idx_candle_split_date 를 못 탐)
  private static BooleanExpression isSplit() {
    return Expressions.booleanTemplate("{0} <> 1", candle.splitCoefficient);
  }

  @Override
  public List<String> findSymbolsWithSplits(LocalDate from) {
    // 상장폐지 종목 제외(야후 404 라 다시 못 받음)
    return queryFactory
      .select(candle.symbol).distinct()
      .from(candle)
      .join(asset).on(asset.symbol.eq(candle.symbol))
      .where(candle.date.goe(from)
        .and(isSplit())
        .and(asset.active.isTrue())
        // 분할일 봉까지 전 기간을 받은 종목 제외(분할일 = 기록 날짜면 받은 것)
        .and(asset.fullHistoryThrough.isNull().or(candle.date.gt(asset.fullHistoryThrough))))
      .orderBy(candle.symbol.asc())
      .fetch();
  }

  // 종목마다 앞 일봉 날짜를 붙여 간격을 봄(QueryDSL 에 창 함수가 없어 SQL, date - date 는 Postgres 의 일수)
  @Override
  public List<String> findSymbolsWithGaps(LocalDate from, int minGapDays) {
    return jdbcTemplate.queryForList("""
      SELECT DISTINCT g.symbol
      FROM (
        SELECT c.symbol, c.date, LAG(c.date) OVER (PARTITION BY c.symbol ORDER BY c.date) AS prev
        FROM candle c
        JOIN asset a ON a.symbol = c.symbol
        WHERE a.active = TRUE AND c.date >= ?
      ) g
      JOIN asset a ON a.symbol = g.symbol
      WHERE g.prev IS NOT NULL
        AND g.date - g.prev > ?
        AND (a.full_history_through IS NULL OR g.date > a.full_history_through)
      ORDER BY g.symbol
      """, String.class, from, minGapDays);
  }
}
