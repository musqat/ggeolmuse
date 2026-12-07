package com.muscat.trade.domain.service;


// 완료 체결이 있는 사용자 · 계좌 · 종목마다 보유를 거래일 순서로 다시 쌓는 백필
public interface HoldingsBackfillService {

  int rebuildAll();
}
