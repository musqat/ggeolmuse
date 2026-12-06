package com.muscat.trade.domain.repository;

import com.muscat.commonlib.idempotency.IdempotencyRecordRepositoryBase;
import com.muscat.trade.domain.entity.IdempotencyRecord;

public interface IdempotencyRecordRepository extends IdempotencyRecordRepositoryBase<IdempotencyRecord, String> {
}
