package com.muscat.marketdata.domain.service;



// 전체 종목 가격 갱신(단건 갱신이 트랜잭션이라 프록시를 거치게 다른 빈에서 호출)
public interface AssetPriceBatchUpdater {

  int updateAllPrices();
}
