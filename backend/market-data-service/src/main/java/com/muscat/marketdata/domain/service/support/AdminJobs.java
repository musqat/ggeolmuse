package com.muscat.marketdata.domain.service.support;

import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 관리자 작업을 이름마다 하나만 백그라운드로 실행하고 끝나면 결과를 남김(진행 여부 · 결과는 파드 사이 공유)
@Component
@RequiredArgsConstructor
public class AdminJobs {

  private final AdminJobState state;
  private final BackgroundTasks background;

  /** 이미 돌고 있으면 false */
  public boolean start(String name, Supplier<?> work) {
    if (!state.tryStart(name)) {
      return false;
    }
    background.run(() -> {
      Object result = null;
      try {
        result = work.get();
      } finally {
        state.finish(name, result);
      }
    });
    return true;
  }
}
