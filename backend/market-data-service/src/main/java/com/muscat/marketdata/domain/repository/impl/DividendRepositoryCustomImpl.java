package com.muscat.marketdata.domain.repository.impl;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Dividend;
import com.muscat.marketdata.domain.entity.QAsset;
import com.muscat.marketdata.domain.entity.QDividend;
import com.muscat.marketdata.domain.model.DividendPayment;
import com.muscat.marketdata.domain.repository.DividendRepositoryCustom;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * DividendRepositoryCustom 구현체
 */
@Repository
@RequiredArgsConstructor
public class DividendRepositoryCustomImpl implements DividendRepositoryCustom {

  private final JPAQueryFactory queryFactory;
  private static final QDividend dividend = QDividend.dividend;
  private static final QAsset asset = QAsset.asset;

  @Override
  public List<Dividend> findBySymbolsAndDateRange(List<String> symbols, LocalDate startDate, LocalDate endDate) {
    return queryFactory
      .selectFrom(dividend)
      .where(dividend.symbol.in(symbols), exDateWithin(startDate, endDate))
      .orderBy(dividend.symbol.asc(), dividend.exDate.desc())
      .fetch();
  }

  @Override
  public long scaleAmountsBefore(String symbol, LocalDate date, BigDecimal ratio) {
    return queryFactory
      .update(dividend)
      .set(dividend.amount, dividend.amount.multiply(ratio))
      .where(dividend.symbol.eq(symbol), dividend.exDate.lt(date))
      .execute();
  }

  @Override
  public List<DividendPayment> findRegularPayments(Collection<String> symbols, LocalDate from, BigDecimal specialRatio) {
    return regularPayments(dividend.symbol.in(symbols), from, specialRatio);
  }

  @Override
  public List<DividendPayment> findListedRegularPayments(LocalDate from, BigDecimal specialRatio) {
    return regularPayments(asset.active.isTrue().and(asset.assetType.ne(Asset.INDEX_TYPE)), from, specialRatio);
  }

  private List<DividendPayment> regularPayments(BooleanExpression target, LocalDate from, BigDecimal specialRatio) {
    return queryFactory
      .select(Projections.constructor(DividendPayment.class, dividend.symbol, dividend.exDate, dividend.amount))
      .from(dividend)
      .join(asset).on(asset.symbol.eq(dividend.symbol))
      .where(target,
        dividend.exDate.goe(from),
        dividend.amount.loe(asset.latestClose.multiply(specialRatio)))
      .orderBy(dividend.symbol.asc(), dividend.exDate.asc())
      .fetch();
  }

  // 빈 쪽 경계는 생략(둘 다 비면 조건 없음)
  private static BooleanExpression exDateWithin(LocalDate startDate, LocalDate endDate) {
    if (startDate == null && endDate == null) {
      return null;
    }
    return dividend.exDate.between(startDate, endDate);
  }
}
