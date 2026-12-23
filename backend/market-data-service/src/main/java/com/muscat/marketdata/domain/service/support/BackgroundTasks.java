package com.muscat.marketdata.domain.service.support;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

// 받은 일을 비동기 스레드풀에서 실행
@Component
public class BackgroundTasks {

  @Async
  public void run(Runnable task) {
    task.run();
  }
}
