package com.muscat.user.domain.account.port;

import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;

// 계좌 삭제 이벤트 발행 포트
public interface AccountEventPort {

  // 커밋 뒤 보내기(실패하면 로그만, 탈퇴 때 계좌마다)
  void publishAccountDeleted(Account account, String deletionReason);

  // 남긴 삭제 기록을 브로커 확인까지 보내기(못 받으면 예외)
  void publishAccountDeleted(AccountDeletion deletion);
}
