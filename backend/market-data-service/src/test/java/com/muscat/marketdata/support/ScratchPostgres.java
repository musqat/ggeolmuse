package com.muscat.marketdata.support;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 테스트마다 빈 데이터베이스 하나를 주는 Postgres 15 컨테이너(JVM 에 하나, 마이그레이션 SQL 을 골라 넣음).
 */
public final class ScratchPostgres {

  private static final PostgreSQLContainer<?> CONTAINER = new PostgreSQLContainer<>("postgres:15.20-alpine");
  private static final AtomicInteger SEQUENCE = new AtomicInteger();
  private static final ResourceLoader RESOURCES = new DefaultResourceLoader();

  private ScratchPostgres() {
  }

  // 새 데이터베이스에 스크립트를 순서대로 넣음(shutdown 하면 지움)
  public static EmbeddedDatabase create(String... scripts) {
    synchronized (CONTAINER) {
      if (!CONTAINER.isRunning()) {
        CONTAINER.start();
      }
    }
    String name = "scratch_" + SEQUENCE.incrementAndGet();
    execute("CREATE DATABASE " + name);
    SimpleDriverDataSource dataSource = new SimpleDriverDataSource(new org.postgresql.Driver(),
      "jdbc:postgresql://" + CONTAINER.getHost() + ":" + CONTAINER.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + name,
      CONTAINER.getUsername(), CONTAINER.getPassword());
    ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
    for (String script : scripts) {
      populator.addScript(RESOURCES.getResource(script.contains(":") ? script : "classpath:" + script));
    }
    populator.execute(dataSource);
    return new Scratch(dataSource, name);
  }

  private static void execute(String sql) {
    try (Connection connection = CONTAINER.createConnection(""); Statement statement = connection.createStatement()) {
      statement.execute(sql);
    } catch (SQLException e) {
      throw new IllegalStateException(sql, e);
    }
  }

  private static final class Scratch extends DelegatingDataSource implements EmbeddedDatabase {

    private final String name;

    private Scratch(SimpleDriverDataSource target, String name) {
      super(target);
      this.name = name;
    }

    @Override
    public void shutdown() {
      execute("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)");
    }
  }
}
