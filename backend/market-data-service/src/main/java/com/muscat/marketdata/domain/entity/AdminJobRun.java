package com.muscat.marketdata.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@Entity
@Table(name = "admin_job_run")
public class AdminJobRun {

  @Id
  @Column(name = "name", nullable = false, length = 64)
  private String name;

  // 서울 시각
  @Column(name = "last_run_at", nullable = false)
  private LocalDateTime lastRunAt;

  @Column(name = "published", nullable = false)
  private int published;

  // 종목을 나눠 발행하는 작업이 마지막으로 발행한 종목(빈 문자열이면 처음부터, null 이면 끝남)
  @Column(name = "cursor_symbol", length = 16)
  private String cursorSymbol;

  public AdminJobRun(String name, LocalDateTime lastRunAt, int published) {
    this.name = name;
    this.lastRunAt = lastRunAt;
    this.published = published;
  }

  // 첫 종목부터 나눠 발행할 작업
  public static AdminJobRun fromFirstSymbol(String name, LocalDateTime startedAt, int total) {
    AdminJobRun run = new AdminJobRun(name, startedAt, total);
    run.cursorSymbol = "";
    return run;
  }

  public boolean isPublishing() {
    return cursorSymbol != null;
  }

  public void publishedThrough(String symbol) {
    cursorSymbol = symbol;
  }

  public void finishPublishing() {
    cursorSymbol = null;
  }
}
