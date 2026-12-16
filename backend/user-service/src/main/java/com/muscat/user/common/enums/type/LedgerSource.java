package com.muscat.user.common.enums.type;

// 계좌 내역의 출처 종류
public enum LedgerSource {
  DEPOSIT,   // 입금
  EXCHANGE,  // 환전
  TRADE,     // 체결 정산(출처 번호는 체결 ID)
  DIVIDEND   // 배당 몫 반영 · 반환
}
