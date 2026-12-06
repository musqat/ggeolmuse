package com.muscat.commonlib.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

@DisplayName("하루 지난 중복 요청 키 지우기")
class ExpiredIdempotencyKeysTest {

  @Test
  @DisplayName("받은 시각부터 하루 전보다 먼저 만든 키를 지우고 바로 반영한 뒤 지운 수를 돌려준다")
  void delete_CutoffIsOneDayBefore() {
    @SuppressWarnings("unchecked")
    IdempotencyRecordRepositoryBase<IdempotencyRecordBase, Long> repository = mock(IdempotencyRecordRepositoryBase.class);
    given(repository.deleteByCreatedAtBefore(any())).willReturn(3L);
    LocalDateTime now = LocalDateTime.of(2026, 12, 2, 10, 0);

    long deleted = ExpiredIdempotencyKeys.delete(repository, now);

    ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
    InOrder order = inOrder(repository);
    order.verify(repository).deleteByCreatedAtBefore(cutoff.capture());
    order.verify(repository).flush();
    assertThat(cutoff.getValue()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0));
    assertThat(deleted).isEqualTo(3L);
  }
}
