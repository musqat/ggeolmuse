package com.muscat.marketdata.domain.repository;

import com.muscat.marketdata.domain.entity.Asset;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface AssetRepository extends JpaRepository<Asset, String>, AssetRepositoryCustom {

  // 활성 상태인 모든 종목 조회
  List<Asset> findByActiveTrue();

  List<Asset> findByActiveTrueAndAssetTypeNot(String assetType);

  long countByAssetTypeNot(String assetType);

  // 시가총액 칸만 바꾸기(다른 칸은 그대로, 바꾼 행 수)
  @Modifying
  @Transactional
  @Query("UPDATE Asset a SET a.marketCap = :marketCap WHERE a.symbol = :symbol")
  int updateMarketCap(@Param("symbol") String symbol, @Param("marketCap") long marketCap);
}
