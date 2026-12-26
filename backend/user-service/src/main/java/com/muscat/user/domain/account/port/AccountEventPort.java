package com.muscat.user.domain.account.port;

import com.muscat.user.domain.account.entity.AccountDeletion;

// 계좌 삭제 이벤트 발행 포트
public interface AccountEventPort {

  // 남긴 삭제 기록을 브로커 확인까지 보내기(못 받으면 예외)
  void publishAccountDeleted(AccountDeletion deletion);
}
