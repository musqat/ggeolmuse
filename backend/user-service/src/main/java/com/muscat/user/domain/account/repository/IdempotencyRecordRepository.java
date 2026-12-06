package com.muscat.user.domain.account.repository;

import com.muscat.commonlib.idempotency.IdempotencyRecordRepositoryBase;
import com.muscat.user.domain.account.entity.IdempotencyRecord;

public interface IdempotencyRecordRepository extends IdempotencyRecordRepositoryBase<IdempotencyRecord, Long> {
}
