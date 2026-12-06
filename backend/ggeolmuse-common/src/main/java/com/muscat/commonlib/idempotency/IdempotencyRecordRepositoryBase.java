package com.muscat.commonlib.idempotency;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/**
 * 서비스마다 중복 요청 키 리포지토리가 물려받는 조회 · 만료 삭제(U 는 사용자 칸 타입).
 */
@NoRepositoryBean
public interface IdempotencyRecordRepositoryBase<T extends IdempotencyRecordBase, U> extends JpaRepository<T, Long> {

  Optional<T> findByUserIdAndIdempotencyKey(U userId, String idempotencyKey);

  long deleteByCreatedAtBefore(LocalDateTime cutoff);
}
