package com.muscat.marketdata.domain.repository.impl;

import com.muscat.marketdata.domain.dto.admin.AssetListStatus;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.QAsset;
import com.muscat.marketdata.domain.entity.QDividend;
import com.muscat.marketdata.domain.model.DividendYieldRule;
import com.muscat.marketdata.domain.repository.AssetRepositoryCustom;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.ComparableExpressionBase;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/**
 * AssetRepositoryCustom 구현체
 */
@Repository
@RequiredArgsConstructor
public class AssetRepositoryCustomImpl implements AssetRepositoryCustom {

  private final JPAQueryFactory queryFactory;
  private static final QAsset asset = QAsset.asset;
  private static final QDividend dividend = QDividend.dividend;

  @Override
  public int updateMarketCap(String symbol, long marketCap) {
    return Math.toIntExact(queryFactory
      .update(asset)
      .set(asset.marketCap, marketCap)
      .where(asset.symbol.eq(symbol))
      .execute());
  }

  @Override
  public int clearMarketCap(String symbol) {
    return Math.toIntExact(queryFactory
      .update(asset)
      .setNull(asset.marketCap)
      .where(asset.symbol.eq(symbol))
      .execute());
  }

  @Override
  public List<String> findActiveSymbols() {
    return queryFactory
      .select(asset.symbol)
      .from(asset)
      .where(listed())
      .orderBy(asset.symbol.asc())
      .fetch();
  }

  @Override
  public long countWithCandles() {
    Long count = queryFactory
      .select(asset.count())
      .from(asset)
      .where(asset.latestDate.isNotNull(), asset.assetType.ne(Asset.INDEX_TYPE))
      .fetchOne();
    return count != null ? count : 0L;
  }

  @Override
  public List<Asset> searchByKeyword(String keyword, int limit) {
    return searchWhere(keyword, null, limit);
  }

  @Override
  public List<Asset> searchListedByKeyword(String keyword, int limit) {
    return searchWhere(keyword, listed(), limit);
  }

  // 코드나 이름에 키워드가 든 종목을 같은 코드 → 코드 앞부분 → 코드순으로(filter 가 null 이면 거르지 않음)
  private List<Asset> searchWhere(String keyword, BooleanExpression filter, int limit) {
    String upperKeyword = keyword.toUpperCase();
    NumberExpression<Integer> rank = new CaseBuilder()
      .when(asset.symbol.upper().eq(upperKeyword)).then(0)
      .when(asset.symbol.upper().startsWith(upperKeyword)).then(1)
      .otherwise(2);

    return queryFactory
      .selectFrom(asset)
      .where(
        asset.symbol.upper().contains(upperKeyword)
          .or(asset.name.upper().contains(upperKeyword)),
        filter
      )
      .orderBy(rank.asc(), asset.symbol.asc())
      .limit(limit)
      .fetch();
  }

  @Override
  public Page<Asset> findActiveSortedByMarketCap(Pageable pageable, boolean ascending, String assetType) {
    // NULL은 항상 마지막, marketCap 정렬, symbol 부정렬
    OrderSpecifier<?>[] orders = ascending
      ? new OrderSpecifier[]{asset.marketCap.asc().nullsLast(), asset.symbol.asc()}
      : new OrderSpecifier[]{asset.marketCap.desc().nullsLast(), asset.symbol.asc()};

    BooleanExpression whereClause = listedOfType(assetType);

    // 페이징 조회
    List<Asset> content = queryFactory
      .selectFrom(asset)
      .where(whereClause)
      .orderBy(orders)
      .offset(pageable.getOffset())
      .limit(pageable.getPageSize())
      .fetch();

    // 전체 개수 조회
    Long total = queryFactory
      .select(asset.count())
      .from(asset)
      .where(whereClause)
      .fetchOne();

    return new PageImpl<>(content, pageable, total != null ? total : 0L);
  }

