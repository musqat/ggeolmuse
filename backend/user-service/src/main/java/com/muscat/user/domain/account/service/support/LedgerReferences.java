package com.muscat.user.domain.account.service.support;

import com.muscat.user.common.enums.type.TransactionType;
import java.util.UUID;

// 거래 내역의 참조 번호(종류_시각_임의 8자리)
public final class LedgerReferences {

  private LedgerReferences() {
  }

  public static String next(TransactionType type) {
    return type.name() + "_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
  }
}
