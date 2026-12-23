package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("관리자 백그라운드 작업")
class AdminJobsTest {

  @Mock
  private AdminJobState state;

  private AdminJobs jobs() {
    return new AdminJobs(state, new BackgroundTasks());
  }

  @Test
  @DisplayName("작업이 끝나면 결과를 남긴다")
  void finishesWithResult() {
    given(state.tryStart("job")).willReturn(true);

    assertThat(jobs().start("job", () -> "결과")).isTrue();

    verify(state).finish("job", "결과");
  }

  @Test
  @DisplayName("이미 돌고 있으면 작업을 실행하지 않는다")
  void alreadyRunning() {
    given(state.tryStart("job")).willReturn(false);

    assertThat(jobs().start("job", () -> {
      throw new AssertionError("실행됨");
    })).isFalse();

    verify(state, never()).finish(any(), any());
  }

  @Test
  @DisplayName("작업이 예외로 끝나도 진행 표시를 내린다")
  void finishesOnFailure() {
    given(state.tryStart("job")).willReturn(true);

    assertThatThrownBy(() -> jobs().start("job", () -> {
      throw new IllegalStateException("실패");
    })).isInstanceOf(IllegalStateException.class);

    verify(state).finish("job", null);
  }
}
