package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.support.ScratchPostgres;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import tools.jackson.databind.ObjectMapper;

// 테스트용 관리자 작업 상태: 마이그레이션 SQL 로 만든 Postgres 데이터베이스 하나에 파드마다 상태 객체 하나
public final class AdminJobStates {

  private AdminJobStates() {
  }

  public static EmbeddedDatabase database() {
    return ScratchPostgres.create("classpath:db/migration/V15__Create_Admin_Job_State.sql");
  }

  public static AdminJobState pod(DataSource dataSource) {
    return new AdminJobState(new JdbcTemplate(dataSource), new ObjectMapper(), Clock.systemDefaultZone());
  }

  // 부른 스레드에서 바로 도는 작업 실행기
  public static AdminJobs jobs(AdminJobState state) {
    return new AdminJobs(state, new BackgroundTasks());
  }
}
