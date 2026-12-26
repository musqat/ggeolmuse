package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.SplitBackfillStatus;

// 체결이 있는 종목마다 첫 거래일 뒤에 난 지난 분할을 다시 판정해 반영하는 백필(평일 하루 한 번 · 관리자 시작, 백그라운드)
public interface StockSplitBackfillService {

  SplitBackfillStatus start();

  SplitBackfillStatus status();
}
