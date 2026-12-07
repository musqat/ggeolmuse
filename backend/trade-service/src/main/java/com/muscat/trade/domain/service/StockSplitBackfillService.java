package com.muscat.trade.domain.service;

import java.time.LocalDateTime;

// 체결이 있는 종목마다 첫 거래일 뒤에 난 지난 분할을 다시 판정해 반영하는 백필(평일 하루 한 번 · 관리자 시작, 백그라운드)
public interface StockSplitBackfillService {

  // changed 는 맞춘 체결 수, failed 는 분할 목록을 못 받았거나 반영이 실패한 종목 수, reconcileFailed 는 보내지 못한 배당 몫 재계산 요청 수
  record Result(int changed, int failed, int reconcileFailed, LocalDateTime finishedAt) {
  }

  // 현재 파드에서 진행 중인지와 마지막 결과(아직 없으면 빈 값)
  record Status(boolean running, Result last) {
  }

  Status start();

  Status status();
}