  @Override
  public List<String> findActiveSymbolsByDividendYield(boolean ascending, String assetType, DividendYieldRule rule) {
    NumberExpression<BigDecimal> yearly = dividend.amount.sumAggregate();
    // 수익률을 못 구하거나(배당 없음 · 종가 없음 · 0 이하) 상한을 넘는 종목
    BooleanExpression noYield = yearly.isNull()
      .or(asset.latestClose.isNull())
      .or(asset.latestClose.loe(BigDecimal.ZERO))
      .or(yearly.gt(asset.latestClose.multiply(rule.maxRatio())));
    NumberExpression<Integer> tail = new CaseBuilder().when(noYield).then(1).otherwise(0);
    // 뒤로 보낸 종목은 둘째 기준을 0 으로 둬 종목 코드순
    NumberExpression<BigDecimal> yield = new CaseBuilder().when(noYield).then(BigDecimal.ZERO)
      .otherwise(yearly.divide(asset.latestClose));

    return queryFactory
      .select(asset.symbol)
      .from(asset)
      .leftJoin(dividend).on(dividend.symbol.eq(asset.symbol),
        dividend.exDate.goe(rule.from()),
        dividend.amount.loe(asset.latestClose.multiply(rule.specialRatio())))
      .where(listedOfType(assetType))
      .groupBy(asset.symbol, asset.latestClose)
      .orderBy(tail.asc(), ascending ? yield.asc() : yield.desc(), asset.symbol.asc())
      .fetch();
  }

  // 공개 목록에 보이는 종목(상장 중 · 지수 아님)
  private static BooleanExpression listed() {
    return asset.active.isTrue().and(asset.assetType.ne(Asset.INDEX_TYPE));
  }

  // 공개 목록 종목 중 유형이 맞는 종목(비었거나 ALL 이면 유형 무시)
  private static BooleanExpression listedOfType(String assetType) {
    if (assetType == null || "ALL".equalsIgnoreCase(assetType)) {
      return listed();
    }
    return listed().and(asset.assetType.eq(assetType.toUpperCase()));
  }

  // 파생 쿼리의 nullsLast 는 Criteria 가 처리하지 못해 QueryDSL 로 SQL 을 직접 만듦
  @Override
  public Page<Asset> findSorted(Pageable pageable, AssetListStatus status) {
    List<OrderSpecifier<?>> orders = new ArrayList<>();
    for (Sort.Order order : pageable.getSort()) {
      ComparableExpressionBase<?> path = sortPath(order.getProperty());
      if (path == null) {
        continue;
      }
      orders.add(order.isAscending() ? path.asc().nullsLast() : path.desc().nullsLast());
    }
    orders.add(asset.symbol.asc());

    List<Asset> content = queryFactory
      .selectFrom(asset)
      .where(listed(status))
      .orderBy(orders.toArray(new OrderSpecifier[0]))
      .offset(pageable.getOffset())
      .limit(pageable.getPageSize())
      .fetch();

    Long total = queryFactory
      .select(asset.count())
      .from(asset)
      .where(listed(status))
      .fetchOne();

    return new PageImpl<>(content, pageable, total != null ? total : 0L);
  }

  // 목록 탭의 조건(상장 = 활성, 상장폐지 = 폐지일 있는 비활성, 제외 = 폐지일 없는 비활성)
  private BooleanExpression listed(AssetListStatus status) {
    return switch (status) {
      case LISTED -> asset.active.isTrue();
      case DELISTED -> asset.active.isFalse().and(asset.delistedDate.isNotNull());
      case EXCLUDED -> asset.active.isFalse().and(asset.delistedDate.isNull());
    };
  }

  // 정렬 가능한 필드만(모르는 이름은 무시)
  private static ComparableExpressionBase<?> sortPath(String property) {
    return switch (property) {
      case "symbol" -> asset.symbol;
      case "name" -> asset.name;
      case "country" -> asset.country;
      case "currency" -> asset.currency;
      case "assetType" -> asset.assetType;
      case "marketCap" -> asset.marketCap;
      case "latestClose" -> asset.latestClose;
      case "latestDate" -> asset.latestDate;
      default -> null;
    };
  }
}
