package com.muscat.user.domain.account.port;

import com.muscat.user.domain.account.entity.Account;

// 계좌 삭제 이벤트 발행 포트
public interface AccountEventPort {

  void publishAccountDeleted(Account account, String deletionReason);
}
